"""Teste da base de conhecimento: indexa PDFs de exemplo e busca pelo servidor MCP.

Rodar com o Python do venv, depois de baixar o modelo (primeira execução de lampiao-indexar):

  /opt/lampiao/venv/bin/python3 ferramentas/teste_conhecimento.py

Trabalha numa pasta temporária e não mexe em /srv/lampiao. Só lê o modelo da pasta
LAMPIAO_MODELO (padrão: /srv/lampiao/conhecimento/modelo).
"""
import json
import os
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import textwrap
import unittest
from unittest import mock
import importlib.util
from importlib.machinery import SourceFileLoader
from pathlib import Path

PASTA = Path(__file__).resolve().parent
INDEXAR = PASTA / "lampiao-indexar"
MCP = PASTA / "lampiao-mcp"


def pdf(paginas):
    """PDF mínimo com uma página de texto por item (Helvetica, WinAnsi)."""
    n = len(paginas)
    objetos = [
        "<< /Type /Catalog /Pages 2 0 R >>",
        f"<< /Type /Pages /Kids [{' '.join(f'{4 + 2 * i} 0 R' for i in range(n))}] /Count {n} >>",
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
    ]
    for i, texto in enumerate(paginas):
        fluxo = "BT /F1 11 Tf 14 TL 50 790 Td " + " ".join(f"({l}) '" for l in textwrap.wrap(texto, 85)) + " ET"
        objetos.append(f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
                       f"/Resources << /Font << /F1 3 0 R >> >> /Contents {5 + 2 * i} 0 R >>")
        objetos.append(f"<< /Length {len(fluxo)} >>\nstream\n{fluxo}\nendstream")
    saida, posicoes = b"%PDF-1.4\n", []
    for k, objeto in enumerate(objetos, 1):
        posicoes.append(len(saida))
        saida += f"{k} 0 obj\n{objeto}\nendobj\n".encode("latin-1")
    xref = len(saida)
    saida += f"xref\n0 {len(objetos) + 1}\n0000000000 65535 f \n".encode()
    saida += "".join(f"{p:010d} 00000 n \n" for p in posicoes).encode()
    saida += f"trailer\n<< /Size {len(objetos) + 1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode()
    return saida


SOCORROS = [
    "Manual de primeiros socorros para a casa. Leia antes de precisar.",
    "Hemorragia: para estancar um sangramento forte, pressione o ferimento com um pano limpo "
    "e mantenha a pressão por pelo menos dez minutos. Se possível, eleve o membro ferido.",
    "Queimaduras: resfrie a área com água corrente em temperatura ambiente por vinte minutos.",
]
SOLAR = [
    "Energia solar fora da rede elétrica.",
    "O controlador de carga fica entre o painel solar e a bateria. Ele impede que a bateria "
    "seja sobrecarregada durante o dia e descarregada demais à noite.",
]
PAO = ["Receita de pão de fermentação natural: misture farinha, água e sal ao levain e deixe crescer."]


