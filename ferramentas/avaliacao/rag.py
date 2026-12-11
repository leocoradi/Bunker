"""RAG igual ao lampiao-chat, com variações para comparar.

Rodar com /opt/lampiao/venv/bin/python3 (fastembed, sqlite-vec). Variáveis de ambiente:
  LAMPIAO_CONHECIMENTO     raiz com indice/livros.sqlite (use uma CÓPIA, nunca o de /srv). Obrigatória.
  LAMPIAO_MODELO           pasta do modelo de embedding (padrão: <raiz>/modelo).
  LAMPIAO_AVALIACAO_SAIDA  onde gravar resultados (padrão: ./saida).
"""
import importlib.util, os, sys
from importlib.machinery import SourceFileLoader

AQUI = os.path.dirname(os.path.abspath(__file__))   # scripts e perguntas.json
FERR = os.path.dirname(AQUI)                         # ferramentas/ do repositório
if not os.environ.get("LAMPIAO_CONHECIMENTO"):
    sys.exit("Defina LAMPIAO_CONHECIMENTO com a raiz de uma cópia do índice (indice/livros.sqlite). Veja o README.")
S = os.path.abspath(os.environ.get("LAMPIAO_AVALIACAO_SAIDA", "saida"))  # resultados
os.makedirs(S, exist_ok=True)
os.environ["HF_HUB_OFFLINE"] = "1"
sys.path.insert(0, FERR)
sys.path.insert(0, AQUI)
import conhecimento as c  # noqa: E402

_spec = importlib.util.spec_from_loader("chat_atual", SourceFileLoader("chat_atual", os.path.join(FERR, "lampiao-chat")))
chat_atual = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(chat_atual)
assert str(c.BANCO).startswith(os.path.realpath(os.environ["LAMPIAO_CONHECIMENTO"])), c.BANCO

SISTEMA_ATUAL, LEMBRETE_ATUAL = chat_atual.SISTEMA, chat_atual.LEMBRETE

SISTEMA_ENXUTO = """Você é o assistente do Lampião, um acervo offline de livros para tempos sem internet.
Responda em português do Brasil, direto e prático; procedimentos em passos numerados.
Baseie a resposta só nos trechos abaixo (alguns estão em inglês: traduza). Cite a fonte com [n] logo depois de cada informação.
Números, doses, medidas e tempos só se estiverem escritos no trecho; se faltar ou o trecho estiver cortado, diga isso e indique livro e página.
Se os trechos não responderem, diga que não encontrou nos livros do Lampião.
Use unidades métricas e graus Celsius. Em saúde, lembre de procurar atendimento quando possível.

Trechos:
{trechos}"""


def recuperar(consultas, n=5, anterior=None):
    """consultas: lista de textos de busca. Uma só = busca do chat atual. Várias = intercaladas (round-robin), sem repetir."""
    if len(consultas) == 1:
        linhas = c.buscar(consultas[0], limite=n, anterior=anterior)
    else:
        listas = [c.buscar(q, limite=n) for q in consultas]
        vistos, linhas = set(), []
        for i in range(n):
            for l in listas:
                if i < len(l) and l[i][5] not in vistos and len(linhas) < n:
                    vistos.add(l[i][5]); linhas.append(l[i])
    return linhas


def montar(linhas, sistema):
    blocos = c.ampliar([l[5] for l in linhas])
    dados = {l[5]: (l[0], l[1], l[2]) for l in linhas}
    fontes, partes = [], []
    for k, (id_, texto) in enumerate(blocos, 1):
        titulo, tema, pagina = dados[id_]
        fontes.append({"n": k, "livro": titulo, "pagina": pagina, "id": id_})
        partes.append(f"[{k}] {titulo}, p. {pagina}\n{texto}")
    return fontes, partes, sistema.format(trechos="\n\n".join(partes) or "(nenhum trecho encontrado)")
