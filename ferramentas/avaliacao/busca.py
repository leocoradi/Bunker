"""Recall da busca Gemma (cópia do índice em LAMPIAO_CONHECIMENTO) com 5, 8, 10 e 15 trechos. Relevância por regex sem acento (margem ±1-2)."""
import json, os, re, sys, time, unicodedata
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from rag import c, S, AQUI


def norm(t):
    return unicodedata.normalize("NFKD", t.lower().replace("\u00ad", "")).encode("ascii", "ignore").decode()


def relevante(p, texto):
    t = norm(texto)
    return all(re.search(r, t) for r in p["rel"])


def posicao(p, linhas):
    for i, l in enumerate(linhas, 1):
        if relevante(p, l[3]):
            return i
    return None


if __name__ == "__main__":
    perguntas = [p for p in json.load(open(os.path.join(AQUI, "perguntas.json"))) if not p.get("fora")]
    consultas = {}
    if len(sys.argv) > 1:  # arquivo {id: [consultas reformuladas]}
        consultas = json.load(open(sys.argv[1]))
    res, t0 = {}, time.time()
    for p in perguntas:
        qs = consultas.get(p["id"], [p["q"]])
        if len(qs) == 1:
            linhas = c.buscar(qs[0], limite=15, anterior=None if p["id"] in consultas else p.get("anterior"))
        else:
            from rag import recuperar
            linhas = recuperar(qs, n=15)
        res[p["id"]] = {"pos": posicao(p, linhas), "top": [(l[0][:30], l[2], round(l[4], 3)) for l in linhas[:5]]}
    print(f"{len(perguntas)} perguntas em {time.time()-t0:.1f}s")
    for k in (5, 8, 10, 15):
        hits = [i for i, r in res.items() if r["pos"] and r["pos"] <= k]
        print(f"acerto@{k}: {len(hits)}/{len(perguntas)}")
    mrr = sum(1 / r["pos"] for r in res.values() if r["pos"]) / len(perguntas)
    print(f"MRR@15: {mrr:.2f}")
    for i, r in res.items():
        print(i, r["pos"], r["top"][:3])
    json.dump(res, open(os.path.join(S, "busca-" + (os.path.basename(sys.argv[1]) if len(sys.argv) > 1 else "pergunta.json")), "w"), ensure_ascii=False, indent=1)
