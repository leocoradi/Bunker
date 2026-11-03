"""Base de conhecimento do Lampião: caminhos, banco e modelo de embedding.

Usado por lampiao-indexar (escreve o índice) e lampiao-mcp (só lê).
"""
import os
import sqlite3
from pathlib import Path

RAIZ = Path(os.environ.get("LAMPIAO_CONHECIMENTO", "/srv/lampiao/conhecimento")).resolve()
ENTRADA = RAIZ / "entrada"
BANCO = RAIZ / "indice" / "livros.sqlite"
CACHE_MODELO = Path(os.environ.get("LAMPIAO_MODELO", RAIZ / "modelo")).resolve()

# Trocar de modelo exige apagar livros.sqlite e indexar tudo de novo:
# vetores de modelos diferentes não se comparam.
MODELO = "sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2"
DIMENSAO = 384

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
                   f"Apague {BANCO} e rode lampiao-indexar de novo.")
    return con


_modelo = None


def embutir(textos, offline=False):
    """Devolve o vetor de cada texto, já em bytes float32 para o sqlite-vec.

    offline=True nunca tenta baixar o modelo (servidor MCP); o indexador
    baixa na primeira vez, se houver internet.
    """
    global _modelo
    if _modelo is None:
        if offline:
            os.environ["HF_HUB_OFFLINE"] = "1"
        from fastembed import TextEmbedding

        try:
            _modelo = TextEmbedding(MODELO, cache_dir=str(CACHE_MODELO), local_files_only=offline)
        except Exception as e:
            raise Erro(f"Não consegui carregar o modelo de embedding de {CACHE_MODELO}: {e}. "
                       "Rode lampiao-indexar uma vez com internet para baixá-lo.") from e
    vetores = []
    for v in _modelo.embed(list(textos)):
        if v.shape != (DIMENSAO,):
            raise Erro(f"O modelo devolveu um vetor de tamanho {v.shape}, esperado ({DIMENSAO},).")
        vetores.append(v.astype("float32").tobytes())
    return vetores
