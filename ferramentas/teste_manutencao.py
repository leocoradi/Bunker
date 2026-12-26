"""Teste do lampiao-manutencao: divisão da documentação, lista fechada de ações, diagnóstico de um serviço
e conversa contra uma IA falsa.

Não precisa do systemd, do modelo de embedding nem do Qwen4 (diagnóstico e busca são trocados por fixos):

  /opt/lampiao/venv/bin/python3 ferramentas/teste_manutencao.py
"""
import importlib.util
import json
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from importlib.machinery import SourceFileLoader
from pathlib import Path
from unittest import mock

PASTA = Path(__file__).resolve().parent
sys.path.insert(0, str(PASTA))
_carregador = SourceFileLoader("lampiao_manutencao", str(PASTA / "lampiao-manutencao"))
m = importlib.util.module_from_spec(importlib.util.spec_from_loader("lampiao_manutencao", _carregador))
_carregador.exec_module(m)

RESPOSTA = ("A Biblioteca caiu [1].\n", "AÇÃO: reiniciar lampiao-kiwix.service\n",
            "AÇÃO: reiniciar caddy.service\n", "ACAO: apagar lampiao-kiwix.service\n")


class IAFalsa(BaseHTTPRequestHandler):
    pedidos = []

    def log_message(self, *args):
        pass

    def do_POST(self):
        IAFalsa.pedidos.append(json.loads(self.rfile.read(int(self.headers["Content-Length"]))))
        self.send_response(200)
        self.end_headers()
        for pedaco in RESPOSTA:
            self.wfile.write(b"data: " + json.dumps({"choices": [{"delta": {"content": pedaco}}]}).encode() + b"\n\n")
        self.wfile.write(b"data: [DONE]\n\n")


def subir(handler):
    servidor = ThreadingHTTPServer(("127.0.0.1", 0), handler)
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    return servidor


def unidade(ativo="active", desde=60, reinicios=0, resultado="success"):
    return {"Id": "x", "LoadState": "loaded", "ActiveState": ativo, "Result": resultado, "NRestarts": str(reinicios),
            "ActiveEnterTimestampMonotonic": str(int((time.monotonic() - desde) * 1e6))}


