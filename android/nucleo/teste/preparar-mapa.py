#!/usr/bin/env python3
"""Monta um .pmtiles de teste (teste.pmtiles) para o recorte de mapas do app.

Gera um .mbtiles com tiles de conteúdo aleatório (um em cada quatro repetido, como mar e terra vazios)
de zoom 0 a 13 numa área do sudeste do Brasil, e converte com o programa oficial (go-pmtiles convert).
O teste compara o recorte do app com o arquivo de origem tile a tile e confere o resultado com pmtiles verify.

Uso: python3 -I preparar-mapa.py PASTA CAMINHO_DO_PMTILES   (CAMINHO_DO_PMTILES: o programa go-pmtiles)
"""
import math
import os
import random
import sqlite3
import subprocess
import sys

pasta, programa = sys.argv[1], sys.argv[2]
mb = os.path.join(pasta, "teste.mbtiles")
if os.path.exists(mb):
    os.remove(mb)
random.seed(42)
caixa = (-54.0, -26.0, -40.0, -14.0)  # oeste, sul, leste, norte


def x_de(lon, z):
    return min(2 ** z - 1, int((lon + 180) / 360 * 2 ** z))


def y_de(lat, z):
    r = math.radians(lat)
    return min(2 ** z - 1, int((1 - math.log(math.tan(r) + 1 / math.cos(r)) / math.pi) / 2 * 2 ** z))


repetidos = [os.urandom(40) for _ in range(3)]
con = sqlite3.connect(mb)
con.executescript("""
CREATE TABLE metadata (name text, value text);
CREATE TABLE tiles (zoom_level integer, tile_column integer, tile_row integer, tile_data blob);
""")
con.executemany("INSERT INTO metadata VALUES (?, ?)", [
    ("name", "teste"), ("format", "pbf"), ("minzoom", "0"), ("maxzoom", "13"),
    ("bounds", ",".join(map(str, caixa))), ("json", '{"vector_layers":[]}')])
linhas = []
for z in range(14):
    for x in range(x_de(caixa[0], z), x_de(caixa[2], z) + 1):
        for y in range(y_de(caixa[3], z), y_de(caixa[1], z) + 1):
            dado = random.choice(repetidos) if random.random() < 0.25 else os.urandom(random.randint(20, 400))
            linhas.append((z, x, 2 ** z - 1 - y, dado))  # mbtiles: y invertido (TMS)
con.executemany("INSERT INTO tiles VALUES (?, ?, ?, ?)", linhas)
con.commit()
con.close()
saida = os.path.join(pasta, "teste.pmtiles")
subprocess.run([programa, "convert", mb, saida], check=True)
os.remove(mb)
print(f"teste.pmtiles: {len(linhas)} tiles")
