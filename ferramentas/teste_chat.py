"""Teste do lampiao-chat: validação do pedido, emenda de trechos e conversa contra uma IA falsa.

Não precisa do modelo de embedding nem do índice (a busca é trocada por uma fixa):

  /opt/lampiao/venv/bin/python3 ferramentas/teste_chat.py
"""
import importlib.util
import json
import sys
import threading
import unittest
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from importlib.machinery import SourceFileLoader
from pathlib import Path
from unittest import mock

PASTA = Path(__file__).resolve().parent
sys.path.insert(0, str(PASTA))
_carregador = SourceFileLoader("lampiao_chat", str(PASTA / "lampiao-chat"))
chat = importlib.util.module_from_spec(importlib.util.spec_from_loader("lampiao_chat", _carregador))
_carregador.exec_module(chat)
c = chat.c


class IAFalsa(BaseHTTPRequestHandler):
    """Imita o llama-server: /v1/models e /v1/chat/completions em SSE."""
    pedidos = []

    def log_message(self, *args):
        pass

    def do_GET(self):
        corpo = json.dumps({"data": [{"id": "qwen4"}]}).encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(corpo)))
        self.end_headers()
        self.wfile.write(corpo)

    def do_POST(self):
        IAFalsa.pedidos.append(json.loads(self.rfile.read(int(self.headers["Content-Length"]))))
        self.send_response(200)
        self.end_headers()
        for pedaco in ("Aperte ", "o ferimento [1]."):
            self.wfile.write(b"data: " + json.dumps({"choices": [{"delta": {"content": pedaco}}]}).encode() + b"\n\n")
        self.wfile.write(b"data: [DONE]\n\n")


def subir(handler):
    servidor = ThreadingHTTPServer(("127.0.0.1", 0), handler)
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    return servidor


class TesteChat(unittest.TestCase):
    def setUp(self):
        self.ia = subir(IAFalsa)
        self.addCleanup(self.ia.server_close)
        self.addCleanup(self.ia.shutdown)
        self.enterContext(mock.patch.object(chat, "IA", f"http://127.0.0.1:{self.ia.server_port}"))
        self.chat = subir(chat.Chat)
        self.addCleanup(self.chat.server_close)
        self.addCleanup(self.chat.shutdown)
        self.url = f"http://127.0.0.1:{self.chat.server_port}/chat/api/"
        IAFalsa.pedidos.clear()

    def test_emendar(self):
        self.assertEqual(c._emendar(["abc def", "def ghi"]), "abc def ghi")  # tira a sobreposição
        self.assertEqual(c._emendar(["abc", "xyz"]), "abc xyz")              # sem sobreposição, um espaço
        self.assertEqual(c._emendar(["só um"]), "só um")

    def test_ler_pedido_recusa(self):
        ruins = [
            b"nao e json", b"[]", b'{"modelo": "qwen4"}',
            b'{"modelo": "qwen4", "mensagens": []}',
            json.dumps({"modelo": "qwen4", "mensagens": [{"papel": "usuario", "texto": "x"}] * 13}).encode(),
            b'{"modelo": "qwen4", "mensagens": [{"papel": "sistema", "texto": "x"}]}',
            b'{"modelo": "qwen4", "mensagens": [{"papel": "usuario", "texto": "   "}]}',
            json.dumps({"modelo": "qwen4", "mensagens": [{"papel": "usuario", "texto": "x" * 4001}]}).encode(),
            b'{"modelo": "qwen4", "mensagens": [{"papel": "assistente", "texto": "oi"}]}',
            b'{"modelo": "outro", "mensagens": [{"papel": "usuario", "texto": "oi"}]}',
        ]
        for corpo in ruins:
            with self.subTest(corpo=corpo[:40]), self.assertRaises(chat.ErroPedido) as e:
                chat.ler_pedido(corpo)
            self.assertEqual(e.exception.status, 400)

    def test_vivo_nao_depende_da_ia(self):
        self.ia.shutdown()  # a IA desligada; o cleanup chama de novo e não faz nada
        self.ia.server_close()
        with urllib.request.urlopen(self.url + "vivo") as r:
            self.assertEqual(r.status, 204)
        with self.assertRaises(urllib.error.HTTPError) as e:
            urllib.request.urlopen(self.url + "modelos")
        self.assertEqual(e.exception.code, 503)
        self.assertIn("desligada", json.load(e.exception)["erro"])

    def test_recusa_nome_de_outro_site(self):
        """DNS rebinding: o navegador manda o nome do site no Host; só lampiao.local e IP passam."""
        for host, codigo in (("evil.example:8090", 403), ("lampiao.local", 204), ("192.168.1.200", 204)):
            with self.subTest(host=host):
                pedido = urllib.request.Request(self.url + "vivo", headers={"Host": host})
                try:
                    with urllib.request.urlopen(pedido) as r:
                        status = r.status
                except urllib.error.HTTPError as e:
                    status = e.code
                self.assertEqual(status, codigo)
        self.assertTrue(chat.servico.host_permitido("[::1]:8090"))
        self.assertFalse(chat.servico.host_permitido(""))

    def test_erro_da_base_nao_vaza(self):
        falha = c.Erro("Índice não encontrado em /caminho/do/disco/livros.sqlite. Rode lampiao-indexar.")
        self.enterContext(mock.patch.object(c, "buscar", side_effect=falha))
        self.enterContext(mock.patch("sys.stderr"))  # o detalhe vai para o registro
        pedido = urllib.request.Request(self.url + "perguntar", headers={"Content-Type": "application/json"},
                                        data=json.dumps({"modelo": "qwen4", "mensagens": [
                                            {"papel": "usuario", "texto": "oi"}]}).encode())
        with self.assertRaises(urllib.error.HTTPError) as e:
            urllib.request.urlopen(pedido)
        self.assertEqual(e.exception.code, 503)
        self.assertNotIn("/caminho", json.load(e.exception)["erro"])

    def test_conversa(self):
        linhas = [("Primeiros socorros", "saude", 2, "texto", 0.1, 7)]
        self.enterContext(mock.patch.object(c, "buscar", return_value=linhas))
        self.enterContext(mock.patch.object(c, "ampliar", return_value=[(7, "Aperte o ferimento com um pano limpo.")]))
        pedido = urllib.request.Request(self.url + "perguntar", headers={"Content-Type": "application/json"},
                                        data=json.dumps({"modelo": "qwen4", "mensagens": [
                                            {"papel": "usuario", "texto": "como estancar sangramento?"}]}).encode())
        with urllib.request.urlopen(pedido) as r:
            eventos = [json.loads(l) for l in r]
        self.assertEqual(eventos[0], {"fontes": [{"n": 1, "livro": "Primeiros socorros", "tema": "saude", "pagina": 2}]})
        self.assertEqual("".join(e.get("texto", "") for e in eventos), "Aperte o ferimento [1].")
        self.assertEqual(eventos[-1], {"fim": True})
        sistema, usuario = IAFalsa.pedidos[0]["messages"]
        self.assertIn("[1] Primeiros socorros, p. 2\nAperte o ferimento", sistema["content"])
        self.assertTrue(usuario["content"].endswith(chat.LEMBRETE))


if __name__ == "__main__":
    unittest.main()