class TesteManutencao(unittest.TestCase):
    def test_secoes(self):
        md = "# Manual\nIntro.\n## Problemas\n```fish\n# comentário, não título\nsudo x\n```\nTexto.\n### Kiwix\nCaiu.\n## Outra\n"
        s = m.secoes(md, "manual")
        self.assertEqual([t for t, _ in s], ["manual › Manual", "manual › Manual › Problemas", "manual › Manual › Problemas › Kiwix"])
        self.assertIn("# comentário, não título", s[1][1])

    def test_secoes_corta_no_limite(self):
        md = "# T\n" + "\n\n".join(["p" * 500] * 5) + "\n\n" + "z" * 3000
        for _, texto in m.secoes(md, "a"):
            self.assertLessEqual(len(texto), m.TRECHO_MAX)

    def test_acoes_so_da_lista(self):
        acoes = m.acoes_da_resposta("".join(RESPOSTA) + "AÇÃO: reiniciar lampiao-kiwix.service\n")
        self.assertEqual(acoes, [{"verbo": "reiniciar", "servico": "lampiao-kiwix.service", "rotulo": "Reiniciar Biblioteca"}])
        self.assertEqual(m.acoes_da_resposta("Talvez reiniciar lampiao-kiwix.service"), [])  # só em linha própria

    def test_conferir_unidade(self):
        kiwix, url = m.INTERRUPTORES["lampiao-kiwix.service"]
        casos = [
            # (estado da unidade, resposta HTTP, estado esperado, tem botão)
            (unidade("inactive"), None, "ok", False),
            (unidade("failed", resultado="exit-code"), None, "falha", True),
            (unidade(), (True, 200), "ok", False),
            (unidade(reinicios=3), (True, 200), "atencao", False),
            (unidade(desde=30), (False, None), "ok", False),        # acabou de ligar: ligando
            (unidade(desde=3600), (False, None), "falha", True),     # ligado há 1 h e sem resposta
            (unidade(desde=3600), (False, 502), "falha", True),
        ]
        for d, http, esperado, botao in casos:
            with self.subTest(d=d["ActiveState"], http=http), \
                    mock.patch.object(m, "responde", return_value=http), mock.patch.object(m, "registros", return_value=[]):
                i = m.conferir_unidade("lampiao-kiwix.service", d, kiwix, url, base=False)
                self.assertEqual(i["estado"], esperado, i)
                self.assertEqual(bool(i["acoes"]), botao)
        with mock.patch.object(m, "registros", return_value=[]):
            self.assertEqual(m.conferir_unidade("caddy.service", unidade("inactive"), "Caddy", None, base=True)["estado"], "falha")
            self.assertEqual(m.conferir_unidade("caddy.service", unidade("failed"), "Caddy", None, base=True)["acoes"], [])
            self.assertEqual(m.conferir_unidade("x.service", None, "X", None, base=False)["estado"], "atencao")

    def test_conferir_backup(self):
        with tempfile.TemporaryDirectory() as dados:
            self.assertEqual(m.conferir_backup(dados)["estado"], "atencao")  # nunca feito
            Path(dados, ".ultimo-backup").write_text("2026-12-01T10:00:00 10 copiados, 0 sem mudança, 0 falhas\n")
            recente = m.conferir_backup(dados, agora=datetime(2026, 12, 20))
            self.assertEqual((recente["estado"], recente["detalhe"]), ("ok", "Último backup completo em 01/12/2026, há 18 dias."))
            self.assertEqual(m.conferir_backup(dados, agora=datetime(2027, 1, 15))["estado"], "atencao")
            Path(dados, ".ultimo-backup").write_text("lixo")
            self.assertEqual(m.conferir_backup(dados)["estado"], "atencao")

    def test_ler_pedido_recusa(self):
        for corpo in (b"x", b"[]", b'{"mensagens": []}', b'{"mensagens": [{"papel": "assistente", "texto": "oi"}]}',
                      json.dumps({"mensagens": [{"papel": "usuario", "texto": "x" * 4001}]}).encode()):
            with self.subTest(corpo=corpo[:30]), self.assertRaises(m.ErroPedido):
                m.ler_pedido(corpo)

    def test_conversa(self):
        ia = subir(IAFalsa)
        self.addCleanup(ia.server_close)
        self.addCleanup(ia.shutdown)
        servidor = subir(m.Manutencao)
        self.addCleanup(servidor.server_close)
        self.addCleanup(servidor.shutdown)
        diag = {"quando": "17/12/2026 15:00", "commit": "abc", "itens": [
            m.item("Biblioteca (lampiao-kiwix.service)", "falha", "Caiu.", ["erro: porta ocupada"],
                   [m.acao("reiniciar", "lampiao-kiwix.service")])]}
        self.enterContext(mock.patch.object(m, "IA", f"http://127.0.0.1:{ia.server_port}"))
        self.enterContext(mock.patch.object(m, "diagnosticar", return_value=diag))
        buscar = self.enterContext(mock.patch.object(m.DOC, "buscar", return_value=[("manual › Problemas", "Reinicie.")]))
        url = f"http://127.0.0.1:{servidor.server_port}/manutencao/api/"
        with urllib.request.urlopen(url + "vivo") as r:
            self.assertEqual(r.status, 204)
        pedido = urllib.request.Request(url + "perguntar", headers={"Content-Type": "application/json"},
                                        data=json.dumps({"mensagens": [{"papel": "usuario", "texto": "o que houve?"}]}).encode())
        with urllib.request.urlopen(pedido) as r:
            eventos = [json.loads(l) for l in r]
        self.assertEqual(eventos[0], {"fontes": [{"n": 1, "secao": "manual › Problemas"}]})
        self.assertEqual(eventos[-2], {"acoes": [m.acao("reiniciar", "lampiao-kiwix.service")]})
        self.assertEqual(eventos[-1], {"fim": True})
        self.assertIn("Biblioteca", buscar.call_args.args[0])  # o problema entra na busca
        sistema = IAFalsa.pedidos[-1]["messages"][0]["content"]
        self.assertIn("[FALHA] Biblioteca", sistema)
        self.assertIn("registro: erro: porta ocupada", sistema)
        self.assertIn("[1] manual › Problemas\nReinicie.", sistema)

    def test_ia_desligada(self):
        servidor = subir(m.Manutencao)
        self.addCleanup(servidor.server_close)
        self.addCleanup(servidor.shutdown)
        self.enterContext(mock.patch.object(m, "IA", "http://127.0.0.1:9"))
        self.enterContext(mock.patch.object(m, "diagnosticar", return_value={"quando": "", "commit": "", "itens": []}))
        self.enterContext(mock.patch.object(m.DOC, "buscar", return_value=[]))
        pedido = urllib.request.Request(f"http://127.0.0.1:{servidor.server_port}/manutencao/api/perguntar",
                                        headers={"Content-Type": "application/json"},
                                        data=json.dumps({"mensagens": [{"papel": "usuario", "texto": "oi"}]}).encode())
        with urllib.request.urlopen(pedido) as r:
            eventos = [json.loads(l) for l in r]
        self.assertIn("Qwen4 está desligado", eventos[-1]["erro"])


if __name__ == "__main__":
    unittest.main()
