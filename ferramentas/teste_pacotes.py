"""Teste dos pacotes de conteúdo (conteudo/*.txt) e do `lampiao-baixar pacote`. Roda sem internet:

  python3 ferramentas/teste_pacotes.py

Os pacotes do repositório são conferidos só no formato (a rede do teste não alcança as origens). O download é
testado contra um servidor HTTPS local, com certificado de teste gerado pelo openssl.
"""
import hashlib
import http.server
import os
import re
import shutil
import ssl
import subprocess
import tempfile
import threading
import unittest
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
SCRIPT = RAIZ / "ferramentas" / "lampiao-baixar"
TEMAS = {"agua", "comida", "energia", "plano", "radio", "reparos", "saude"}


class TestePacotesDoRepositorio(unittest.TestCase):
    def test_formato(self):
        destinos = {}
        pacotes = sorted((RAIZ / "conteudo").glob("*.txt"))
        self.assertTrue(pacotes)
        for arq in pacotes:
            linhas = [x for x in arq.read_text(encoding="utf-8").splitlines() if x and not x.startswith("#")]
            self.assertRegex(arq.stem, r"^[a-z0-9-]+$")
            cab = linhas[0].split("|")
            self.assertEqual(cab[0], "pacote", arq.name)
            self.assertEqual(len(cab), 4, arq.name)
            self.assertRegex(cab[2], r"^\d{4}-\d{2}-\d{2}$")
            self.assertGreater(len(linhas), 1, f"{arq.name} sem itens")
            zims = set()
            for linha in linhas[1:]:
                campos = linha.split("|")
                if campos[0] == "zim":
                    self.assertEqual(len(campos), 3, linha)
                    self.assertRegex(campos[1], r"^[a-z0-9]+(_[a-z0-9-]+)+$")
                    self.assertNotIn(campos[1], zims, linha)
                    zims.add(campos[1])
                else:
                    self.assertEqual(campos[0], "pdf", linha)
                    self.assertEqual(len(campos), 5, linha)
                    caminho, sha, url, titulo = campos[1:]
                    self.assertIn(caminho.split("/")[0], TEMAS, linha)
                    self.assertRegex(caminho, r"^[a-z]+/[a-z0-9][a-z0-9-]*\.pdf$")
                    self.assertRegex(sha, r"^([0-9a-f]{64}|-)$")
                    self.assertRegex(url, r"^https://\S+$")
                    self.assertTrue(titulo.strip())
                    # Dois pacotes com o mesmo destino brigariam pelo arquivo.
                    self.assertNotIn(caminho, destinos, f"{caminho} em {arq.name} e {destinos.get(caminho)}")
                    destinos[caminho] = arq.name

    def test_lista(self):
        with tempfile.TemporaryDirectory() as d:
            conf = Path(d) / "lampiao.conf"
            conf.write_text(f"BASE={d}\n")
            r = subprocess.run(["bash", SCRIPT, "pacote"], env={**os.environ, "LAMPIAO_CONF": str(conf)},
                               capture_output=True, text=True, timeout=30)
        self.assertEqual(r.returncode, 0, r.stderr)
        for arq in (RAIZ / "conteudo").glob("*.txt"):
            self.assertIn(f"  {arq.stem} ", r.stdout)


class Servidor(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *args):
        pass


