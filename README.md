<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/imagens/capa-escuro.png">
  <img alt="Lampião: a luz que continua acesa quando a rede apaga." src="docs/imagens/capa-claro.png">
</picture>

**[Manual](docs/manual.md)** · **[Arquitetura](docs/arquitetura.md)** · **[Decisões](docs/decisoes.md)** · **[Histórico](docs/historico.md)**

O **Lampião** transforma um PC com Linux num servidor de informação para a casa, feito para quando a internet cair. Ele guarda a Wikipedia, mapas com ruas e locais úteis, os seus livros em PDF e uma IA local, e entrega tudo aos celulares e computadores pela rede da casa. Depois de montado, nada dele depende de acesso externo.

É para quem quer manter em casa, fora da nuvem, o que mais faz falta num apagão da internet: informação confiável em português e um jeito rápido de achá-la.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/imagens/painel-escuro.png">
  <img alt="Painel do Lampião: cartões de Biblioteca, Mapas, Perguntar aos livros, IA local, 5eTools e Mangá, cada um com estado e interruptor." src="docs/imagens/painel-claro.png">
</picture>

## O que ele faz

| | |
|---|---|
| **Biblioteca** | Wikipedia e outros livros de consulta do [Kiwix](https://kiwix.org/), com busca, sem internet. |
| **Mapas** | Ruas e estradas das áreas que você escolher, com farmácias, hospitais e lojas de material de construção, "minha localização" pelo GPS do celular e impressão. |
| **Perguntar aos livros** | Pergunte em português e receba a resposta com trechos dos seus PDFs, citando livro e página. PDFs escaneados passam por OCR. |
| **IA local** | Um modelo de linguagem rodando na placa de vídeo do PC, para conversar sem internet. |
| **Manutenção** | Diagnóstico do servidor numa página, com a IA explicando o que está errado a partir desta documentação. |
| **Lazer** | 5eTools (D&D 5e) e Mango (mangás), opcionais. |

Cada serviço liga e desliga pelo painel. Nada sobe sozinho com o PC: o ícone liga a base, e a placa de vídeo fica livre até você ligar a IA.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/imagens/chat-escuro.png">
  <img alt="Página Perguntar aos livros: a pergunta, a resposta com citações numeradas e a lista de fontes com livro e página." src="docs/imagens/chat-claro.png">
</picture>

## Como funciona

Programas consagrados, instalados direto no sistema e amarrados pelo systemd, com o Caddy como única porta de entrada. Sem Docker e sem nuvem.

```mermaid
%%{init: {"theme": "base", "themeVariables": {"primaryColor": "#FBF8F2", "primaryBorderColor": "#1B2230", "primaryTextColor": "#1B2230", "lineColor": "#5B6170", "secondaryColor": "#F4EFE6", "tertiaryColor": "#F4EFE6", "fontFamily": "Inter, system-ui, sans-serif"}}}%%
flowchart LR
  aparelhos[Celulares e computadores da casa] -- HTTPS --> caddy[Caddy]
  caddy --> painel[Painel] & kiwix[Biblioteca] & mapas[Mapas] & chat[Perguntar aos livros]
  chat --> indice[(Índice dos PDFs)]
  chat --> ia[IA local]
```

- HTTPS na rede local com certificado próprio da casa, instalado uma vez em cada aparelho.
- Só a rede da casa entra. Ligar, desligar e mexer no servidor, só no próprio PC.
- Funciona com o roteador desligado no próprio PC, e com o roteador ligado e sem internet para o resto da casa.

Detalhes na [arquitetura](docs/arquitetura.md).

## Instalar

Num PC com [CachyOS](https://cachyos.org/) ou outro Linux baseado no Arch, com internet durante a montagem:

```fish
git clone https://github.com/leocoradi/Bunker ~/lampiao
sudo install -Dm644 ~/lampiao/sistema/lampiao.conf.exemplo /etc/lampiao/lampiao.conf
sudo nano /etc/lampiao/lampiao.conf         # sua conta, a pasta dos dados, o IP fixo e a rede da casa
sudo bash ~/lampiao/sistema/preparar.sh     # pacotes, usuário, pastas, serviços e firewall
```

Saia e entre de novo na sua conta, clique em **Lampião** no menu e baixe o conteúdo:

```fish
lampiao-baixar biblioteca    # Wikipedia em português
lampiao-mapas                # mapas (áreas em /etc/lampiao/mapas.conf)
lampiao-baixar ia            # IA local, com placa NVIDIA (--vulkan para AMD ou Intel)
```

O passo a passo completo, com o IP fixo, o certificado nos celulares, os livros, o uso diário, a manutenção e a solução de problemas, está no **[Manual do Lampião](docs/manual.md)**.

### Requisitos

| | O que precisa | Na instalação de referência |
|---|---|---|
| Sistema | Linux com `pacman` e `systemd` (CachyOS, Arch, EndeavourOS) | CachyOS |
| Disco | Espaço para o conteúdo escolhido: os mapas do Brasil com um estado e duas cidades ocupam cerca de 0,5 GB; a Wikipedia, de alguns a dezenas de GB conforme a versão (o `lampiao-baixar` mostra o tamanho antes) | HD separado para os dados |
| IA local (opcional) | Placa de vídeo com 6 GB ou mais e cerca de 29 GB para o modelo, de preferência num SSD | GTX 1060 6 GB, Ryzen 5 5600, 32 GB de RAM |
| Rede | Roteador da casa e um IP fixo para o PC | |

## Documentação

| Documento | Para quê |
|---|---|
| [Manual](docs/manual.md) | Instalar, pôr conteúdo, usar, manter e resolver problemas |
| [Arquitetura](docs/arquitetura.md) | Como cada peça funciona, onde fica e por quê |
| [Decisões](docs/decisoes.md) | As escolhas de projeto, em uma tabela |
| [Histórico](docs/historico.md) | O caminho até cada decisão, com datas e medições |
| [Manual da marca](docs/marca/manual-da-marca.md) | Voz, logo, cores, tipografia e iconografia |
| [Mapa do N.O.M.A.D.](docs/nomad/mapa-do-nomad.md) | As funções do Project N.O.M.A.D. e o equivalente nativo de cada uma |
| [Time de bots](docs/bots.md) | Agentes que ajudam a desenvolver o projeto (opcional) |

## Estrutura

```
sistema/        configuração de exemplo, preparo do computador, instalador,
                unidades do systemd, Caddyfiles, polkit, modo sem rede
ferramentas/    código próprio: chat dos livros, indexador, envio de PDF,
                manutenção, mapas, downloads e testes
painel/         página inicial, chat, mapas e manutenção (HTML, CSS e JS sem dependências)
docs/           manual, arquitetura, decisões, histórico, marca
marca/          logo em SVG e PNG, favicons e ícones de app
bots/           perfis dos agentes de desenvolvimento
AGENTS.md       regras para quem contribui, gente ou agente
```

## Estado do projeto

Em uso diário numa casa desde dezembro de 2026: painel, biblioteca, mapas, busca nos livros, IA local, manutenção, 5eTools e Mangá. Planejados e ainda não começados: livros (Calibre), ferramentas offline, rádio (Meshtastic), vídeos, senhas, inventário, estoque de comida e backup automático ([próximos passos](docs/arquitetura.md#próximos-passos)).

O Lampião parte das ideias e da curadoria do [Project N.O.M.A.D.](https://github.com/Crosstalk-Solutions/project-nomad), com os programas instalados direto no sistema e fontes brasileiras no lugar das americanas sempre que possível.

## Contribuir

Relatos de instalação em outro computador são o que mais ajuda: abra uma issue com o sistema, o comando e a mensagem de erro. Para mudar o código, leia o [`AGENTS.md`](AGENTS.md): português do Brasil, nada de Docker, tudo funciona sem internet, e todo arquivo que vai para a máquina passa pelo [instalador](sistema/instalar.sh). Todo PR passa pela [verificação automática](.github/workflows/verificar.yml).

## Licença

O repositório ainda não tem licença: o código está aberto para leitura, e todos os direitos ficam com o autor. Para reutilizar ou distribuir, abra uma issue. O nome e o logo do Lampião (`marca/`) são do autor. Os programas que o Lampião instala (Caddy, Kiwix, llama.cpp, Mango, 5eTools, MapLibre, Protomaps e outros) e os dados do OpenStreetMap seguem as próprias licenças.
