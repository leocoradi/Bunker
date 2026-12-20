"""Peças comuns dos serviços HTTP do Lampião (lampiao-chat, lampiao-manutencao, lampiao-envio).

Respostas em JSON, leitura do pedido, validação das mensagens de uma conversa e a conversa em
streaming com a IA local (llama-server, API OpenAI). Só biblioteca padrão.
"""
import ipaddress
import json
import sys
import urllib.error
import urllib.request
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler

MENSAGENS_MAX = 12     # histórico que o navegador pode mandar (painel/conversa.js usa o mesmo)
TEXTO_MAX = 4000       # caracteres por mensagem
CORPO_MAX = 64 * 1024  # bytes do pedido


class ErroPedido(Exception):
    """Erro com o código HTTP e a mensagem para quem usa (em português)."""

    def __init__(self, status, mensagem):
        super().__init__(mensagem)
        self.status = status


def ia(url, corpo=None, tempo=10, nome="A IA", desligada="A IA está desligada."):
    """Abre o pedido à IA. nome entra nas mensagens de erro ("A IA", "O Qwen4"); desligada é o aviso sem conexão."""
    pedido = urllib.request.Request(
        url,
        data=None if corpo is None else json.dumps(corpo).encode(),
        headers={"Content-Type": "application/json"},
    )
    try:
        return urllib.request.urlopen(pedido, timeout=tempo)
    except urllib.error.HTTPError as e:
        if e.code == HTTPStatus.SERVICE_UNAVAILABLE:  # llama-server responde 503 enquanto carrega o modelo
            raise ErroPedido(e.code, f"{nome} está carregando o modelo (leva alguns minutos depois de ligar). Tente de novo já já.") from e
        raise ErroPedido(HTTPStatus.BAD_GATEWAY, f"{nome} recusou o pedido ({e.code}).") from e
    except (urllib.error.URLError, OSError) as e:
        raise ErroPedido(HTTPStatus.SERVICE_UNAVAILABLE, desligada) from e


def ler_mensagens(corpo):
    """Valida {"mensagens": [{"papel", "texto"}], ...}. Devolve (pedido, mensagens no formato da API OpenAI)."""
    try:
        pedido = json.loads(corpo)
    except ValueError:
        raise ErroPedido(HTTPStatus.BAD_REQUEST, "JSON inválido.") from None
    if not isinstance(pedido, dict):
        raise ErroPedido(HTTPStatus.BAD_REQUEST, "O pedido precisa ser um objeto.")
    mensagens = pedido.get("mensagens")
    if not isinstance(mensagens, list) or not 1 <= len(mensagens) <= MENSAGENS_MAX:
        raise ErroPedido(HTTPStatus.BAD_REQUEST, f"Mande de 1 a {MENSAGENS_MAX} 'mensagens'.")
    papeis = {"usuario": "user", "assistente": "assistant"}
    convertidas = []
    for m in mensagens:
        if (not isinstance(m, dict) or m.get("papel") not in papeis or not isinstance(m.get("texto"), str)
                or not m["texto"].strip() or len(m["texto"]) > TEXTO_MAX):
            raise ErroPedido(HTTPStatus.BAD_REQUEST, f"Cada mensagem precisa de 'papel' e de um 'texto' de até {TEXTO_MAX} caracteres.")
        convertidas.append({"role": papeis[m["papel"]], "content": m["texto"].strip()})
    if convertidas[-1]["role"] != "user":
        raise ErroPedido(HTTPStatus.BAD_REQUEST, "A última mensagem precisa ser do usuário.")
    return pedido, convertidas


def host_permitido(host):
    """lampiao.local ou um IP, com ou sem porta. Barra o DNS rebinding: um site cujo nome passa a apontar para
    127.0.0.1 manda o próprio nome no Host, e esse nome nunca é um IP."""
    nome = host.lower()
    if nome.startswith("["):  # IPv6 com porta: "[::1]:8096"
        nome = nome[1:].split("]")[0]
    elif nome.count(":") == 1:  # "nome:porta"
        nome = nome.split(":")[0]
    if nome == "lampiao.local":
        return True
    try:
        ipaddress.ip_address(nome)
    except ValueError:
        return False
    return True


