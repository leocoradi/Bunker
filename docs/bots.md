# Time de bots do Lampião

Catorze bots especializados, cada um um perfil do Hermes (`lampiao-<nome>`). Trabalham pelo Kanban do Hermes, no board `default`, tenant `lampiao`. Cada card de bot usa `--workspace worktree:/mnt/dados/Bunker`: o Hermes cria uma cópia de trabalho (git worktree) com branch própria por card, para dois bots em paralelo não trocarem a branch um do outro nem mexerem no que está aberto em `/mnt/dados/Bunker`. As regras comuns estão em [`bots/comum.md`](../bots/comum.md) e a função de cada um em `bots/<nome>.md`.

## Modelos

Só dois provedores: Claude (Anthropic) e Nvidia.

| Modelo | ID | Custo por 1M tokens (entrada / saída) | Testado em 06/11/2026 |
|---|---|---|---|
| Claude Haiku 5.5 | `claude-haiku-5-5` | US$ 0,10 / 0,50 | respondeu em 7 s |
| Claude Sonnet 5.5 | `claude-sonnet-5-5` | US$ 2 / 10 | respondeu em 5 s |
| Claude Opus 5.5 | `claude-opus-5-5` | US$ 4 / 20 | respondeu em 6 s |
| Nemotron 3.5 Lightning | `nvidia/nemotron-3.5-lightning-30b-a3b` | sem custo na tabela | respondeu em 5 s |

O `nvidia/nemotron-3-super-120b-a12b` aparece no perfil `icarus-evals`, mas a Nvidia devolve 404 para a sua chave: não está liberado e não entra no time.

O Claude entra pela assinatura do Claude Code (OAuth), não por cobrança por token. O custo da tabela serve para estimar e comparar.

## Roteamento por complexidade

| Nível | Quando | Modelo | Esforço | Fallback |
|---|---|---|---|---|
| 1. Leve | formatação, renomear, resumo, triagem, checagem simples, doc curta | `claude-haiku-5-5` | low | Nemotron |
| 2. Médio | implementar função, bug localizado, testes, ajuste de UI, revisar diff pequeno | `claude-sonnet-5-5` | medium | Opus |
| 3. Complexo | arquitetura, refatoração grande, bug difícil, decisão de design, revisão final, segurança | `claude-opus-5-5` | high | Sonnet |
| Travado | o Opus falhou duas vezes na mesma tarefa | `claude-opus-5-5` | **max**, uma tentativa | nenhum: para e entrega o diagnóstico |

O Nemotron foi segundo fallback dos níveis 2 e 3 de 06/11 a 14/12/2026, para o time seguir mais devagar se a Anthropic caísse. Saiu em 14/12/2026 (auditoria): na rodada de 11/12 ele aprovou revisões sem os números pedidos, e uma aprovação fraca passava por aprovação normal. Agora, sem Anthropic, os níveis 2 e 3 param.

### Como funciona no Hermes

- **Modelo padrão:** `model.default` do perfil.
- **Esforço:** `agent.reasoning_overrides` por modelo, igual em todos os perfis (`haiku: low`, `sonnet: medium`, `opus: high`, `nemotron: low`). Assim o esforço acompanha o modelo que está de fato rodando: um card do Backend escalado para o Opus roda em `high`, e o Opus como fallback do nível 2 também.
- **Fallback:** `fallback_providers` do perfil. O Hermes troca sozinho quando o modelo padrão falha ou não responde; o bot registra o motivo nos metadados do card.
- **Escalar um card:** `hermes kanban --board default set-model <id> <modelo do novo nível> --provider anthropic` (`claude-sonnet-5-5` ou `claude-opus-5-5`). Vale só para aquele card.
- **Caso travado:** o Kanban não guarda esforço por card. A tentativa com `max` é uma execução direta, feita pelo Orquestrador: `hermes -p lampiao-<bot> --reasoning max -m claude-opus-5-5 --provider anthropic -z "<o card>"`, dentro da worktree do card.

### Regras

