"""Cliente mínimo do lampiao-qwen4 (LAMPIAO_IA, padrão 127.0.0.1:8094) para as medições. Só lê; não reconfigura nada."""
import json, os, time, urllib.request

IA = os.environ.get("LAMPIAO_IA", "http://127.0.0.1:8094")


def post(caminho, corpo, tempo=900):
    req = urllib.request.Request(IA + caminho, data=json.dumps(corpo).encode(),
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=tempo) as r:
        return json.load(r)


def tokens(texto):
    return len(post("/tokenize", {"content": texto})["tokens"])


def chat(mensagens, raciocinio="off", max_tokens=1500, temperatura=0.2, **extra):
    corpo = {"model": "qwen4", "messages": mensagens, "stream": False, "reasoning_effort": raciocinio,
             "temperature": temperatura, "max_tokens": max_tokens, **extra}
    t0 = time.time()
    r = post("/v1/chat/completions", corpo)
    r["_parede_s"] = round(time.time() - t0, 1)
    return r


def resumo(r):
    t = r.get("timings", {})
    return {"prompt_n": t.get("prompt_n"), "cache_n": t.get("cache_n"), "prompt_s": round(t.get("prompt_ms", 0) / 1000, 1),
            "prompt_tps": round(t.get("prompt_per_second", 0), 1), "gen_n": t.get("predicted_n"),
            "gen_s": round(t.get("predicted_ms", 0) / 1000, 1), "gen_tps": round(t.get("predicted_per_second", 0), 1),
            "parede_s": r.get("_parede_s")}
