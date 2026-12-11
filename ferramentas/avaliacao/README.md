# Avaliação do chat (benchmark)

Mede a busca e as respostas do `lampiao-chat` com 30 perguntas fixas (`perguntas.json`, campo `rel` = regex sem acento que marca o trecho relevante; `fora` = pergunta que o acervo não cobre). Roda com `/opt/lampiao/venv/bin/python3` (fastembed, sqlite-vec). Usa o `conhecimento.py` e o `SISTEMA`/`LEMBRETE` do `lampiao-chat` deste repositório.

## Variáveis de ambiente

| Variável | Para quê |
|---|---|
| `LAMPIAO_CONHECIMENTO` | **Obrigatória.** Raiz com `indice/livros.sqlite`. Use uma **cópia** do índice, nunca o de `/srv`. |
| `LAMPIAO_MODELO` | Pasta do modelo de embedding (padrão: `<raiz>/modelo`; pode apontar para o de produção, só leitura). |
| `LAMPIAO_IA` | Endereço do modelo de linguagem (padrão `http://127.0.0.1:8094`, o `lampiao-qwen4`). |
| `LAMPIAO_AVALIACAO_SAIDA` | Onde gravar resultados (padrão `./saida`). |

## Como rodar

```fish
set R (mktemp -d); mkdir $R/indice; cp /srv/lampiao/conhecimento/indice/livros.sqlite $R/indice/
cd ferramentas/avaliacao
env LAMPIAO_CONHECIMENTO=$R LAMPIAO_MODELO=/srv/lampiao/conhecimento/modelo LAMPIAO_AVALIACAO_SAIDA=$R/saida /opt/lampiao/venv/bin/python3 busca.py
```

- `busca.py [consultas.json]`: recall da busca (acerto@5/8/10/15 e MRR@15). Não usa o modelo de linguagem. Esperado com o índice Gemma de 45.574 trechos: **27/30 com 5 e 29/30 com 8**. Opcional: arquivo `{id: [consultas reformuladas]}`.
- `gerar.py <config> <ids>`: gera respostas pelo `lampiao-qwen4` e grava em `respostas.jsonl` (configs em `CONFIGS`, no próprio `gerar.py`; ids separados por vírgula, incluindo `C1`/`C2` para conversas de duas voltas).
- `conferir.py`: lê `respostas.jsonl` e confere se cada número citado com `[n]` está no trecho `n`, e em algum trecho.

## Cuidado com o `gerar.py`

O `lampiao-qwen4` atende **um pedido por vez** e é o mesmo que o chat usa. Só rode com `curl -s 127.0.0.1:8094/slots` mostrando `"is_processing": false`, em lotes pequenos, e anote o horário. `busca.py` e `conferir.py` não chamam o modelo de linguagem.

A relevância por regex tem margem de ±1–2 acertos; leia o resultado como comparação entre configurações, não como nota absoluta.
