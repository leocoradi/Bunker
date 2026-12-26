# Arquitetura do Lampião

Como o Lampião funciona por dentro: as peças, onde cada uma fica, como conversam e por que foram escolhidas assim. Para instalar e usar, veja o [manual](manual.md). O registro de cada decisão, com data, medições e o que foi tentado antes, está no [histórico](historico.md).

## Visão geral

O Lampião é um conjunto de programas de terceiros instalados direto no Linux, cada um como serviço do systemd, com um único servidor web na frente: o Caddy. Só o Caddy aceita conexões da rede da casa; todos os outros serviços escutam em `127.0.0.1`. O painel é uma página estática servida pelo próprio Caddy.

```mermaid
%%{init: {"theme": "base", "themeVariables": {"primaryColor": "#FBF8F2", "primaryBorderColor": "#1B2230", "primaryTextColor": "#1B2230", "lineColor": "#5B6170", "secondaryColor": "#F4EFE6", "tertiaryColor": "#F4EFE6", "fontFamily": "Inter, system-ui, sans-serif"}}}%%
flowchart LR
  subgraph casa[Rede da casa]
    aparelhos[Celulares e computadores]
  end
  subgraph pc[PC do Lampião]
    caddy[Caddy<br/>HTTPS :443]
    painel[Painel<br/>página estática]
    kiwix[Biblioteca<br/>kiwix-serve]
    mapas[Mapas<br/>PMTiles + MapLibre]
    chat[Perguntar aos livros<br/>lampiao-chat]
    indice[(Índice dos livros<br/>SQLite + sqlite-vec)]
    ia[IA local<br/>llama-server + Qwen4]
    apps[5eTools e Mangá]
    controle[Interruptores<br/>webhook + polkit]
    manut[Manutenção<br/>lampiao-manutencao]
  end
  aparelhos --> caddy
  caddy --> painel & kiwix & mapas & chat & ia & apps
  caddy -- só do próprio PC --> controle & manut
  chat --> indice
  chat --> ia
  manut --> ia
```

Princípios que valem para todas as peças:

1. **Sem internet depois de montado.** Programas, modelos, mapas e livros são baixados antes. Nada no caminho do usuário chama CDN, fonte remota ou telemetria.
2. **Programa pronto antes de código próprio.** Código próprio só onde nenhum programa resolve: o painel, a busca nos livros, o envio de PDF, a manutenção e os scripts de instalação. O código próprio em Python usa só a biblioteca padrão, salvo a base de conhecimento (fastembed, sqlite-vec e ocrmypdf, num venv).
3. **Nativo, sem Docker.** systemd para os serviços, Caddy para a rede, polkit para permissões.
4. **Liga só o que for pedido.** Nada sobe no boot. O ícone liga a base; cada serviço tem um interruptor. Isso economiza energia e libera a placa de vídeo.
5. **Conteúdo separado dos programas,** numa pasta só, para copiar e fazer backup de uma vez.

## Componentes