class TesteConhecimento(unittest.TestCase):
    def setUp(self):
        self.raiz = Path(tempfile.mkdtemp(prefix="lampiao-teste-"))
        self.addCleanup(shutil.rmtree, self.raiz)
        self.entrada = self.raiz / "entrada"
        (self.raiz / "indice").mkdir(parents=True)
        for rel, paginas in [("saude/primeiros-socorros.pdf", SOCORROS),
                             ("energia/solar.pdf", SOLAR), ("pao.pdf", PAO)]:
            (self.entrada / rel).parent.mkdir(parents=True, exist_ok=True)
            (self.entrada / rel).write_bytes(pdf(paginas))
        self.env = {**os.environ, "LAMPIAO_CONHECIMENTO": str(self.raiz),
                    "LAMPIAO_MODELO": os.environ.get("LAMPIAO_MODELO", "/srv/lampiao/conhecimento/modelo"),
                    "HF_HUB_OFFLINE": "1"}

    def indexar(self):
        r = subprocess.run([sys.executable, INDEXAR], env=self.env, capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        return r.stdout

    def mcp(self, *pedidos):
        linhas = "".join(json.dumps(p) + "\n" for p in pedidos)
        r = subprocess.run([sys.executable, MCP], env=self.env, input=linhas,
                           capture_output=True, text=True, timeout=300)
        return {m["id"]: m for m in map(json.loads, r.stdout.splitlines())}

    def buscar(self, id_, **argumentos):
        return {"jsonrpc": "2.0", "id": id_, "method": "tools/call",
                "params": {"name": "buscar_conhecimento", "arguments": argumentos}}

    def livros(self):
        with sqlite3.connect(self.raiz / "indice" / "livros.sqlite") as con:
            return dict(con.execute("SELECT caminho, tema FROM livros"))

    def test_indexa_e_busca(self):
        saida = self.indexar()
        self.assertIn("Índice: 3 livros", saida)
        self.assertEqual(self.livros(), {"saude/primeiros-socorros.pdf": "saude",
                                         "energia/solar.pdf": "energia", "pao.pdf": ""})

        r = self.mcp(
            {"jsonrpc": "2.0", "id": 1, "method": "initialize",
             "params": {"protocolVersion": "2025-06-18", "capabilities": {}, "clientInfo": {"name": "teste"}}},
            {"jsonrpc": "2.0", "method": "notifications/initialized"},
            {"jsonrpc": "2.0", "id": 2, "method": "tools/list"},
            self.buscar(3, pergunta="Como parar um sangramento num ferimento?"),
            self.buscar(4, pergunta="bateria do painel solar", tema="energia", limite=1),
            self.buscar(5, pergunta="x", limite=0),
            {"jsonrpc": "2.0", "id": 6, "method": "nao/existe"},
            self.buscar(7, pergunta="sangramento", tema="tema-que-nao-existe"),
        )
        self.assertEqual(sorted(r), [1, 2, 3, 4, 5, 6, 7])  # a notificação não tem resposta
        self.assertEqual(r[1]["result"]["protocolVersion"], "2025-06-18")
        ferramenta = r[2]["result"]["tools"][0]
        self.assertEqual(ferramenta["inputSchema"]["properties"]["tema"]["enum"], ["energia", "saude"])

        primeiro = r[3]["result"]["content"][0]["text"].split("\n\n")[0]
        self.assertFalse(r[3]["result"]["isError"])
        self.assertIn("primeiros-socorros, p. 2 (tema: saude)", primeiro)
        self.assertIn("estancar um sangramento", primeiro)

        texto = r[4]["result"]["content"][0]["text"]
        self.assertTrue(texto.startswith("[1] solar, p. 2 (tema: energia)"), texto)
        self.assertNotIn("[2]", texto)

        self.assertTrue(r[5]["result"]["isError"])
        self.assertEqual(r[6]["error"]["code"], -32601)
        self.assertIn("Nenhum trecho", r[7]["result"]["content"][0]["text"])

    def test_pula_move_atualiza_e_remove(self):
        self.indexar()
        self.assertNotIn("[1/", self.indexar())  # nada mudou, nada reindexado

        (self.entrada / "cozinha").mkdir()
        (self.entrada / "pao.pdf").rename(self.entrada / "cozinha" / "pao.pdf")
        (self.entrada / "energia" / "solar.pdf").unlink()
        (self.entrada / "saude" / "primeiros-socorros.pdf").write_bytes(pdf(SOCORROS + PAO))
        saida = self.indexar()
        self.assertIn("movido: pao.pdf -> cozinha/pao.pdf", saida)
        self.assertIn("removido do índice: energia/solar.pdf", saida)
        self.assertIn("[1/1] saude/primeiros-socorros.pdf", saida)
        self.assertIn("4 páginas", saida)
        self.assertEqual(self.livros(), {"saude/primeiros-socorros.pdf": "saude", "cozinha/pao.pdf": "cozinha"})
        with sqlite3.connect(self.raiz / "indice" / "livros.sqlite") as con:
            orfaos = con.execute("SELECT count(*) FROM trechos WHERE livro_id NOT IN (SELECT id FROM livros)")
            self.assertEqual(orfaos.fetchone()[0], 0)

    def test_dividir(self):
        sys.path.insert(0, str(PASTA))
        spec = importlib.util.spec_from_loader("indexador", SourceFileLoader("indexador", str(INDEXAR)))
        indexador = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(indexador)
        texto = " ".join(f"Frase número {i} sobre o mesmo as-\nsunto." for i in range(200))
        trechos = list(indexador.dividir(texto))
        self.assertGreater(len(trechos), 5)
        self.assertTrue(all(len(t) <= indexador.TAMANHO_TRECHO for t in trechos))
        self.assertTrue(all(t.endswith(".") for t in trechos))  # corta em fim de frase
        self.assertNotIn("as- sunto", " ".join(trechos))
        for a, b in zip(trechos, trechos[1:]):  # sobreposição entre trechos vizinhos
            self.assertIn(b.split()[0] + " " + b.split()[1], a)
        self.assertEqual(list(indexador.dividir("12")), [])

    def test_liberar_arvores(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.enterContext(mock.patch.dict(os.environ, LAMPIAO_MODELO=tmp))  # não vaza para os outros testes
            spec = importlib.util.spec_from_file_location("conhecimento", PASTA / "conhecimento.py")
            mod = importlib.util.module_from_spec(spec)
            spec.loader.exec_module(mod)
            arvores = Path(tmp) / "models--x--y" / "trees"
            arvores.mkdir(parents=True)
            a, b, blob = arvores / "a.json", arvores / "b.json", Path(tmp) / "models--x--y" / "blobs" / "c"
            blob.parent.mkdir()
            a.write_text("{}"); b.write_text("{}"); blob.write_text("x")
            a.chmod(0o600); b.chmod(0o660); blob.chmod(0o600)
            mod._liberar_arvores()
            self.assertEqual(a.stat().st_mode & 0o777, 0o640)
            self.assertEqual(b.stat().st_mode & 0o777, 0o660)  # não aperta
            self.assertEqual(blob.stat().st_mode & 0o777, 0o600)  # blobs intactos

    def test_buscar_com_anterior(self):
        self.indexar()
        self.enterContext(mock.patch.dict(os.environ, LAMPIAO_CONHECIMENTO=str(self.raiz), LAMPIAO_MODELO=self.env["LAMPIAO_MODELO"], HF_HUB_OFFLINE="1"))
        spec = importlib.util.spec_from_file_location("conhecimento_anterior", PASTA / "conhecimento.py")
        c = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(c)
        # troca de assunto: a pergunta atual vence a anterior
        self.assertEqual(c.buscar("bateria do painel solar", limite=1, anterior="receita de pão")[0][0], "solar")
        # continuação: sem assunto próprio, a anterior decide
        self.assertEqual(c.buscar("e quanto tempo leva?", limite=1, anterior="como estancar um sangramento")[0][0],
                         "primeiros-socorros")
        # sem anterior, a busca é a de sempre
        self.assertEqual(c.buscar("sangramento", limite=2), c.buscar("sangramento", limite=2, anterior=None))


class ConversaDoChat(unittest.TestCase):
    def test_trechos_na_ultima_mensagem_e_prefixo_estavel(self):
        sys.path.insert(0, str(PASTA))
        spec = importlib.util.spec_from_loader("chat_teste", SourceFileLoader("chat_teste", str(PASTA / "lampiao-chat")))
        chat = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(chat)
        hist = [{"role": "user", "content": "P1"}, {"role": "assistant", "content": "R1"}]
        a = chat.montar_conversa(hist + [{"role": "user", "content": "P2"}], ["[1] Livro, p. 3\nA"])
        b = chat.montar_conversa(hist + [{"role": "user", "content": "P2"}], ["[1] Outro, p. 9\nB"])
        self.assertEqual(a[:-1], b[:-1])  # SISTEMA e histórico não dependem dos trechos
        self.assertNotIn("[1]", a[0]["content"])
        ultima = a[-1]["content"]
        self.assertTrue(ultima.index("[1] Livro") < ultima.index("Pergunta: P2") < ultima.index(chat.LEMBRETE.strip()))
        self.assertEqual(chat.montar_conversa([{"role": "user", "content": "P"}], [])[-1]["content"].count("(nenhum trecho encontrado)"), 1)
        self.assertEqual(chat.TRECHOS, 8)


if __name__ == "__main__":
    unittest.main()
