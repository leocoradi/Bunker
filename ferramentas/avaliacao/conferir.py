"""Confere números das respostas contra os trechos: cada número citado com [n] está no trecho n? Está em algum trecho?

Números = sequências de dígitos (com , ou .). Ignora 1-digit list markers no início da linha e os próprios [n].
Saída por config: números verificáveis, % no trecho citado, % em algum trecho, lista de números que não estão em nenhum.
"""
import json, os, re, sys, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from rag import AQUI, S, c, recuperar
from gerar_cfg import CONFIGS_N

SEG = {"C1": ["Cortei o dedo com faca e está sangrando, o que faço?", "E se não parar de sangrar?"],
       "C2": ["Como fazer iogurte em casa?", "E quanto tempo leva?"]}
perguntas = {p["id"]: p for p in json.load(open(os.path.join(AQUI, "perguntas.json")))}
NUM = re.compile(r"(?<![\w\[])(\d+(?:[.,]\d+)?)(?![\w\]])")


def blocos(id_, n):
    if "." in id_:
        base, k = id_.split(".")
        q, ant = SEG[base][int(k) - 1], (SEG[base][int(k) - 2] if int(k) > 1 else None)
    else:
        q, ant = perguntas[id_]["q"], None
    linhas = recuperar([q], n=n, anterior=ant)
    pag = {l[5]: f"p. {l[2]} " for l in linhas}  # o cabeçalho "[n] livro, p. X" também vai no prompt
    return [pag[i] + t for i, t in c.ampliar([l[5] for l in linhas])], q


def nums(t):
    return {x.replace(",", ".") for x in NUM.findall(t)}


cache, tot = {}, collections.defaultdict(lambda: collections.Counter())
fora = collections.defaultdict(list)
for l in open(os.path.join(S, "respostas.jsonl")):
    r = json.loads(l)
    n = CONFIGS_N[r["config"]]
    if (r["id"], n) not in cache:
        cache[(r["id"], n)] = blocos(r["id"], n)
    bl, q = cache[(r["id"], n)]
    todos = set().union(*(nums(b) for b in bl)) | nums(q)
    for linha in r["resposta"].splitlines():
        linha_sem_marca = re.sub(r"^\s*(\d+\.|[-*])\s+", "", linha)
        cits = [int(x) for x in re.findall(r"\[(\d+)\]", linha_sem_marca)]
        for x in nums(re.sub(r"\[\d+\]", "", linha_sem_marca)):
            if x in {"0", "1"}:
                continue
            tot[r["config"]]["numeros"] += 1
            if x in todos:
                tot[r["config"]]["em_algum"] += 1
            else:
                fora[r["config"]].append(f"{r['id']}:{x}")
            if cits:
                tot[r["config"]]["citados"] += 1
                if any(1 <= k <= len(bl) and x in nums(bl[k - 1]) for k in cits):
                    tot[r["config"]]["no_citado"] += 1
for cfg, t in tot.items():
    print(f"{cfg:14} números {t['numeros']:3} | em algum trecho {t['em_algum']/t['numeros']:.0%} | "
          f"com [n]: {t['citados']} e {t['no_citado']/max(t['citados'],1):.0%} no trecho citado | fora: {' '.join(fora[cfg])}")
