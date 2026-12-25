"""Teste da busca híbrida (vetor + palavra) da base de conhecimento, sem o modelo de embedding.

Os vetores são montados à mão e o embutir() da pergunta é trocado por um fixo; o resto é o SQLite e o
sqlite-vec de verdade. Roda no CI:

  python ferramentas/teste_busca.py   (precisa de numpy e sqlite-vec)
"""
import importlib.util
import os
import shutil
import sqlite3
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import numpy as np

PASTA = Path(__file__).resolve().parent

# Esquema de antes da busca por palavra (índices que já estão em uso).
ESQUEMA_ANTIGO = """
CREATE TABLE meta (chave TEXT PRIMARY KEY, valor TEXT NOT NULL);
CREATE TABLE livros (id INTEGER PRIMARY KEY, caminho TEXT NOT NULL UNIQUE, tema TEXT NOT NULL, titulo TEXT NOT NULL,
  sha256 TEXT NOT NULL, tamanho INTEGER NOT NULL, mtime_ns INTEGER NOT NULL, paginas INTEGER NOT NULL,
  ocr INTEGER NOT NULL, indexado_em TEXT NOT NULL);
CREATE TABLE trechos (id INTEGER PRIMARY KEY, livro_id INTEGER NOT NULL REFERENCES livros(id) ON DELETE CASCADE,
  pagina INTEGER NOT NULL, texto TEXT NOT NULL, vetor BLOB NOT NULL);
"""


def vetor(angulo):
    """Vetor unitário no plano das duas primeiras dimensões: ângulo 0 é a pergunta; quanto maior, mais longe."""
    v = np.zeros(768, dtype=np.float32)
    v[0], v[1] = np.cos(angulo), np.sin(angulo)
    return v.tobytes()


# (caminho, tema, página, texto, ângulo em relação à pergunta)
TRECHOS = [
    ("saude/remedios.pdf", "saude", 3, "A amoxicilina é um antibiótico; a dose depende do peso.", 1.4),
    ("saude/remedios.pdf", "saude", 4, "Guarde os remédios longe do calor e da umidade.", 0.2),
    ("saude/socorros.pdf", "saude", 1, "Queimaduras leves: resfrie com água corrente por vinte minutos.", 1.3),
    ("energia/solar.pdf", "energia", 2, "O controlador de carga protege a bateria do painel.", 0.3),
    ("pao.pdf", "", 1, "Misture farinha, água e sal e deixe a massa crescer.", 0.25),
]


class TesteBusca(unittest.TestCase):
    def setUp(self):
        self.raiz = Path(tempfile.mkdtemp(prefix="lampiao-busca-"))
        self.addCleanup(shutil.rmtree, self.raiz)
        (self.raiz / "indice").mkdir()
        self.enterContext(mock.patch.dict(os.environ, LAMPIAO_CONHECIMENTO=str(self.raiz)))
        spec = importlib.util.spec_from_file_location("conhecimento_busca", PASTA / "conhecimento.py")
        self.c = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.c)
        self.enterContext(mock.patch.object(self.c, "embutir", side_effect=lambda textos, *a, **k: [vetor(0)] * len(textos)))

    def popular(self, con):
        livros = {}
        for caminho, tema, pagina, texto, angulo in TRECHOS:
            if caminho not in livros:
                livros[caminho] = con.execute(
                    "INSERT INTO livros (caminho, tema, titulo, sha256, tamanho, mtime_ns, paginas, ocr, indexado_em)"
                    " VALUES (?, ?, ?, '', 0, 0, 1, 0, '')", (caminho, tema, Path(caminho).stem)).lastrowid
            con.execute("INSERT INTO trechos (livro_id, pagina, texto, vetor) VALUES (?, ?, ?, ?)",
                        (livros[caminho], pagina, texto, vetor(angulo)))
        con.commit()

    def novo(self):
        con = self.c.abrir_banco(escrita=True)
        self.popular(con)
        con.close()

    def textos(self, *args, **kwargs):
        return [linha[3] for linha in self.c.buscar(*args, **kwargs)]

    def test_palavra_rara_vence_o_vetor(self):
        self.novo()
        # Pelo vetor, a amoxicilina é o 4º de 5; a palavra exata a traz para o topo.
        self.assertTrue(self.textos("dose de amoxicilina para criança", limite=2)[0].startswith("A amoxicilina"))
        # Sem palavra que case, a ordem é a do vetor.
        self.assertEqual(self.textos("xyzzy", limite=3), [t[3] for t in sorted(TRECHOS, key=lambda t: t[4])][:3])

    def test_acento_e_plural(self):
        self.novo()
        self.assertIn("Queimaduras", self.textos("queimadura", limite=1)[0])
        self.assertIn("antibiótico", self.textos("ANTIBIOTICOS", limite=1)[0])

    def test_tema_vale_para_as_duas_buscas(self):
        self.novo()
        self.assertEqual({l[1] for l in self.c.buscar("amoxicilina bateria", tema="energia")}, {"energia"})

    def test_distancia_e_a_do_vetor(self):
        self.novo()
        (linha,) = self.c.buscar("amoxicilina", limite=1)
        self.assertAlmostEqual(linha[4], 1 - np.cos(1.4), places=4)

    def test_indice_antigo(self):
        banco = self.raiz / "indice" / "livros.sqlite"
        con = sqlite3.connect(banco)
        con.executescript(ESQUEMA_ANTIGO)
        con.execute("INSERT INTO meta VALUES ('modelo', ?)", (self.c.MODELO,))
        self.popular(con)
        con.close()
        # Só leitura, antes do indexador: busca só por vetor, sem erro.
        self.assertFalse(self.textos("amoxicilina", limite=1)[0].startswith("A amoxicilina"))
        # O indexador abre para escrita e preenche a busca por palavra com os trechos que já existem.
        self.c.abrir_banco(escrita=True).close()
        self.assertTrue(self.textos("amoxicilina", limite=1)[0].startswith("A amoxicilina"))
        self.c.abrir_banco(escrita=True).close()  # segunda vez não refaz nem duplica
        with sqlite3.connect(banco) as con:
            self.assertEqual(con.execute("SELECT count(*) FROM trechos_fts WHERE trechos_fts MATCH 'amoxicilina'").fetchone()[0], 1)

    def test_apagar_livro_tira_da_busca_por_palavra(self):
        self.novo()
        con = self.c.abrir_banco(escrita=True)
        with con:
            con.execute("DELETE FROM livros WHERE caminho = 'saude/remedios.pdf'")  # cascata em trechos
        con.execute("INSERT INTO trechos_fts(trechos_fts, rank) VALUES ('integrity-check', 1)")
        con.close()
        self.assertNotIn("amoxicilina", " ".join(self.textos("amoxicilina", limite=5)))

    def test_palavras(self):
        p = self.c.palavras
        self.assertEqual(p("Como faço para tratar queimaduras?"), '"tratar"* OR "queimadura"*')
        self.assertEqual(p("o que é?"), "")
        self.assertEqual(p("dose", "dose de soro"), '"dose"* OR "soro"*')
        self.assertEqual(p('a"b OR c*'), "")  # só \w+ chega à consulta: nada de sintaxe do FTS5


if __name__ == "__main__":
    sys.path.insert(0, str(PASTA))
    unittest.main()
