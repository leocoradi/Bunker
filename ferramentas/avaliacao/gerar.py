"""Gera respostas com variações de prompt/trechos/raciocínio e guarda tudo para julgar.

uso: python3 gerar.py <config> <ids separados por vírgula>
config: atual5 | atual8 | atual8_pensa | enxuto5 | enxuto8 | enxuto8_pensa
atual* usa o SISTEMA, o LEMBRETE e a montagem (montar_conversa) do lampiao-chat deste repositório.
"""
import json, os, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from rag import AQUI, S, SISTEMA_ATUAL, LEMBRETE_ATUAL, SISTEMA_ENXUTO, chat_atual, recuperar, montar
from ia import chat, resumo

CONFIGS = {
    "atual5": (SISTEMA_ATUAL, LEMBRETE_ATUAL, 5, "off"),
    "atual8": (SISTEMA_ATUAL, LEMBRETE_ATUAL, 8, "off"),
    "atual8_pensa": (SISTEMA_ATUAL, LEMBRETE_ATUAL, 8, "low"),
    "enxuto5": (SISTEMA_ENXUTO, "", 5, "off"),
    "enxuto8": (SISTEMA_ENXUTO, "", 8, "off"),
    "enxuto8_pensa": (SISTEMA_ENXUTO, "", 8, "low"),
}
SEGUIDAS = {  # conversa de duas voltas: a 2ª pergunta depende da 1ª
    "C1": ["Cortei o dedo com faca e está sangrando, o que faço?", "E se não parar de sangrar?"],
    "C2": ["Como fazer iogurte em casa?", "E quanto tempo leva?"],
}

nome, ids = sys.argv[1], sys.argv[2].split(",")
sistema, lembrete, n, pensa = CONFIGS[nome]
perguntas = {p["id"]: p for p in json.load(open(os.path.join(AQUI, "perguntas.json")))}
arq = os.path.join(S, "respostas.jsonl")
for id_ in ids:
    historico, voltas = [], SEGUIDAS.get(id_, [perguntas.get(id_, {}).get("q")])
    for k, q in enumerate(voltas):
        anteriores = [m["content"] for m in historico if m["role"] == "user"]
        linhas = recuperar([q], n=n, anterior=anteriores[-1] if anteriores else None)
        fontes, partes, sis = montar(linhas, sistema)
        if sistema is SISTEMA_ATUAL:  # formato do chat: trechos na última mensagem do usuário
            msgs = chat_atual.montar_conversa(historico + [{"role": "user", "content": q}], partes)
        else:
            msgs = [{"role": "system", "content": sis}] + historico + [{"role": "user", "content": q + lembrete}]
        r = chat(msgs, raciocinio=pensa, max_tokens=4000 if pensa != "off" else 1500)
        m = r["choices"][0]["message"]
        texto = m.get("content") or ""
        reg = {"config": nome, "id": id_ + (f".{k+1}" if len(voltas) > 1 else ""), "q": q,
               "fontes": [f"[{f['n']}] {f['livro'][:40]} p.{f['pagina']}" for f in fontes],
               "chars_trechos": sum(len(p) for p in partes), **resumo(r),
               "raciocinio_chars": len(m.get("reasoning_content") or ""), "resposta": texto,
               "fim": r["choices"][0].get("finish_reason")}
        with open(arq, "a") as f:
            f.write(json.dumps(reg, ensure_ascii=False) + "\n")
        print(nome, reg["id"], {k2: reg[k2] for k2 in ("prompt_n", "prompt_s", "gen_n", "gen_s", "parede_s", "raciocinio_chars", "fim")}, flush=True)
        historico += [{"role": "user", "content": q}, {"role": "assistant", "content": texto}]
