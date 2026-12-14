"""Base de conhecimento do Lampião: caminhos, banco e modelo de embedding.

Usado por lampiao-indexar (escreve o índice), lampiao-mcp e lampiao-chat (só leem).
"""
import os
import sqlite3
import threading
from contextlib import closing
from pathlib import Path

import numpy as np

RAIZ = Path(os.environ.get("LAMPIAO_CONHECIMENTO", "/srv/lampiao/conhecimento")).resolve()
ENTRADA = RAIZ / "entrada"
BANCO = RAIZ / "indice" / "livros.sqlite"
CACHE_MODELO = Path(os.environ.get("LAMPIAO_MODELO", RAIZ / "modelo")).resolve()

# Trocar de modelo exige refazer todos os vetores (lampiao-reembutir ou apagar
# livros.sqlite e indexar de novo): vetores de modelos diferentes não se comparam.
# O EmbeddingGemma foi treinado para busca e distingue pergunta de trecho pelo prefixo
# (formato do cartão do modelo); o fastembed não aplica o prefixo sozinho.
MODELO = "google/embeddinggemma-300m"
DIMENSAO = 768
PERGUNTA = "task: search result | query: "
TRECHO = "title: none | text: "

# Os vetores ficam numa coluna comum e a busca usa vec_distance_cosine do
# sqlite-vec em todos os trechos. Para dezenas de milhares de trechos isso
# leva décimos de segundo, e assim apagar em cascata e filtrar por tema
# continuam sendo SQL simples.
ESQUEMA = """
CREATE TABLE IF NOT EXISTS meta (
  chave TEXT PRIMARY KEY,
  valor TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS livros (
  id INTEGER PRIMARY KEY,
  caminho TEXT NOT NULL UNIQUE,  -- relativo a entrada/
  tema TEXT NOT NULL,            -- primeira subpasta; '' na raiz
  titulo TEXT NOT NULL,
  sha256 TEXT NOT NULL,
  tamanho INTEGER NOT NULL,
  mtime_ns INTEGER NOT NULL,
  paginas INTEGER NOT NULL,
  ocr INTEGER NOT NULL,
  indexado_em TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS trechos (
  id INTEGER PRIMARY KEY,
  livro_id INTEGER NOT NULL REFERENCES livros(id) ON DELETE CASCADE,
  pagina INTEGER NOT NULL,
  texto TEXT NOT NULL,
  vetor BLOB NOT NULL
);
CREATE INDEX IF NOT EXISTS trechos_livro ON trechos(livro_id);
"""


class Erro(Exception):
    """Erro com mensagem para quem usa (em português)."""


def abrir_banco(escrita=False):
    import sqlite_vec

    if escrita:
        # O SQLite cria o arquivo com 0644; criado antes, ele respeita a umask do indexador
        # (0007) e o grupo lampiao continua podendo escrever, seja quem for que indexou.
        os.close(os.open(BANCO, os.O_CREAT | os.O_WRONLY, 0o660))
        con = sqlite3.connect(BANCO, timeout=60)
    elif not BANCO.exists():
        raise Erro(f"Índice não encontrado em {BANCO}. Rode lampiao-indexar.")
    else:
        con = sqlite3.connect(BANCO.as_uri() + "?mode=ro", uri=True, timeout=60)
    con.enable_load_extension(True)
    sqlite_vec.load(con)
    con.enable_load_extension(False)
    con.execute("PRAGMA foreign_keys = ON")
    if escrita:
        con.executescript(ESQUEMA)
        con.execute("INSERT OR IGNORE INTO meta VALUES ('modelo', ?)", (MODELO,))
        con.commit()
    (modelo,) = con.execute("SELECT valor FROM meta WHERE chave = 'modelo'").fetchone() or ("",)
    if modelo != MODELO:
        con.close()
        raise Erro(f"O índice foi feito com o modelo '{modelo}', não com '{MODELO}'. "
                   "Para converter sem perder o índice, siga 'Troca para o EmbeddingGemma' "
                   "em docs/arquitetura.md (lampiao-reembutir).")
    return con


_modelo = None
_carregando = threading.Lock()  # lampiao-chat atende em várias threads
_carregado = threading.Event()  # sinaliza que o modelo já foi carregado

def iniciar_carregamento_modelo(offline=False):
    """Inicia o carregamento do modelo de embedding em thread separada.
    Não bloqueia o serviço; o modelo ficará disponível após o carregamento.
    """
    threading.Thread(target=_carregar_em_thread, args=(offline,), daemon=True).start()

