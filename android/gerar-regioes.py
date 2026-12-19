#!/usr/bin/env python3
"""Gera a lista de regiões do app (assets/www/instalar/regioes.json): países e estados (ou províncias) com a caixa de cada um,
para a página de instalação montar os recortes do mapa sem internet nem serviço de busca.

Fonte: Natural Earth 1:10m (domínio público), arquivos ne_10m_admin_0_countries.geojson e
ne_10m_admin_1_states_provinces.geojson de github.com/nvkelso/natural-earth-vector (pasta geojson/).
Uso: python3 android/gerar-regioes.py PASTA_DOS_GEOJSON > android/app/src/main/assets/www/instalar/regioes.json

Formato: [{"c": "BR", "n": "Brasil", "b": [oeste, sul, leste, norte], "r": [{"n": "São Paulo", "b": [...]}, ...]}, ...]
A caixa de um país com territórios longe (França e Guiana, ilhas do outro lado da linha de data)
cobre só o território principal e o que fica perto dele: senão o recorte viraria meio planeta.
"""
import json
import math
import sys
from pathlib import Path

FOLGA = 15  # graus em volta do território principal em que uma ilha ou exclave ainda entra na caixa


def poligonos(geometria):
    if geometria["type"] == "Polygon":
        return [geometria["coordinates"][0]]
    return [p[0] for p in geometria["coordinates"]]


def caixa_de(anel):
    xs = [p[0] for p in anel]
    ys = [p[1] for p in anel]
    return [min(xs), min(ys), max(xs), max(ys)]


def area(anel):
    return abs(sum(x1 * y2 - x2 * y1 for (x1, y1), (x2, y2) in zip(anel, anel[1:]))) / 2


def cruza(a, b):
    return a[0] <= b[2] and b[0] <= a[2] and a[1] <= b[3] and b[1] <= a[3]


def caixa(geometria):
    aneis = poligonos(geometria)
    principal = max(aneis, key=area)
    perto = caixa_de(principal)
    perto = [perto[0] - FOLGA, perto[1] - FOLGA, perto[2] + FOLGA, perto[3] + FOLGA]
    caixas = [caixa_de(a) for a in aneis]
    caixas = [c for c in caixas if cruza(c, perto) and c[2] - c[0] < 180]
    b = [min(c[0] for c in caixas), min(c[1] for c in caixas), max(c[2] for c in caixas), max(c[3] for c in caixas)]
    # Arredonda para fora (2 casas): a caixa nunca corta a borda.
    b = [math.floor(b[0] * 100) / 100, math.floor(b[1] * 100) / 100, math.ceil(b[2] * 100) / 100, math.ceil(b[3] * 100) / 100]
    return [max(-180, b[0]), max(-85, b[1]), min(180, b[2]), min(85, b[3])]


def main():
    pasta = Path(sys.argv[1])
    paises = {}
    for f in json.loads((pasta / "ne_10m_admin_0_countries.geojson").read_text())["features"]:
        p = f["properties"]
        codigo = p["ISO_A2_EH"] if p["ISO_A2"] == "-99" else p["ISO_A2"]
        if codigo == "-99" or not f["geometry"] or codigo in paises:
            continue
        paises[codigo] = {"c": codigo, "n": p["NAME_PT"] or p["NAME"], "b": caixa(f["geometry"]), "r": []}
    for f in json.loads((pasta / "ne_10m_admin_1_states_provinces.geojson").read_text())["features"]:
        p = f["properties"]
        pais = paises.get(p["iso_a2"])
        if pais is None or not f["geometry"]:
            continue
        nome = p["name_pt"] or p["name"] or p["name_en"]
        if nome:
            pais["r"].append({"n": nome, "b": caixa(f["geometry"])})
    saida = []
    for pais in sorted(paises.values(), key=lambda x: x["n"]):
        nomes = {}
        for r in pais["r"]:
            nomes.setdefault(r["n"], []).append(r)
        # Nome repetido no mesmo país (raro): só o primeiro, para a escolha não ficar ambígua.
        pais["r"] = sorted((v[0] for v in nomes.values()), key=lambda r: r["n"])
        saida.append(pais)
    json.dump(saida, sys.stdout, ensure_ascii=False, separators=(",", ":"))
    sys.stdout.write("\n")


if __name__ == "__main__":
    main()
