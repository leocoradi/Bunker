"""Teste do lampiao-backup numa BASE de mentira, em pastas temporárias. Só biblioteca padrão:

  python ferramentas/teste_backup.py
"""
import importlib.util
import io
import os
import shutil
import sqlite3
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from importlib.machinery import SourceFileLoader
from pathlib import Path
from unittest import mock

PASTA = Path(__file__).resolve().parent
_carregador = SourceFileLoader("lampiao_backup", str(PASTA / "lampiao-backup"))
backup = importlib.util.module_from_spec(importlib.util.spec_from_loader("lampiao_backup", _carregador))
_carregador.exec_module(backup)


class TesteBackup(unittest.TestCase):
    def setUp(self):
        tmp = Path(tempfile.mkdtemp(prefix="lampiao-backup-"))
        self.addCleanup(shutil.rmtree, tmp)
        self.base, self.destino, self.etc = tmp / "base", tmp / "disco", tmp / "etc-lampiao"
        entrada = self.base / "dados" / "conhecimento" / "entrada"
        (entrada / "saude").mkdir(parents=True)
        (entrada / ".enviando").mkdir()
        (self.base / "dados" / "conhecimento" / "indice").mkdir()
        self.destino.mkdir()
        self.etc.mkdir()
        (self.etc / "lampiao.conf").write_text("DONO=teste\n")
        (entrada / "saude" / "socorros.pdf").write_bytes(b"%PDF socorros")
        (entrada / ".enviando" / "tmp123.pdf").write_bytes(b"pela metade")
        (self.base / "dados" / "conhecimento" / "indice" / ".trava").touch()
        (self.base / "dados" / "atalho").symlink_to("conhecimento/entrada")
        self.indice = self.base / backup.INDICE
        with sqlite3.connect(self.indice) as con:
            con.execute("CREATE TABLE livros (titulo TEXT)")
            con.execute("INSERT INTO livros VALUES ('socorros')")
        con.close()
        self.enterContext(mock.patch.object(backup, "BASE", self.base))
        self.enterContext(mock.patch.object(backup, "CONFIG", {"lampiao": self.etc}))
        self.enterContext(mock.patch.object(backup, "mesmo_disco", return_value=False))

    def rodar(self, destino=None):
        saida, erro = io.StringIO(), io.StringIO()
        with mock.patch("sys.argv", ["lampiao-backup", str(destino or self.destino)]), redirect_stdout(saida), redirect_stderr(erro):
            codigo = backup.main()
        return codigo, saida.getvalue() + erro.getvalue()

    def test_copia_incremental_sem_apagar(self):
        codigo, saida = self.rodar()
        self.assertEqual(codigo, 0, saida)
        copia = self.destino / "lampiao" / "dados" / "conhecimento"
        self.assertEqual((copia / "entrada" / "saude" / "socorros.pdf").read_bytes(), b"%PDF socorros")
        self.assertFalse((copia / "entrada" / ".enviando").exists())
        self.assertFalse((copia / "indice" / ".trava").exists())
        self.assertEqual(os.readlink(self.destino / "lampiao" / "dados" / "atalho"), "conhecimento/entrada")
        self.assertEqual((self.destino / "config" / "lampiao" / "lampiao.conf").read_text(), "DONO=teste\n")
        with sqlite3.connect(copia / "indice" / "livros.sqlite") as con:
            self.assertEqual(con.execute("SELECT titulo FROM livros").fetchall(), [("socorros",)])
        con.close()
        self.assertTrue((self.base / "dados" / ".ultimo-backup").read_text().startswith("20"))
        self.assertEqual(list(self.destino.rglob("*.copiando")), [])

        # Segunda rodada: o PDF não muda; um PDF apagado da BASE continua no backup.
        (self.base / "dados" / "conhecimento" / "entrada" / "saude" / "socorros.pdf").unlink()
        codigo, saida = self.rodar()
        self.assertEqual(codigo, 0, saida)
        self.assertIn("sem mudança", saida)
        self.assertTrue((copia / "entrada" / "saude" / "socorros.pdf").exists())
        self.assertEqual(len((self.destino / "lampiao-backup.txt").read_text().splitlines()), 2)

    def test_recusas(self):
        codigo, saida = self.rodar(self.destino / "nao-montado")
        self.assertEqual(codigo, 1)
        self.assertIn("monte o disco", saida)
        self.assertFalse((self.destino / "nao-montado").exists())  # não cria a pasta
        with mock.patch.object(backup, "mesmo_disco", return_value=True):
            codigo, saida = self.rodar()
        self.assertEqual(codigo, 1)
        self.assertIn("mesmo disco", saida)
        codigo, saida = self.rodar(self.base / "dados")
        self.assertEqual(codigo, 1)
        self.assertEqual(list(self.destino.iterdir()), [])

    def test_falha_nao_marca_backup_completo(self):
        with mock.patch.object(backup, "copiar_arquivo", side_effect=OSError(5, "Erro de E/S")):
            codigo, saida = self.rodar()
        self.assertEqual(codigo, 1)
        self.assertIn("Erro de E/S", saida)
        self.assertFalse((self.base / "dados" / ".ultimo-backup").exists())
        self.assertIn("falhas", (self.destino / "lampiao-backup.txt").read_text())


if __name__ == "__main__":
    unittest.main()