| Função no painel | Programa | Unidade | Porta interna | Endereço |
|---|---|---|---|---|
| Painel | HTML, CSS e JS próprios ([`painel/`](../painel/)) | servido pelo Caddy | — | `https://lampiao.local/` |
| Biblioteca | `kiwix-serve` (pacote `kiwix-tools`) | [`lampiao-kiwix`](../sistema/systemd/lampiao-kiwix.service) | 8081 | `/biblioteca/` |
| Mapas | Arquivos `.pmtiles` + página MapLibre | servido pelo Caddy | — | `/mapas/` |
| Perguntar aos livros | [`lampiao-chat`](../ferramentas/lampiao-chat) | [`lampiao-chat`](../sistema/systemd/lampiao-chat.service) | 8090 | `/chat/` |
| Adicionar PDF | [`lampiao-envio`](../ferramentas/lampiao-envio) | [`lampiao-envio`](../sistema/systemd/lampiao-envio.service) | 8095 | `/conhecimento/api/`, só do PC |
| Indexação dos livros | [`lampiao-indexar`](../ferramentas/lampiao-indexar) | [`.path`](../sistema/systemd/lampiao-indexar.path), [`.timer`](../sistema/systemd/lampiao-indexar.timer), [`.service`](../sistema/systemd/lampiao-indexar.service) | — | — |
| IA local (Qwen4) | `llama-server` (llama.cpp) com Qwen4-35B-A3B | [`lampiao-qwen4`](../sistema/systemd/lampiao-qwen4.service) | 8094 | `https://qwen4.local/` |
| 5eTools | Build estático, versões 2024 e 2014 | [`lampiao-5etools`](../sistema/systemd/lampiao-5etools.service) (Caddy só de arquivos) | 8091, 8092 | `https://5etools.local/`, `https://5etools-2014.local/` |
| Mangá | Mango | [`lampiao-mango`](../sistema/systemd/lampiao-mango.service) | 8787 | `https://mango.local/` |
| Interruptores | `webhook` (pacote `webhook`) + [regra do polkit](../sistema/polkit/50-lampiao-controle.rules) | [`lampiao-controle`](../sistema/systemd/lampiao-controle.service) | 8093 | `/controle/`, só do PC |
| Manutenção | [`lampiao-manutencao`](../ferramentas/lampiao-manutencao) | [`lampiao-manutencao`](../sistema/systemd/lampiao-manutencao.service) | 8096 | `/manutencao/`, só do PC |
| Nomes na rede | `avahi-publish` | [`lampiao-mdns`](../sistema/systemd/lampiao-mdns.service), [`lampiao-nome@`](../sistema/systemd/lampiao-nome@.service) | — | `lampiao.local` e os nomes dos apps |
| Painel de serviços | Cockpit (opcional) | `cockpit.socket`, [só local](../sistema/systemd/cockpit.socket.d/so-local.conf) | 9090 | `http://127.0.0.1:9090` |

Os serviços próprios rodam como o usuário de sistema `lampiao` (sem senha, sem login, sem pasta pessoal), com sistema de arquivos só leitura e o endurecimento do systemd (`ProtectSystem=strict`, `NoNewPrivileges`, `IPAddressAllow=localhost` onde cabe). As exceções rodam na conta do dono, porque os arquivos são dele: o Mango (biblioteca de mangás) e a IA local (modelo na pasta pessoal, acesso à placa de vídeo).

## Onde fica cada coisa

| Caminho | Conteúdo | Dono |
|---|---|---|
| `/etc/lampiao/lampiao.conf` | Configuração do computador ([modelo](../sistema/lampiao.conf.exemplo)) | root |
| `/etc/lampiao/mapas.conf` | Áreas dos mapas ([modelo](../sistema/mapas.conf.exemplo)), opcional | root |
| `/opt/lampiao/` | Programas próprios (`ferramentas/`), venv da base de conhecimento, documentação para a manutenção, `COMMIT` instalado | root |
| `/etc/systemd/system/lampiao-*`, `/etc/caddy/` | Unidades e Caddyfiles, preenchidos pelo instalador | root |
| `BASE/dados/` = `/srv/lampiao` | Conteúdo que os serviços usam | `lampiao`, grupo com escrita |
| `BASE/apps/` | Programas de terceiros que não vêm de pacote: `qwen4/`, `5etools/`, `mango/` | dono |
| `BASE/admin/` | Versões anteriores guardadas pelo instalador (`antes/`) e scripts de uso único | dono |
| `~/.cache/qwen4/` | Modelo da IA local, de preferência num SSD | dono |
| `/var/lib/caddy/` | Autoridade certificadora da casa | `caddy` |

`BASE` é a pasta escolhida no `lampiao.conf` (padrão `/var/lib/lampiao`; num disco separado, um caminho dentro dele). Dentro de `dados/`:

