# Bunker

![Lampião](marca/lampiao/png/lampiao-horizontal-cor.png)

Documentação do **Lampião**, um sistema local de informação, comunicação e serviços para quando a internet cair. Ele roda num PC com CachyOS e é acessado pela rede da casa. Depois de montado, não depende de nenhum acesso externo.

O ponto de partida é o [Project N.O.M.A.D.](https://github.com/Crosstalk-Solutions/project-nomad): o Lampião aproveita as ideias e a curadoria dele, mas instala os mesmos programas direto no sistema, sem Docker, e troca o conteúdo americano por fontes brasileiras sempre que possível.

## Documentos

| Documento | Conteúdo |
|---|---|
| [docs/arquitetura.md](docs/arquitetura.md) | Arquitetura nativa: serviços, systemd, Caddy, painel, Hermes, RAG, Umbrel e decisões em aberto |
| [docs/decisoes.md](docs/decisoes.md) | Decisões de projeto tomadas até agora |
| [docs/bots.md](docs/bots.md) | Time de bots do Hermes: funções, roteamento por complexidade e como acionar |
| [docs/referencias/](docs/referencias/) | Resumos do ponytail (lógica) e do taste-skill (visual) usados pelos bots |
| [docs/nomad/mapa-do-nomad.md](docs/nomad/mapa-do-nomad.md) | As 27 funções do N.O.M.A.D., o que é código próprio e o que é de terceiros, o equivalente nativo no CachyOS, o papel do Hermes e do Umbrel, e as fontes brasileiras |
| [docs/marca/manual-da-marca.md](docs/marca/manual-da-marca.md) | Manual da marca: voz, logo, cores, tipografia e iconografia |
| [docs/marca/tokens.json](docs/marca/tokens.json) | Tokens de design (cores nos temas claro e escuro, tipos, espaçamentos, raios) |

## Programas e configuração

| Pasta | Conteúdo |
|---|---|
| [sistema/](sistema/) | Caddyfile, unidades systemd, `sysusers.d` e o instalador ([`sistema/instalar.sh`](sistema/instalar.sh)), que leva tudo para a máquina a partir de um commit |
| [painel/](painel/) | Página inicial do Lampião |
| [ferramentas/](ferramentas/) | Base de conhecimento: indexador dos PDFs (`lampiao-indexar`), servidor MCP de busca (`lampiao-mcp`) e teste. Instalação em [docs/arquitetura.md](docs/arquitetura.md#instalar-e-testar-a-base-de-conhecimento) |
| [docs/arquitetura.md#pastas](docs/arquitetura.md#pastas) | Onde cada coisa fica na máquina: tudo em `/mnt/dados/Lampião/` (`dados/`, `admin/` e `apps/` com 5eTools, Mango e Qwen4) |
| [ferramentas/lampiao-mapas](ferramentas/lampiao-mapas) | Baixa a página de mapas e os recortes do Brasil e de São Paulo. Instalação em [docs/arquitetura.md](docs/arquitetura.md#instalar-os-mapas) |

## Arquivos da marca

| Pasta | Conteúdo |
|---|---|
| [marca/lampiao/](marca/lampiao/) | Kit final: SVG, PNG, favicon, ícones de app/PWA, `site.webmanifest` e guia de uso rápido |
| [marca/conceitos/](marca/conceitos/) | As três rodadas de conceitos de logo que levaram ao Lampião |

## Estrutura

```
AGENTS.md      regras do projeto para qualquer agente
bots/          um arquivo por bot, regras comuns e instalar.sh
ferramentas/   indexador, servidor MCP e teste da base de conhecimento
painel/        página inicial
sistema/       Caddyfile, unidades systemd, sysusers.d
docs/
  arquitetura.md
  bots.md
  decisoes.md
  referencias/ resumos do ponytail e do taste-skill
  marca/       manual da marca e tokens
  nomad/       mapeamento do Project N.O.M.A.D.
marca/
  lampiao/     kit do logo (svg/, png/, web/)
  conceitos/   rodadas de exploração
```
