"""Confere que a lista dos interruptores é a mesma em todo lugar que a repete.

Os serviços que o painel liga e desliga aparecem em sete lugares; um serviço novo que entre em um só
liga no painel e é negado pelo polkit, ou some da manutenção. Só lê arquivos do repositório:

  python3 ferramentas/teste_listas.py
"""
import ast
import json
import re
import unittest
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent


def ler(caminho):
    return (RAIZ / caminho).read_text(encoding="utf-8")


def do_painel():
    return {s["servico"] for s in json.loads(ler("painel/servicos.json")) if "servico" in s}


def dos_ganchos():
    """Uma lista por gancho com regex (ligar, desligar, estado)."""
    listas = {}
    for gancho in json.loads(ler("sistema/controle/hooks.json")):
        regra = gancho["trigger-rule"]
        condicoes = regra.get("and", [regra])
        # Todo gancho exige o pedido da própria página do painel (ver test_so_da_pagina).
        regex = [c["match"]["regex"] for c in condicoes if c["match"].get("type") == "regex"]
        if regex:
            regra = regex[0]
            m = re.fullmatch(r"\^lampiao-\((.+)\)\\\.service\$", regra)
            listas[gancho["id"]] = {f"lampiao-{n}.service" for n in m.group(1).split("|")}
    return listas


def do_polkit():
    m = re.search(r"var interruptores = (\[.*?\]);", ler("sistema/polkit/50-lampiao-controle.rules"))
    return set(json.loads(m.group(1)))


def do_icone():
    m = re.search(r"^LIGAR=\((.*?)\)$", ler("ferramentas/lampiao-abrir"), re.M)
    return set(m.group(1).split())


def da_manutencao():
    arvore = ast.parse(ler("ferramentas/lampiao-manutencao"))
    for no in arvore.body:
        if isinstance(no, ast.Assign) and any(getattr(a, "id", "") == "INTERRUPTORES" for a in no.targets):
            return {k.value for k in no.value.keys}
    raise AssertionError("INTERRUPTORES não encontrado em lampiao-manutencao")


class TesteListas(unittest.TestCase):
    def test_mesma_lista(self):
        esperado = do_painel()
        self.assertTrue(esperado)
        fontes = {f"hooks.json ({g})": s for g, s in dos_ganchos().items()}
        self.assertEqual(set(fontes), {"hooks.json (ligar)", "hooks.json (desligar)", "hooks.json (estado)"})
        fontes |= {"polkit": do_polkit(), "lampiao-abrir (LIGAR)": do_icone(), "lampiao-manutencao": da_manutencao()}
        for nome, lista in fontes.items():
            with self.subTest(fonte=nome):
                self.assertEqual(lista, esperado, f"{nome} difere de painel/servicos.json")


    def test_cartoes_dizem_o_que_requerem(self):
        """O instalador só deixa no painel o cartão cujo "requer" existe; caminho relativo ou campo desconhecido o esconderia sempre."""
        for c in json.loads(ler("painel/servicos.json")):
            with self.subTest(cartao=c["nome"]):
                self.assertIn("requer", c)
                self.assertRegex(c["requer"], r"^(/|__BASE__/|__CASA__/)")
                self.assertNotRegex(c["requer"].replace("__BASE__", "").replace("__CASA__", ""), r"__[A-Z]+__")

    def test_so_da_pagina(self):
        """Sem Sec-Fetch-Site: same-origin, o webhook recusa: um site de fora chega em 127.0.0.1:8093 sem passar pelo Caddy."""
        exigido = {"type": "value", "value": "same-origin", "parameter": {"source": "header", "name": "Sec-Fetch-Site"}}
        for gancho in json.loads(ler("sistema/controle/hooks.json")):
            regra = gancho["trigger-rule"]
            with self.subTest(gancho=gancho["id"]):
                self.assertIn({"match": exigido}, regra.get("and", [regra]))


if __name__ == "__main__":
    unittest.main()