```
painel/         página inicial, servicos.json, comece/, chat/, mapas/, manutencao/, radio/
biblioteca/     arquivos .zim e biblioteca.xml
mapas/          recortes .pmtiles, areas.json, locais.json, lib/, fontes/, sprites/
conhecimento/
  entrada/      PDFs a indexar (subpasta = tema)
  indice/       livros.sqlite
  modelo/       modelo de busca (EmbeddingGemma)
```

As pastas de `dados/` têm modo `2775` (grupo `lampiao` com escrita e setgid): o dono, que entra no grupo, põe PDFs e mapas sem sudo. As pastas são criadas pelo [`preparar.sh`](../sistema/preparar.sh), não pelo `systemd-tmpfiles`: com um disco de dados montado com `nofail`, o tmpfiles criaria a pasta vazia no disco do sistema quando o disco faltasse. Pelo mesmo motivo, toda unidade que usa `BASE` tem `RequiresMountsFor=BASE` e não sobe sem o disco.

## Configuração por computador

Tudo o que muda de um computador para outro fica em `/etc/lampiao/lampiao.conf`:

| Chave | Uso |
|---|---|
| `DONO` | Conta que usa o PC: entra no grupo `lampiao`, roda o Mango e a IA local, recebe o atalho do ícone |
| `BASE` | Pasta do Lampião |
| `IP` | IP fixo do PC: anúncio mDNS, certificado para quem acessa pelo IP, filtro "só do PC" |
| `REDE` | Faixa da rede da casa: fora dela o Caddy corta a conexão, e o ufw só abre 80 e 443 para ela |

Nos arquivos de [`sistema/`](../sistema/), os valores aparecem como `__DONO__`, `__CASA__` (pasta pessoal do dono, lida do `getent`), `__BASE__`, `__IP__` e `__REDE__`. O instalador lê o arquivo sem executá-lo, valida cada valor (conta existente, caminho absoluto, IPv4, faixa CIDR), preenche os campos ao ler cada arquivo do commit e para se sobrar algum. Variáveis de ambiente do Caddy e `EnvironmentFile=` do systemd foram descartadas porque não alcançam `User=`, `RequiresMountsFor=` nem o `sysusers.d`.

## Instalação

Três camadas, cada uma idempotente:

1. **[`sistema/preparar.sh`](../sistema/preparar.sh)** (sudo, uma vez por computador e depois de atualizações que tragam pacote novo): pacotes do `pacman`, usuário `lampiao`, pastas e o link `/srv/lampiao`, venv da base de conhecimento, o instalador, links em `/usr/local/bin`, Avahi, indexação automática, mDNS fora do `systemd-resolved`, [`offline.sh`](../sistema/offline.sh) e a regra do ufw.
2. **[`sistema/instalar.sh`](../sistema/instalar.sh)** (sudo, a cada atualização): leva os arquivos do repositório para a máquina, todos de um commit só, lidos com `git show` (nunca da pasta de trabalho). Confere tudo antes de trocar o primeiro arquivo (JSON, Python, `bash -n`, `caddy adapt`), troca só o que difere, guarda a versão anterior em `BASE/admin/antes/<data>/`, grava o commit em `/opt/lampiao/COMMIT` e reinicia só o que mudou e já estava ligado. `--conferir` mostra o que mudaria sem mudar nada. A IA não é reiniciada (leva minutos para carregar).
3. **Conteúdo** (conta do dono, sem sudo, com internet): [`lampiao-baixar`](../ferramentas/lampiao-baixar) para biblioteca, pacotes de conteúdo, IA, 5eTools e Mangá; [`lampiao-mapas`](../ferramentas/lampiao-mapas) para os mapas; a primeira rodada de [`lampiao-indexar`](../ferramentas/lampiao-indexar) para o modelo de busca. Cada download tem versão fixa e é conferido por SHA-256 (publicado pelo Kiwix, pelo GitHub, pelo Hugging Face e pelo Mango) ou pelo próprio git. Os pacotes de conteúdo ([`conteudo/`](../conteudo/), instalados em `/opt/lampiao/conteudo`) listam ZIMs pelo nome no Kiwix e PDFs pelo link na origem, com SHA-256 fixo no pacote ou, enquanto não houver, o do primeiro download, guardado em `conhecimento/entrada/.pacotes/SHA256SUMS`; o indexador ignora essa pasta.