- Comece pelo nível mais baixo que resolve. Suba só quando a tarefa se mostrar mais difícil ou a revisão reprovar.
- **Segurança e dados de produção nunca rodam abaixo do nível 3.** No Lampião, produção é `/opt/lampiao`, `/srv/lampiao`, units `lampiao-*`, Caddy e o índice em uso.
- Toda entrega que muda código, script, configuração ou regra passa pelo Revisor; toda entrega visual, também pelo Auditor Visual. Texto comum de documentação não passa (regra completa em `bots/comum.md`).
- Mudanças destrutivas ou irreversíveis, sudo e instalações esperam o seu ok (card bloqueado com `APROVAÇÃO:`).
- Cada bot registra modelo, nível, esforço, motivo e fallback nos metadados ao concluir.

## Os bots

| Bot | Perfil | Nível | Referência | Função |
|---|---|---|---|---|
| [Orquestrador](../bots/orquestrador.md) | `lampiao-orquestrador` | 2 · Sonnet | ponytail | classifica, distribui, escala e consolida |
| [Arquiteto](../bots/arquiteto.md) | `lampiao-arquiteto` | 3 · Opus | ponytail | estrutura, módulos e contratos |
| [Dev Backend](../bots/backend.md) | `lampiao-backend` | 2 · Sonnet, sobe para Opus | ponytail | lógica, APIs, integrações, dados |
| [Dev Frontend](../bots/frontend.md) | `lampiao-frontend` | 2 · Sonnet | ponytail + taste-skill | telas, componentes, estado |
| [QA / Testes](../bots/qa.md) | `lampiao-qa` | 2 · Sonnet | ponytail | testes e falhas com passos de reprodução |
| [Revisor de Código](../bots/revisor.md) | `lampiao-revisor` | 3 · Opus | ponytail | revisa toda entrega técnica |
| [Segurança](../bots/seguranca.md) | `lampiao-seguranca` | 3 · Opus | ponytail | segredos, validação, permissões, portas |
| [Manutenção](../bots/manutencao.md) | `lampiao-manutencao` | 2 · Sonnet; refatoração grande no Opus | ponytail | código morto, duplicação, dependências |
| [Debug](../bots/debug.md) | `lampiao-debug` | 3 · Opus | ponytail | causa raiz a partir de erros e logs |
| [DevOps](../bots/devops.md) | `lampiao-devops` | 2 · Sonnet; **3 em produção** | ponytail | systemd, Caddy, scripts, CI |
| [Documentação](../bots/docs.md) | `lampiao-docs` | 1 · Haiku | ponytail | README, changelog, docs técnicas |
| [Triagem / Monitor](../bots/triagem.md) | `lampiao-triagem` | 1 · Haiku | ponytail | lê logs e alertas, classifica, aciona |
| [Designer UI/UX](../bots/designer.md) | `lampiao-designer` | 3 · Opus | taste-skill + marca | layout, fluxo, hierarquia |
| [Auditor Visual](../bots/auditor-visual.md) | `lampiao-auditor-visual` | 2 · Sonnet | taste-skill + marca | consistência, contraste, WCAG AA |

## Como acionar

**Pelo Orquestrador (o normal).** Ele classifica, cria os cards e o gateway do Hermes dispara cada bot na hora:

```fish
hermes -p lampiao-orquestrador -z "O botão Parar do chat às vezes não para a resposta."
```

**Um bot direto**, para uma pergunta ou tarefa avulsa:

```fish
cd /mnt/dados/Bunker; hermes -p lampiao-seguranca -z "Audite as permissões de /srv/lampiao/conhecimento."
```

**Um card na mão**, para um bot específico:

```fish
hermes kanban --board default create "Lampião · Revisar a branch bots" --assignee lampiao-revisor --tenant lampiao --workspace worktree:/mnt/dados/Bunker --body "Revisar o diff de main..bots."
```

**Acompanhar:**

```fish
hermes kanban --board default list --tenant lampiao
hermes kanban --board default show <id>
hermes kanban --board default runs <id>
```

