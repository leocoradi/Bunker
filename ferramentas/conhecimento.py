"""Base de conhecimento do Lampião: caminhos, banco e modelo de embedding.

Usado por lampiao-indexar (escreve o índice), lampiao-mcp e lampiao-chat (só leem).
"""
import os
import re
import sqlite3
import threading
from contextlib import closing
from pathlib import Path

import numpy as np

RAIZ = Path(os.environ.get("LAMPIAO_CONHECIMENTO", "/srv/lampiao/conhecimento")).resolve()
ENTRADA = RAIZ / "entrada"
BANCO = RAIZ / "indice" / "livros.sqlite"
CACHE_MODELO = Path(os.environ.get("LAMPIAO_MODELO", RAIZ / "modelo")).resolve()

# Trocar de modelo exige refazer todos os vetores (apagar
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
-- Busca por palavra, ao lado da busca por vetor. Índice "external content": o texto fica só em trechos,
-- e os gatilhos mantêm as duas tabelas juntas (inclusive no DELETE em cascata a partir de livros).
CREATE VIRTUAL TABLE IF NOT EXISTS trechos_fts USING fts5(
  texto, content='trechos', content_rowid='id', tokenize='unicode61 remove_diacritics 2'
);
CREATE TRIGGER IF NOT EXISTS trechos_fts_ins AFTER INSERT ON trechos BEGIN
  INSERT INTO trechos_fts(rowid, texto) VALUES (new.id, new.texto);
END;
CREATE TRIGGER IF NOT EXISTS trechos_fts_del AFTER DELETE ON trechos BEGIN
  INSERT INTO trechos_fts(trechos_fts, rowid, texto) VALUES ('delete', old.id, old.texto);