## Ligar e desligar

```mermaid
%%{init: {"theme": "base", "themeVariables": {"primaryColor": "#FBF8F2", "primaryBorderColor": "#1B2230", "primaryTextColor": "#1B2230", "lineColor": "#5B6170", "fontFamily": "Inter, system-ui, sans-serif"}}}%%
flowchart TB
  icone[Ícone Lampião] -- start --> base[lampiao-leve.target]
  base --> caddy[Caddy] & nomes[mDNS e nomes] & controle[Interruptores] & envio[Envio de PDF] & manut[Manutenção]
  painel[Interruptor no painel] -- POST /controle/ligar --> controle
  controle -- systemctl start --> servicos[Biblioteca, chat, IA, 5eTools, Mangá]
  desligar[Desligar o Lampião] -- stop --> base
  base -. PartOf .-> servicos
```

- **Base** (`lampiao-leve.target`): Caddy, nomes na rede, interruptores, envio de PDF e manutenção. É o mínimo para o painel abrir, mostrar o estado e controlar o resto. Não usa a placa de vídeo.
- **Ícone** ([`lampiao-abrir`](../ferramentas/lampiao-abrir)): `systemctl start lampiao-leve.target`, espera até 5 s o painel responder e abre `https://lampiao.local/` (Brave em modo app, se houver; senão o navegador padrão).
- **Interruptores:** o painel faz `POST /controle/ligar|desligar?servico=<unidade>`. O Caddy só repassa pedidos do próprio PC (`127.0.0.1`, `::1` e o `IP`) com `Sec-Fetch-Site: same-origin`. O webhook escuta em `127.0.0.1:8093`, onde uma página de outro site chegaria sem passar pelo Caddy, por isso também exige `Sec-Fetch-Site: same-origin` (que nenhum site forja) e roda `systemctl start|stop` só se a unidade estiver na lista, e o polkit libera ao usuário `lampiao` só essas unidades e verbos. Ligar o chat liga junto a IA (`Wants=`).
- **Cartões:** [`servicos.json`](../painel/servicos.json) lista todos os serviços; o campo `requer` de cada um aponta o arquivo ou pasta sem o qual ele não funciona, e o instalador só deixa no painel os cartões cujo `requer` existe na máquina. A página [`comece/`](../painel/comece/) leva por assunto de crise (água, saúde, mapa e outros) à pergunta pronta no chat, à busca na biblioteca e aos locais do mapa, e esconde o caminho de serviço não instalado.
- **Estado:** cada cartão consulta um endereço próprio (`/chat/api/vivo`, `/estado/qwen4` e outros). Sem resposta, o painel pergunta ao systemd (`/controle/estado`): `activating` ou `active` mostra "Ligando" até responder; depois de 10 minutos, "Ligado, sem resposta".
- **Desligar tudo:** botão no painel ou no menu do ícone. Para a IA, o Caddy e por último o alvo, uma unidade por chamada (o polkit do systemd recente nega um `systemctl` com várias unidades). Todos os serviços têm `PartOf=lampiao-leve.target` e param junto. Como o webhook e o Caddy param no meio do pedido, o painel confere por até 10 s se o Lampião parou antes de dizer que falhou.
- **Sem senha no PC:** a regra do polkit também libera ligar a base e desligar tudo a quem está na sessão ativa do PC e é do grupo `wheel`.

## Rede e segurança