def _carregar_em_thread(offline=False):
    global _modelo
    with _carregando:
        _carregar(offline)
    _carregado.set()  # modelo carregado com sucesso

def embutir(textos, prefixo, offline=False):
    """Devolve o vetor de cada texto, já em bytes float32 para o sqlite-vec.

    prefixo: PERGUNTA para o que se busca, TRECHO para o que se indexa.

    offline=True nunca tenta baixar o modelo (MCP e chat); o indexador
    baixa na primeira vez, se houver internet.

    Se o modelo ainda não estiver pronto, levanta Erro para o chamador tratar.
    """
    global _modelo
    with _carregando:
        if _modelo is None:
            if not _carregado.wait(timeout=30):  # espera até 30s pelo carregamento
                raise Erro("Modelo de embedding ainda não disponível. Tente novamente em instantes.")
    vetores = []
    for v in _modelo.embed([prefixo + t for t in textos]):
        if v.shape != (DIMENSAO,):
            raise Erro(f"O modelo devolveu um vetor de tamanho {v.shape}, esperado ({DIMENSAO},).")
        vetores.append(v.astype("float32").tobytes())
    return vetores


def buscar(pergunta, tema=None, limite=5, anterior=None):
    """Trechos mais próximos da pergunta: (titulo, tema, pagina, texto, distancia, id), do mais próximo ao mais longe.

    anterior: pergunta anterior da conversa; entra na busca com peso 0,6, para "e quanto tempo leva?" achar o assunto.
    """
    con = abrir_banco()  # antes do modelo: sem índice, nem carrega o modelo
    with closing(con):
        if anterior:
            a, b = (np.frombuffer(v, dtype=np.float32) for v in embutir([pergunta, anterior], PERGUNTA, offline=True))
            # Peso menor para a anterior: ela ajuda a continuação, mas não toma a busca quando o assunto muda.
            vetor = (a + 0.6 * b).astype("float32").tobytes()
        else:
            (vetor,) = embutir([pergunta], PERGUNTA, offline=True)
        return con.execute(
            "SELECT l.titulo, l.tema, t.pagina, t.texto, vec_distance_cosine(t.vetor, :v) AS d, t.id"
            " FROM trechos t JOIN livros l ON l.id = t.livro_id"
            " WHERE :tema IS NULL OR l.tema = :tema"
            " ORDER BY d LIMIT :limite",
            {"v": vetor, "tema": tema or None, "limite": limite},
        ).fetchall()


def ampliar(ids, vizinhos=1):
    """Texto em volta de cada trecho: ele e os vizinhos da mesma página, emendados sem a sobreposição.

    Devolve [(id, texto)] na ordem de ids. Um trecho que já entrou no bloco de outro não ganha bloco próprio.
    """
    con = abrir_banco()
    with closing(con):
        usados, saida = set(), []
        for id_ in ids:
            if id_ in usados:
                continue
            janela = [(i, t) for i, t in con.execute(
                "SELECT v.id, v.texto FROM trechos t JOIN trechos v ON v.livro_id = t.livro_id AND v.pagina = t.pagina"
                " WHERE t.id = ? AND v.id BETWEEN ? AND ? ORDER BY v.id",
                (id_, id_ - vizinhos, id_ + vizinhos)) if i not in usados]
            usados.update(i for i, _ in janela)
            saida.append((id_, _emendar([t for _, t in janela])))
        return saida


def _emendar(textos):
    """Junta trechos seguidos, tirando o começo de cada um que repete o fim do anterior."""
    texto = textos[0]
    for proximo in textos[1:]:
        k = next((k for k in range(min(len(texto), len(proximo), 200), 0, -1) if texto.endswith(proximo[:k])), 0)
        texto += proximo[k:] if k else " " + proximo
    return texto


def _liberar_arvores():
    """huggingface_hub grava trees/*.json em 0600 (mkstemp); o serviço, em outro usuário do grupo, precisa ler."""
    for p in CACHE_MODELO.glob("models--*/trees/*.json"):
        try:
            p.chmod(p.stat().st_mode | 0o040)
        except PermissionError:
            pass


def _carregar(offline):
    global _modelo
    if offline:
        os.environ["HF_HUB_OFFLINE"] = "1"
    from fastembed import TextEmbedding

    try:
        _modelo = TextEmbedding(MODELO, cache_dir=str(CACHE_MODELO), local_files_only=offline)
    except Exception as e:
        raise Erro(f"Não consegui carregar o modelo de embedding de {CACHE_MODELO}: {e}. "
                   "Rode lampiao-indexar uma vez com internet para baixá-lo.") from e
    if not offline:
        _liberar_arvores()