class TesteDownload(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = Path(tempfile.mkdtemp())
        site = cls.tmp / "site"
        site.mkdir()
        cls.livros = {
            "fixo.pdf": b"%PDF-1.4 fixo\n",
            "solto.pdf": b"%PDF-1.4 solto\n",
            "errado.pdf": b"%PDF-1.4 outra edicao\n",
            "pagina.pdf": b"<html>erro</html>\n",
        }
        for nome, dado in cls.livros.items():
            (site / nome).write_bytes(dado)
        cert, chave = cls.tmp / "cert.pem", cls.tmp / "chave.pem"
        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1", "-subj", "/CN=localhost",
                        "-addext", "subjectAltName=DNS:localhost", "-keyout", chave, "-out", cert],
                       check=True, capture_output=True)
        cls.httpd = http.server.ThreadingHTTPServer(
            ("127.0.0.1", 0), lambda *a: Servidor(*a, directory=str(site)))
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(cert, chave)
        cls.httpd.socket = ctx.wrap_socket(cls.httpd.socket, server_side=True)
        threading.Thread(target=cls.httpd.serve_forever, daemon=True).start()
        cls.url = f"https://localhost:{cls.httpd.server_address[1]}"
        cls.cert = cert

    @classmethod
    def tearDownClass(cls):
        cls.httpd.shutdown()
        shutil.rmtree(cls.tmp)

    def setUp(self):
        self.d = Path(tempfile.mkdtemp(dir=self.tmp))
        (self.d / "conhecimento" / "entrada").mkdir(parents=True)
        (self.d / "pacotes").mkdir()
        (self.d / "lampiao.conf").write_text(f"BASE={self.d}\n")
        self.entrada = self.d / "conhecimento" / "entrada"

    def pacote(self, nome, linhas):
        (self.d / "pacotes" / f"{nome}.txt").write_text(
            "\n".join(["# teste", "pacote|Teste|2026-12-25|teste", *linhas]) + "\n")

    def rodar(self, *args):
        env = {**os.environ, "LAMPIAO_CONF": str(self.d / "lampiao.conf"), "LAMPIAO_PACOTES": str(self.d / "pacotes"),
               "LAMPIAO_CONHECIMENTO": str(self.d / "conhecimento"), "CURL_CA_BUNDLE": str(self.cert)}
        return subprocess.run(["bash", SCRIPT, "pacote", *args], env=env, capture_output=True, text=True, timeout=60)

    def sha(self, nome):
        return hashlib.sha256(self.livros[nome]).hexdigest()

    def test_confere_e_guarda(self):
        self.pacote("agua", [
            f"pdf|agua/fixo.pdf|{self.sha('fixo.pdf')}|{self.url}/fixo.pdf|Fixo",
            f"pdf|agua/solto.pdf|-|{self.url}/solto.pdf|Solto",
            f"pdf|agua/errado.pdf|{'0' * 64}|{self.url}/errado.pdf|Errado",
            f"pdf|agua/pagina.pdf|-|{self.url}/pagina.pdf|Página",
            f"pdf|agua/sumiu.pdf|-|{self.url}/sumiu.pdf|Sumiu",
        ])
        r = self.rodar("agua")
        self.assertEqual(r.returncode, 1)
        self.assertIn("3 livro(s) ficaram de fora", r.stderr)
        self.assertEqual((self.entrada / "agua" / "fixo.pdf").read_bytes(), self.livros["fixo.pdf"])
        self.assertEqual((self.entrada / "agua" / "solto.pdf").read_bytes(), self.livros["solto.pdf"])
        for nome in ("errado.pdf", "pagina.pdf", "sumiu.pdf"):
            self.assertFalse((self.entrada / "agua" / nome).exists(), nome)
        somas = (self.entrada / ".pacotes" / "SHA256SUMS").read_text()
        self.assertEqual(somas, f"{self.sha('solto.pdf')}  agua/solto.pdf\n")
        self.assertEqual([p.name for p in (self.entrada / ".pacotes").iterdir()], ["SHA256SUMS"])  # sem .parcial

        # Segunda rodada: nada é baixado de novo; o solto passa a ser conferido pelo SHA-256 guardado.
        (self.entrada / "agua" / "solto.pdf").write_bytes(b"%PDF-1.4 mexido\n")
        r = self.rodar("agua")
        self.assertIn("já baixado e conferido: agua/fixo.pdf", r.stdout)
        self.assertIn("agua/solto.pdf já existe e difere", r.stderr)
        self.assertEqual((self.entrada / "agua" / "solto.pdf").read_bytes(), b"%PDF-1.4 mexido\n")

    def test_linha_invalida_para_antes_de_baixar(self):
        self.pacote("bom", [f"pdf|agua/fixo.pdf|-|{self.url}/fixo.pdf|Fixo"])
        self.pacote("ruim", ["pdf|agua/../fora.pdf|-|http://exemplo/x.pdf|Fora"])
        r = self.rodar("bom", "ruim")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("ruim.txt, linha 3", r.stderr)
        self.assertFalse((self.entrada / "agua").exists())

    def test_pacote_desconhecido(self):
        self.pacote("agua", [f"pdf|agua/fixo.pdf|-|{self.url}/fixo.pdf|Fixo"])
        r = self.rodar("nao-existe")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("pacote desconhecido: nao-existe", r.stderr)
        self.assertRegex(r.stderr, re.compile(r"^  agua ", re.M))

    def test_todos(self):
        self.pacote("a", [f"pdf|agua/fixo.pdf|-|{self.url}/fixo.pdf|Fixo"])
        self.pacote("b", [f"pdf|plano/solto.pdf|-|{self.url}/solto.pdf|Solto"])
        r = self.rodar("todos")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertTrue((self.entrada / "agua" / "fixo.pdf").exists())
        self.assertTrue((self.entrada / "plano" / "solto.pdf").exists())


if __name__ == "__main__":
    unittest.main()