- **HTTPS na rede local** com `tls internal`: o Caddy mantém uma autoridade certificadora própria em `/var/lib/caddy`, e o certificado raiz é instalado uma vez em cada aparelho. É necessário porque a instalação do painel como app, o GPS da página de mapas e apps futuros (gerenciador de senhas, rádio pelo navegador) só funcionam em contexto seguro. A porta 80 só redireciona e entrega o certificado raiz em `/lampiao-ca.crt`. `skip_install_trust`: o Caddy não mexe nos certificados do sistema.
- **Só a rede da casa:** o snippet `so_lan` corta conexões de fora de `REDE`; o ufw abre 80 e 443 só para ela. Serviços internos escutam em `127.0.0.1`.
- **Só do próprio PC:** interruptores, envio de PDF e manutenção, pelo IP de origem e pelo cabeçalho `Sec-Fetch-Site`, que barra outra página que tente postar. Os serviços em Python (chat, envio e manutenção) também recusam pedido cujo `Host` não seja `lampiao.local` ou um IP: um site cujo nome passe a apontar para `127.0.0.1` (DNS rebinding) manda o próprio nome.
- **Cabeçalhos:** `X-Content-Type-Options`, `Referrer-Policy` e, no painel, uma `Content-Security-Policy` que só aceita arquivos da própria origem. O painel sai com `Cache-Control: no-cache`.
- **Serviço desligado:** 502, 503 e 504 de erro do proxy viram a página [`desligado.html`](../painel/desligado.html), com o caminho de volta ao painel, mantendo o código.
- **Nomes:** `lampiao.local` e os nomes dos apps são publicados por mDNS (`avahi-publish --address` com o `IP`), sem mudar o nome do PC. O `systemd-resolved` fica com `MulticastDNS=no` para não disputar a porta 5353 com o Avahi.
- **Sem rede nenhuma:** o [`offline.sh`](../sistema/offline.sh) põe os nomes em `/etc/hosts` (`127.0.0.1`) e move `files` para antes do mDNS no `nsswitch.conf`. Assim o próprio PC abre o Lampião com roteador e cabo desligados. `offline.sh desfazer` tira só o que ele pôs.
- **Custos aceitos:** quem copiar a chave em `/var/lib/caddy` consegue se passar por qualquer site para os aparelhos da casa; alguns apps Android ignoram autoridades instaladas pelo usuário; o roteador não sabe do IP fixo e pode entregá-lo a outro aparelho se ele estiver dentro da faixa do DHCP.

## Base de conhecimento

Os PDFs que não estão em ZIM (manuais, cartilhas, livros técnicos, documentos da casa) entram numa base própria, sem serviço: um arquivo SQLite.

| Peça | Escolha |
|---|---|
| Modelo de busca | `google/embeddinggemma-300m` (768 dimensões), com fastembed/ONNX na CPU. Escolhido num teste de 60 perguntas: 48 acertos, contra 44 do `e5-large` e 34 do MiniLM multilíngue |
| Índice | `conhecimento/indice/livros.sqlite`, vetores numa coluna comum, distância de cosseno do sqlite-vec |
| Trechos | Até 500 caracteres com 100 de sobreposição, cortados em fim de frase, nunca atravessando páginas (a página citada é exata) |
| OCR | PDF com mais da metade das páginas sem texto passa por `ocrmypdf -l por` numa cópia |

**Indexação** ([`lampiao-indexar`](../ferramentas/lampiao-indexar)): percorre `entrada/` (a primeira subpasta vira o tema), pula o que não mudou (tamanho e data, ou SHA-256), trata arquivo movido sem reindexar, tira do índice o que foi apagado, e grava cada livro numa transação. Roda quando um arquivo chega em `entrada/` (`.path`), a cada 15 minutos para as subpastas (`.timer`) ou à mão. O banco guarda o nome do modelo: abrir com outro modelo dá erro em vez de misturar vetores.

**Perguntar aos livros** ([`lampiao-chat`](../ferramentas/lampiao-chat)): busca os 5 trechos mais próximos (a pergunta anterior entra com peso 0,6 no vetor, para "e quanto tempo leva?" achar o assunto), junta cada trecho aos vizinhos da mesma página, numera os blocos e manda à IA local com temperatura 0,2 e regras de citação: usar só os trechos, citar `[n]` onde está a informação, nunca inventar números, doses ou tempos, e dizer quando os livros não trazem a resposta. A resposta chega em streaming (JSON por linha). O histórico fica só na memória da página. Sem a IA, responde que ela está desligada em vez de cair.

