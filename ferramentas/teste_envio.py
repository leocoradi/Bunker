"""Teste do lampiao-envio: nome saneado, envio de PDF, recusas e fila da indexação.

Não precisa do modelo de embedding nem do sqlite-vec:

  /opt/lampiao/venv/bin/python3 ferramentas/teste_envio.py
"""
import fcntl
import importlib.util
import json
import os
import sqlite3
import stat
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer
from importlib.machinery import SourceFileLoader
from pathlib import Path
from unittest import mock

PASTA = Path(__file__).resolve().parent
RAIZ = tempfile.TemporaryDirectory()
os.environ["LAMPIAO_CONHECIMENTO"] = RAIZ.name  # antes de importar conhecimento
sys.path.insert(0, str(PASTA))
_carregador = SourceFileLoader("lampiao_envio", str(PASTA / "lampiao-envio"))
envio = importlib.util.module_from_spec(importlib.util.spec_from_loader("lampiao_envio", _carregador))
_carregador.exec_module(envio)
c = envio.c

PDF = b"%PDF-1.4\n" + b"x" * 3000 + b"\n%%EOF\n"


class TesteNome(unittest.TestCase):
    def test_nomes(self):
        casos = {
            "Manual de Costura.pdf": "Manual de Costura.pdf",
            "../../etc/passwd": "passwd.pdf",
            "..\\..\\x.PDF": "x.pdf",
            ".escondido.pdf": "escondido.pdf",
            "..": "documento.pdf",
            "": "documento.pdf",
            "água;rm -rf $HOME.pdf": "água_rm -rf _HOME.pdf",
            "a\nb\x00c.pdf": "a_b_c.pdf",
            "x" * 300 + ".pdf": "x" * envio.NOME_MAX + ".pdf",
            "水" * 120 + ".pdf": "水" * (envio.NOME_BYTES // 3) + ".pdf",  # 3 bytes por letra: corta pelo limite do disco
        }
        for bruto, esperado in casos.items():
            self.assertEqual(envio.nome_seguro(bruto), esperado, bruto)


class TesteServidor(unittest.TestCase):
    def setUp(self):
        c.ENTRADA.mkdir(parents=True, exist_ok=True)
        c.BANCO.parent.mkdir(parents=True, exist_ok=True)
        for p in c.ENTRADA.rglob("*.pdf"):
            p.unlink()
        c.BANCO.unlink(missing_ok=True)
        self.servidor = ThreadingHTTPServer(("127.0.0.1", 0), envio.Envio)
        threading.Thread(target=self.servidor.serve_forever, daemon=True).start()
        self.addCleanup(self.servidor.server_close)
        self.addCleanup(self.servidor.shutdown)
        self.base = f"http://127.0.0.1:{self.servidor.server_port}/conhecimento/api/"

    def pedir(self, caminho, corpo=None, tipo="application/pdf"):
        pedido = urllib.request.Request(self.base + caminho, data=corpo, headers={"Content-Type": tipo})
        try:
            with urllib.request.urlopen(pedido, timeout=10) as r:
                return r.status, json.load(r)
        except urllib.error.HTTPError as e:
            return e.code, json.load(e)

    def test_envia_e_nao_sobrescreve(self):
        self.assertEqual(self.pedir("enviar?nome=..%2Flivro.pdf", PDF), (201, {"nome": "livro.pdf"}))
        self.assertEqual(self.pedir("enviar?nome=livro.pdf", PDF), (201, {"nome": "livro (2).pdf"}))
        salvo = c.ENTRADA / "livro.pdf"
        self.assertEqual(salvo.read_bytes(), PDF)
        self.assertEqual(stat.S_IMODE(salvo.stat().st_mode), 0o660)
        self.assertEqual(list((c.ENTRADA / envio.TEMP).iterdir()), [])  # temporário apagado
        self.assertEqual(set(c.pdfs_da_entrada()), {"livro.pdf", "livro (2).pdf"})

    def test_recusas(self):
        self.assertEqual(self.pedir("enviar?nome=a.pdf", b"MZ\x90\x00" + b"x" * 100)[0], 415)
        self.assertEqual(self.pedir("enviar?nome=a.pdf", PDF, tipo="text/plain")[0], 415)
        with mock.patch.object(envio, "TAMANHO_MAX", 100):
            self.assertEqual(self.pedir("enviar?nome=a.pdf", PDF)[0], 413)
        self.assertEqual(self.pedir("outra", PDF)[0], 404)
        self.assertEqual(list(c.ENTRADA.glob("*.pdf")), [])
        self.assertEqual(list((c.ENTRADA / envio.TEMP).iterdir()), [])

    def test_estado(self):
        self.pedir("enviar?nome=novo.pdf", PDF)
        (c.ENTRADA / "velho.pdf").write_bytes(PDF)
        with sqlite3.connect(c.BANCO) as con:
            con.executescript(c.ESQUEMA)
            con.execute("INSERT INTO livros VALUES (1, 'velho.pdf', '', 'velho', 'x', ?, 0, 1, 0, '2026-12-14T10:00:00')",
                        (len(PDF),))
            con.execute("INSERT INTO trechos VALUES (1, 1, 1, 'texto', x'00')")
        con.close()
        status, d = self.pedir("estado")
        self.assertEqual(status, 200)
        self.assertEqual(d["fila"], ["novo.pdf"])
        self.assertEqual(d["na_fila"], 1)
        self.assertFalse(d["indexando"])
        self.assertEqual(d["recentes"], [{"titulo": "velho", "trechos": 1}])

    def test_indexando(self):
        self.assertFalse(envio.indexando())
        with open(c.BANCO.parent / ".trava", "a") as trava:
            fcntl.flock(trava, fcntl.LOCK_EX)  # o que o lampiao-indexar faz enquanto roda
            self.assertTrue(envio.indexando())
        self.assertFalse(envio.indexando())


if __name__ == "__main__":
    unittest.main()
