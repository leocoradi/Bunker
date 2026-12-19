#!/usr/bin/env python3
"""Prepara os dados dos testes do núcleo (pasta dada em LAMPIAO_TESTE_DADOS).

Para cada .zim de exemplo do openzim/zim-testing-suite, grava ao lado um .json com o que a biblioteca
oficial (python-libzim) lê: caminho, título, tipo, redirecionamento e SHA-256 do conteúdo de cada item.
O teste do leitor de ZIM do app confere item por item contra esse gabarito.

Uso: python3 -I preparar-dados.py PASTA   (PASTA com os .zim; precisa de: pip install libzim)
"""
import hashlib
import json
import sys
from pathlib import Path

from libzim.reader import Archive


def gabarito(caminho):
    a = Archive(caminho)
    itens = []
    for i in range(a.entry_count):
        e = a.get_entry_by_id(i)
        alvo = e.get_redirect_entry() if e.is_redirect else e
        while alvo.is_redirect:
            alvo = alvo.get_redirect_entry()
        item = alvo.get_item()
        itens.append({"caminho": e.path, "titulo": e.title, "destino": alvo.path, "mime": item.mimetype,
                      "sha256": hashlib.sha256(bytes(item.content)).hexdigest()})
    return {"novo": a.has_new_namespace_scheme, "inicial": a.main_entry.get_item().path if a.has_main_entry else None,
            "titulo": a.get_metadata("Title").decode() if "Title" in a.metadata_keys else None, "itens": itens}


for zim in sorted(Path(sys.argv[1]).glob("*.zim")):
    if zim.name.startswith("invalid."):
        continue
    (zim.parent / (zim.name + ".json")).write_text(json.dumps(gabarito(str(zim)), ensure_ascii=False))
    print("gabarito:", zim.name)