**Adicionar PDF** ([`lampiao-envio`](../ferramentas/lampiao-envio)): grava em `entrada/.enviando/` (invisível ao indexador), confere que o conteúdo começa com `%PDF-`, e só então põe o arquivo em `entrada/` com o nome saneado, sem sobrescrever. Limites: 500 MB, 1 GB livre no disco, 60 s sem dados derruba o envio.

**Backup** ([`lampiao-backup`](../ferramentas/lampiao-backup)): copia `BASE`, `/etc/lampiao` e, com sudo, `/var/lib/caddy` para uma pasta em outro disco. Incremental por tamanho e data, nunca apaga no destino, copia o índice pela API de backup do SQLite e recusa destino no mesmo disco de `BASE` ou pasta que não existe (disco não montado). A data do último backup completo fica em `dados/.ultimo-backup` e aparece na Manutenção, que avisa depois de 30 dias.

**Código comum:** chat, envio e manutenção dividem [`servico.py`](../ferramentas/servico.py) (respostas JSON, validação das mensagens, conversa em streaming com a IA), e as páginas do chat e da manutenção dividem [`conversa.js`](../painel/conversa.js). A lista dos interruptores se repete no painel, nos ganchos, no polkit, no ícone e na manutenção; o teste [`teste_listas.py`](../ferramentas/teste_listas.py) falha se uma cópia divergir.