END;
"""
# Palavras de quase toda pergunta, que não dizem o assunto: ficam fora da busca por palavra.
VAZIAS = set("""
a o as os um uma uns umas de do da dos das em no na nos nas ao aos por pelo pela pelos pelas para pra com sem
e ou mas se que qual quais quanto quanta quantos quantas como onde quando porque quem
eu voce você ele ela nos nós eles elas meu minha seu sua isso isto esse essa este esta aquele aquela
ser sao são esta está estao estão tem têm ter fazer faz faço posso pode devo deve preciso precisa
mais menos muito pouco tambem também ja já nao não sim
the and or of to in on for with how what when where which is are do does can should
""".split())
RRF = 60         # constante da fusão por posição (Cormack et al., 2009): cada lista dá 1 / (RRF + posição)
CANDIDATOS = 30  # trechos de cada busca que entram na fusão


def pdfs_da_entrada():
    """PDFs que o indexador considera: {caminho relativo a entrada/: Path}. Ignora o que começa com ponto."""
    return {
        p.relative_to(ENTRADA).as_posix(): p
        for p in sorted(ENTRADA.rglob("*"))
        if p.suffix.lower() == ".pdf" and p.is_file()
        and not any(parte.startswith(".") for parte in p.relative_to(ENTRADA).parts)
    }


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
        if con.execute("INSERT OR IGNORE INTO meta VALUES ('palavras', '1')").rowcount:
            # Índice feito antes da busca por palavra: preenche com os trechos que já existem, sem refazer vetores.
            con.execute("INSERT INTO trechos_fts(trechos_fts) VALUES ('rebuild')")
        con.commit()
    (modelo,) = con.execute("SELECT valor FROM meta WHERE chave = 'modelo'").fetchone() or ("",)
    if modelo != MODELO:
        con.close()
        raise Erro(f"O índice foi feito com o modelo '{modelo}', não com '{MODELO}'. "
                   "Para trocar de modelo, apague o índice (livros.sqlite) e rode lampiao-indexar, que o refaz a partir dos PDFs.")
    return con


_modelo = None
_carregando = threading.Lock()  # lampiao-chat atende em várias threads


def embutir(textos, prefixo, offline=False):
    """Devolve o vetor de cada texto, já em bytes float32 para o sqlite-vec.

    prefixo: PERGUNTA para o que se busca, TRECHO para o que se indexa.

    offline=True nunca tenta baixar o modelo (MCP e chat); o indexador
    baixa na primeira vez, se houver internet.
    """
    with _carregando:
        if _modelo is None:
            _carregar(offline)
    vetores = []
    for v in _modelo.embed([prefixo + t for t in textos]):
        if v.shape != (DIMENSAO,):
            raise Erro(f"O modelo devolveu um vetor de tamanho {v.shape}, esperado ({DIMENSAO},).")
        vetores.append(v.astype("float32").tobytes())
    return vetores


def palavras(*textos):
    """Consulta FTS5 com as palavras que dizem o assunto, cada uma como prefixo, ligadas por OR. '' se não sobrar nenhuma.

    shortcut: sem radical do português; só tira o "s" final ("queimaduras" acha "queimadura" e "queimaduras").
    Evoluir para um stemmer se plurais em "ões"/"ães" ou verbos conjugados fizerem falta.
    """
    termos = []
    for t in re.findall(r"\w+", " ".join(textos).lower()):
        if len(t) < 3 or t in VAZIAS:
            continue
        if len(t) > 4 and t.endswith("s"):
            t = t[:-1]
        if t not in termos:
            termos.append(t)
    return " OR ".join(f'"{t}"*' for t in termos)


def buscar(pergunta, tema=None, limite=5, anterior=None):
    """Trechos para a pergunta: (titulo, tema, pagina, texto, distancia, id), do mais relevante ao menos.

    Junta duas buscas pela posição de cada trecho em cada uma (reciprocal rank fusion): a por vetor acha o
    sentido, mesmo em outra língua; a por palavra acha nome de remédio, peça ou planta que o vetor confunde.
    distancia é sempre a do vetor (cosseno), também no trecho que só a busca por palavra achou.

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
        filtro = {"v": vetor, "tema": tema or None, "n": max(limite, CANDIDATOS)}
        listas = [[i for (i,) in con.execute(
            "SELECT t.id FROM trechos t JOIN livros l ON l.id = t.livro_id"
            " WHERE :tema IS NULL OR l.tema = :tema"
            " ORDER BY vec_distance_cosine(t.vetor, :v) LIMIT :n", filtro)]]
        consulta = palavras(pergunta, anterior or "")
        # Índice feito antes desta versão não tem a tabela até o lampiao-indexar rodar: aí fica só o vetor.
        if consulta and con.execute("SELECT 1 FROM sqlite_master WHERE name = 'trechos_fts'").fetchone():
            listas.append([i for (i,) in con.execute(
                "SELECT f.rowid FROM trechos_fts f JOIN trechos t ON t.id = f.rowid JOIN livros l ON l.id = t.livro_id"
                " WHERE trechos_fts MATCH :q AND (:tema IS NULL OR l.tema = :tema)"
                " ORDER BY bm25(trechos_fts) LIMIT :n", {**filtro, "q": consulta})])
        nota = {}
        for lista in listas:
            for posicao, i in enumerate(lista, 1):
                nota[i] = nota.get(i, 0) + 1 / (RRF + posicao)
        ids = sorted(nota, key=lambda i: (-nota[i], i))[:limite]
        if not ids:
            return []
        linhas = {l[5]: l for l in con.execute(
            "SELECT l.titulo, l.tema, t.pagina, t.texto, vec_distance_cosine(t.vetor, ?), t.id"
            f" FROM trechos t JOIN livros l ON l.id = t.livro_id WHERE t.id IN ({','.join('?' * len(ids))})",
            (vetor, *ids))}
        return [linhas[i] for i in ids]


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
        except OSError:
            # Arquivo de outro dono, ou modelo/ só leitura (o lampiao-indexar.service só escreve em indice/).
            # Ajuste de permissão é cortesia: não pode impedir a indexação.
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