Card bloqueado com `APROVAÇÃO:` espera você: leia o motivo e use `hermes kanban --board default unblock <id>` para aprovar, ou comente e deixe bloqueado. `ESCALAR:` é com o Orquestrador. `DIAGNÓSTICO:` é o fim da linha de um caso travado e volta para você.

Cards sem assignee (as etapas do RAG, por exemplo) não disparam bot nenhum: ficam com a conversa do Hermes.

## Como o Orquestrador escolhe o nível

1. **Toca segurança ou produção?** (credencial, permissão, porta, validação de entrada; `/opt`, `/srv`, systemd, Caddy, índice em uso) → nível 3, sempre.
2. **É decisão?** (estrutura, contrato entre serviços, fluxo de tela, refatoração de mais de um módulo, bug sem causa aparente) → nível 3.
3. **É implementação ou correção com escopo claro**, em um módulo, com critério de pronto verificável → nível 2.
4. **É texto, resumo, formato, classificação ou checagem** sem decisão → nível 1.
5. Na dúvida entre dois níveis, começa pelo mais baixo e deixa o bot pedir `ESCALAR:`.

O bot vem da função; o nível vem destas regras. Quando o nível do card é maior que o do perfil, o Orquestrador cria o card já com `--model <modelo do nível> --provider anthropic`.

## Instalar e atualizar os perfis

```fish
bash /mnt/dados/Bunker/bots/instalar.sh
```

Sem sudo e idempotente. Cria os perfis que faltam (clonando o perfil `default`, sem canais de mensagem) e reaplica em todos: modelo, esforço, fallback, subagentes no mesmo modelo do bot (o `default` manda os subagentes para o Nemotron), a lista de comandos liberados sem aprovação (sem "reiniciar serviço"), o Opus como juiz de comandos perigosos (o `default` usa o Nemotron) e o `SOUL.md` (`comum.md` + `<bot>.md`). O nível de cada bot é lido da linha `- **Nível:**` do seu `.md`. Para um só: `bash bots/instalar.sh revisor`.

Depois que a mudança em `bots/*.md` for revisada e aprovada, rode de novo. Os bots não rodam o instalador sozinhos (pedem `APROVAÇÃO:`).

As chaves (`.env`) são copiadas do `default` só na criação. Trocou a chave da Nvidia ou de outro serviço no `default`? Copie para os perfis (`hermes -p lampiao-<bot> setup`) ou apague e recrie o perfil.

## Teste do roteamento (06/11/2026)

**Classificação pelo Orquestrador** (`lampiao-orquestrador`, simulação sem criar nada, 18 s):

| Pedido | Bot | Nível | Modelo | Esforço | Regra | Revisão |
|---|---|---|---|---|---|---|
| Corrigir erros de digitação no README | `lampiao-docs` | 1 | `claude-haiku-5-5` | low | passo 4: texto sem decisão | nenhuma (texto comum de doc) |
| "Fontes (4)" citando [5] em `ampliar()` | `lampiao-backend` | 2 | `claude-sonnet-5-5` | medium | passo 3: bug localizado em um módulo | `lampiao-revisor` |
| Trocar o índice de livros em produção | `lampiao-devops` + `lampiao-seguranca` | 3 | `claude-opus-5-5` | high | passo 1: produção é nível 3 | `lampiao-revisor`; card nasce com `APROVAÇÃO:` |

O Orquestrador informou que rodava em `claude-sonnet-5-5`, sem fallback.

**Execução real pelo Kanban** (nível 1): card `t_bd3563ec` com assignee `lampiao-docs`, disparado pelo gateway, concluído em 29 s, sem editar arquivos. Metadados gravados no run:

```json
{"bot": "lampiao-docs", "modelo": "claude-haiku-5-5", "nivel": 1, "esforco": "low",
 "motivo": "resumo de documento curto, sem alteração de arquivo", "fallback": null, "escalado_de": null}
```

Não testado ainda: um fallback de verdade (precisa de um modelo fora do ar) e o caso travado com `max`.