**Hermes (opcional):** o [`lampiao-mcp`](../ferramentas/lampiao-mcp) expõe a mesma busca como ferramenta MCP (`buscar_conhecimento`) para o [Hermes Agent](https://github.com/NousResearch/hermes-agent), em stdio, só com a biblioteca padrão.

## IA local

`llama-server` do llama.cpp (build oficial com CUDA 12.8, que ainda atende placas Pascal) com o Qwen4-35B-A3B na quantização `UD-IQ3_XXS`: um modelo de mistura de especialistas com 3 bilhões de parâmetros ativos, que cabe numa placa de 6 GB com a maior parte dos pesos na RAM.

- [`qwen4.sh`](../ferramentas/qwen4.sh) monta os parâmetros: parte densa na GPU, especialistas na RAM (`--cpu-moe`) com os mais usados copiados para a VRAM (`--moe-cache-mib`), cache KV em `q8_0`, threads pelo número de núcleos. Antes de abrir a porta, lê o primeiro arquivo do modelo inteiro para o cache de páginas, o que evita milhares de leituras aleatórias durante a geração.
- O modelo fica em `~/.cache/qwen4` (de preferência num SSD: a tabela de n-gramas é lida em posições aleatórias e, num HD, a geração cai para menos da metade); `BASE/apps/qwen4/models/` tem links para lá.
- A unidade define `CTX=65536` (o mínimo do Hermes) e `CACHE=512` MiB de especialistas na VRAM. Em outra placa, ajuste os dois.
- Sem a build CUDA e com a Vulkan baixada, o `qwen4.sh` usa a Vulkan (AMD, Intel), mais lenta na leitura do prompt.
- Na máquina de referência (GTX 1060 6 GB, Ryzen 5 5600, 32 GB): cerca de 17 tokens/s de geração e 185 de leitura; resposta do chat dos livros em cerca de 90 s; de 40 s a 7 min para carregar, conforme o disco.
- `StartLimitBurst=3` em 30 min: com a placa ocupada (um jogo aberto), desiste em vez de tentar para sempre.

## Mapas

Recortes da build mundial do [Protomaps](https://protomaps.com/) feitos com `pmtiles extract`, servidos como arquivos pelo Caddy (que aceita Range: o navegador lê só os pedaços da tela).

- As áreas vêm de `/etc/lampiao/mapas.conf`: `recorte|arquivo|nome|oeste,sul,leste,norte|zoom` e `locais|oeste,sul,leste,norte`. Sem o arquivo, só o Brasil até o zoom 10.
- Página [`painel/mapas/`](../painel/mapas/): MapLibre GL e o estilo do Protomaps com nomes em português, tema claro ou escuro, fontes e ícones servidos localmente, seletor de área, escala métrica, "minha localização" (GPS do aparelho) e impressão sempre no tema claro, com a lista dos locais da área visível.
- Locais úteis: farmácias, hospitais e lojas de material de construção do OpenStreetMap (API Overpass), convertidos por [`lampiao-locais.py`](../ferramentas/lampiao-locais.py) em `locais.json` e desenhados como camada própria, com lista alfabética e filtro por tipo.
- O [`lampiao-mapas`](../ferramentas/lampiao-mapas) baixa com versões fixas e hash conferido (programa `pmtiles`, pacotes npm, `basemaps-assets` num commit fixo). Recortes e locais são gravados como `.parcial`, verificados e só então trocam o arquivo em uso. `areas.json` lista só os recortes que existem.
- Atribuição "© OpenStreetMap, Protomaps" no mapa, exigida pela licença ODbL.

## Manutenção

[`lampiao-manutencao`](../ferramentas/lampiao-manutencao), parte da base, para abrir justamente quando o resto caiu. Página em `/manutencao/`, só no PC.

- **Diagnóstico, só leitura:** disco de dados montado, espaço livre, memória, estado de cada serviço, se o serviço ligado responde, reinícios, as últimas linhas de erro de cada serviço com problema, o índice dos livros e o commit instalado.
- **Pergunta à IA:** a documentação do repositório (`README.md` e `docs/*.md`, copiados pelo instalador para `/opt/lampiao/docs/`) é dividida por títulos e vetorizada com o mesmo modelo da base de conhecimento. A IA recebe o diagnóstico e os trechos mais próximos.
- **Ações:** a IA não executa nada. Pode sugerir ligar, desligar ou reiniciar um serviço da lista dos interruptores, e a página mostra cada sugestão como botão com confirmação, pelo mesmo `/controle/`. O resto aparece como comando para o dono rodar.

## Apps com nome próprio

Apps que guardam dados no navegador por origem ou esperam estar na raiz do site ganham um nome `.local` em vez de um caminho: 5eTools 2024 e 2014 (origens separadas, para configurações e homebrew não se misturarem), Mangá e a IA. Cada nome é publicado por uma instância de `lampiao-nome@` e tem um bloco no Caddyfile com `tls internal` e `so_lan`.

- **5eTools:** build estático servido por uma instância própria do Caddy, só de arquivos ([`5etools.Caddyfile`](../sistema/caddy/5etools.Caddyfile)).
- **Mango:** binário nativo na conta do dono, com `MANGO_DATA` e `HOME` em `BASE/apps/mango/data`. Fontes que abrem web view usam `xvfb-run`. O aplicativo de desktop do Mango não deve rodar junto: abriria o mesmo banco.

## App para celular

O app Android ([`android/`](../android/README.md)) é um Lampião independente do PC: o conteúdo fica no celular e tudo funciona sem rede depois dos downloads.

- **Telas**: HTML, CSS e JavaScript em `assets/www`, num WebView. O app responde os pedidos por dentro (`https://app.lampiao/`), sem servidor nem porta aberta; qualquer outro endereço recebe 404. O estilo, os logos e a página de mapas vêm do painel do PC na compilação.
- **Livros**: leitor de ZIM próprio em Kotlin (xz e zstd, esquemas de nomes antigo e novo, índice de títulos), conferido item por item contra a python-libzim. O conteúdo dos livros sai de outra origem (`https://livros.lampiao/`), que não alcança o canal de ações do app.
- **Mapas**: recorte de PMTiles no próprio celular, a partir da build diária do Protomaps, com pedidos de intervalo só dos tiles das áreas escolhidas (país até o zoom 10, região até o 13, cidades até o 15), conferido contra o `pmtiles extract`. Locais pela mesma consulta do PC ao Overpass.
- **Downloads**: serviço em primeiro plano com notificação, retomada de onde parou e SHA-256 (Kiwix e Hugging Face publicam o hash). Se `download.kiwix.org` não responder, os livros vêm do espelho oficial `ftp.fau.de/kiwix/zim`, que não publica o hash: aí vale o MD5 gravado no fim do próprio `.zim`. O tamanho dos mapas é medido antes do download lendo só os diretórios do PMTiles que tocam as áreas. Os arquivos ficam na pasta do app no armazenamento escolhido, sem pedir permissão de arquivos.
- **IA no celular**: llama.cpp (mesma versão do PC) por JNI, com as variantes da CPU carregadas na hora; modelos Qwen3.5 0,8B, 2B ou 4B em Q4_K_M. Antes de responder, a consulta acha na biblioteca os artigos cujo título aparece na pergunta e entrega os trechos ao modelo.
- **Configurações e tema**: tela `config/` com o espaço usado, atalhos para a instalação e a IA, tema e atualizações. O tema claro ou escuro troca o modo noturno só da tela do app (`attachBaseContext`), e as páginas seguem pelo `prefers-color-scheme`.
- **Atualização**: o Actions publica, na `main` e com a chave do projeto, o APK como lançamento `app-v<número da execução>` (o mesmo número vira o `versionCode`). O app lê `releases/latest` da API do GitHub, aceita só o arquivo `lampiao.apk` com `digest` SHA-256 e endereço de download do próprio repositório, baixa conferindo o hash e instala pelo `PackageInstaller` (com `USER_ACTION_NOT_REQUIRED` no Android 12 ou mais novo). O Android recusa APK com outra assinatura. Com o repositório privado, a API responde 404 e o app diz que está em dia.
- **IA de fora**: servidor MCP só de leitura na porta 8765 da rede Wi-Fi (`POST /mcp`, JSON-RPC como o `lampiao-mcp` do PC), com código de acesso de 24 caracteres comparado em tempo constante, no máximo 4 conexões, 64 KB por pedido e 15 s de espera. Ferramentas: `buscar_na_biblioteca`, `ler_artigo` e `locais_do_mapa`. Sem TLS: o código e as respostas passam em texto claro na rede local.

## Verificação automática

Todo PR passa pela [verificação](../.github/workflows/verificar.yml): `bash -n` e `shellcheck` nos scripts, `pyflakes`, sintaxe do JavaScript, os JSON, o instalador numa raiz de teste com a configuração de exemplo (nenhum campo pode sobrar), `caddy adapt` nos Caddyfiles preenchidos, se toda imagem, estilo e script que as páginas do painel pedem foi instalado, a mesma lista de interruptores em todo lugar e os testes do chat, do backup, do envio de PDF, dos locais do mapa e da manutenção. O [workflow do app](../.github/workflows/android.yml) testa o núcleo do app Android e compila o APK. O teste da base de conhecimento ([`teste_conhecimento.py`](../ferramentas/teste_conhecimento.py)) fica fora porque baixa o modelo; rode à mão depois de mexer no indexador.

## Próximos passos

Planejados, ainda não começados:

1. Calibre (livros), ferramentas estáticas (CyberChef, IT Tools, Excalidraw) e rádio (Meshtastic Web em `/radio/app/`, região `ANZ`). Proposta em [radio.md](radio.md#proposta-de-integração-ao-painel); o guia de comunicação já está em `/radio/`.
2. Jellyfin (vídeos e músicas), Vaultwarden (senhas), Homebox (inventário), Grocy (estoque de comida com validade) e backup automático (o `lampiao-backup` já existe; falta o timer com um disco sempre ligado).
3. Tabela de medicamentos da Anvisa e RENAME em SQLite com busca de texto.
4. Teste de aceite completo: desligar a internet, manter a rede local e usar cada função.

O mapeamento das 27 funções do Project N.O.M.A.D. para equivalentes nativos e fontes brasileiras está em [nomad/mapa-do-nomad.md](nomad/mapa-do-nomad.md).