class Handler(BaseHTTPRequestHandler):
    """Base dos serviços: registro no stderr, respostas JSON sem cache e a conversa em streaming."""

    sys_version = ""

    def parse_request(self):
        if not super().parse_request():
            return False
        if not host_permitido(self.headers.get("Host", "")):
            self.json(HTTPStatus.FORBIDDEN, {"erro": "Endereço não reconhecido."})
            return False
        return True

    def log_message(self, formato, *args):
        print(f"{self.address_string()} {formato % args}", file=sys.stderr, flush=True)

    def registrar(self, texto):
        print(f"{self.server_version}: {texto}", file=sys.stderr, flush=True)

    def json(self, status, dados):
        corpo = json.dumps(dados, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(corpo)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(corpo)

    def vivo(self):
        self.send_response(HTTPStatus.NO_CONTENT)
        self.send_header("Cache-Control", "no-store")
        self.end_headers()

    def ler_corpo_json(self):
        """Corpo de um POST em JSON, até CORPO_MAX; None se já respondeu o erro."""
        # Só JSON: um formulário de outro site não passa daqui sem a permissão de CORS, que estes serviços não dão.
        if self.headers.get_content_type() != "application/json":
            return self.json(HTTPStatus.UNSUPPORTED_MEDIA_TYPE, {"erro": "Mande JSON."})
        try:
            tamanho = int(self.headers.get("Content-Length", ""))
        except ValueError:
            return self.json(HTTPStatus.LENGTH_REQUIRED, {"erro": "Falta o tamanho do pedido."})
        if not 0 < tamanho <= CORPO_MAX:
            return self.json(HTTPStatus.REQUEST_ENTITY_TOO_LARGE, {"erro": "Pedido grande demais."})
        return self.rfile.read(tamanho)

    def conversar(self, abrir, primeiro, no_fim=None):
        """Responde em NDJSON: primeiro, os pedaços {"texto"} da IA, no_fim(resposta inteira) se houver, e {"fim": true}.

        abrir() abre o streaming SSE da IA (servico.ia com stream: true). Erro vira {"erro": "..."} na mesma resposta.
        """
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "application/x-ndjson; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Accel-Buffering", "no")
        self.end_headers()

        def enviar(dados):
            self.wfile.write(json.dumps(dados, ensure_ascii=False).encode() + b"\n")
            self.wfile.flush()

        resposta = ""
        try:
            enviar(primeiro)
            with abrir() as r:
                for linha in r:  # SSE: "data: {...}", por fim "data: [DONE]"
                    if not linha.startswith(b"data: "):
                        continue
                    if linha.strip() == b"data: [DONE]":
                        if no_fim:
                            enviar(no_fim(resposta))
                        return enviar({"fim": True})
                    pedaco = json.loads(linha[6:])
                    if "error" in pedaco:
                        erro = pedaco["error"]
                        return enviar({"erro": f"O modelo falhou: {erro.get('message', erro) if isinstance(erro, dict) else erro}"})
                    texto = (pedaco.get("choices") or [{}])[0].get("delta", {}).get("content") or ""
                    if texto:
                        resposta += texto
                        enviar({"texto": texto})
            enviar({"erro": "A resposta do modelo parou no meio."})
        except (BrokenPipeError, ConnectionResetError):
            pass  # o navegador cancelou; fechar a conexão com a IA interrompe a geração
        except ErroPedido as e:
            enviar({"erro": str(e)})
        except (OSError, ValueError) as e:
            self.registrar(f"falha falando com a IA: {e!r}")
            try:
                enviar({"erro": "A conversa com o modelo caiu. Tente de novo."})
            except OSError:
                pass
