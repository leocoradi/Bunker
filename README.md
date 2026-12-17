# Lampião

![Lampião](marca/lampiao/png/lampiao-horizontal-cor.png)

*A luz que continua acesa quando a rede apaga.*

O **Lampião** é um sistema local de informação e serviços para quando a internet cair. Roda num PC com Linux (CachyOS) e atende os celulares e computadores da casa pela rede local: Wikipedia e outros livros de consulta, mapas com ruas e locais úteis, perguntas respondidas com trechos dos seus próprios PDFs, IA local e alguns apps de lazer. Depois de montado, nada dele depende de acesso externo.

É para quem quer manter em casa, longe da nuvem, o que mais faz falta num apagão da internet: informação confiável em português e um jeito de achá-la.

O ponto de partida é o [Project N.O.M.A.D.](https://github.com/Crosstalk-Solutions/project-nomad): o Lampião aproveita as ideias e a curadoria dele, mas instala os programas direto no sistema, com systemd e Caddy, sem Docker, e troca o conteúdo americano por fontes brasileiras sempre que possível.

## Começar

O passo a passo completo, do computador vazio ao uso diário e à manutenção, está no **[Manual do Lampião](docs/manual.md)**. Em resumo, num CachyOS com o HD montado em `/mnt/dados`:

```fish
git clone https://github.com/leocoradi/Bunker /mnt/dados/Bunker
sudo install -Dm644 /mnt/dados/Bunker/sistema/lampiao.conf.exemplo /etc/lampiao/lampiao.conf
sudo nano /etc/lampiao/lampiao.conf      # sua conta, pasta, IP e rede
sudo bash /mnt/dados/Bunker/sistema/preparar.sh origin/main
```

Depois, clique no ícone **Lampião** no menu e siga o manual para pôr conteúdo (livros, mapas, biblioteca) e instalar o certificado nos aparelhos da casa.

| Requisito | |
|---|---|
| Sistema | CachyOS ou outro Linux baseado no Arch (`pacman`, `systemd`) |
| Disco | HD ou partição com sistema de arquivos do Linux para os dados; o tamanho depende do conteúdo escolhido |
| IA local (opcional) | Placa NVIDIA; a de referência é uma GTX 1060 de 6 GB, com 32 GB de RAM |
| Rede | Roteador da casa e IP fixo para o PC |

## Estado

Em uso diário numa casa desde dezembro de 2026: painel, biblioteca, mapas, busca nos livros, IA local, 5eTools e Mangá. Kolibri, Calibre, ferramentas estáticas, rádio, Jellyfin, Vaultwarden e backup automático estão planejados e ainda não começaram ([ordem de montagem](docs/arquitetura.md#ordem-de-montagem-sugerida)). Os textos, as regiões dos mapas e os ajustes da IA vêm da casa de referência (interior de São Paulo, GTX 1060); o manual diz como trocar cada um.

## Licença e uso

O repositório ainda não tem licença: o código está aberto para leitura, mas todos os direitos ficam com o autor. Para reutilizar ou distribuir, fale com ele por uma issue. O nome e o logo do Lampião (`marca/`) são do autor. Os programas de terceiros que o Lampião instala (Caddy, Kiwix, llama.cpp, Mango, 5eTools e outros) seguem as licenças deles.

## Contribuir

Issues com problemas de instalação em outro computador são bem-vindas: diga o sistema, o comando e a mensagem de erro. Mudanças seguem as regras de [`AGENTS.md`](AGENTS.md): português do Brasil, nada de Docker, tudo funciona sem internet, e todo arquivo que vai para a máquina passa por [`sistema/instalar.sh`](sistema/instalar.sh). Todo PR passa pela [verificação automática](.github/workflows/verificar.yml).

## Documentos

| Documento | Conteúdo |
|---|---|
| [docs/manual.md](docs/manual.md) | Manual de instalação, uso e manutenção |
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
| [sistema/](sistema/) | Caddyfile, unidades systemd, `sysusers.d`, a configuração de exemplo ([`lampiao.conf.exemplo`](sistema/lampiao.conf.exemplo)), o preparo de um computador novo ([`preparar.sh`](sistema/preparar.sh)), o instalador ([`instalar.sh`](sistema/instalar.sh)), que leva tudo para a máquina a partir de um commit, e o modo sem rede ([`offline.sh`](sistema/offline.sh)) |
| [painel/](painel/) | Página inicial do Lampião |
| [ferramentas/](ferramentas/) | Base de conhecimento: indexador dos PDFs (`lampiao-indexar`), servidor MCP de busca (`lampiao-mcp`) e teste. Instalação em [docs/arquitetura.md](docs/arquitetura.md#instalar-e-testar-a-base-de-conhecimento) |
| [docs/arquitetura.md#pastas](docs/arquitetura.md#pastas) | Onde cada coisa fica na máquina: tudo na pasta `BASE` do `lampiao.conf` (padrão `/mnt/dados/Lampião/`: `dados/`, `admin/` e `apps/` com 5eTools, Mango e Qwen4) |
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
sistema/       Caddyfile, unidades systemd, sysusers.d, lampiao.conf.exemplo, preparar.sh, instalar.sh, offline.sh
docs/
  manual.md      instalação, uso e manutenção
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
