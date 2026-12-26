# Histórico de decisões do Lampião

Registro cronológico da montagem da instalação de referência, de 27/10 a 17/12/2026: cada decisão com data, o motivo, as medições e o que foi tentado antes. A descrição de como o sistema funciona hoje está na [arquitetura](arquitetura.md); quando os dois divergirem, vale a arquitetura. Caminhos e endereços da máquina de referência aparecem como `<BASE>`, `<repositório>`, `<dono>`, `<IP>` e `<REDE>`, os valores de `/etc/lampiao/lampiao.conf`.


27/10/2026. Proposta de arquitetura da versão nativa no CachyOS, sem Docker. Parte das [decisões](decisoes.md) e do [mapa do N.O.M.A.D.](nomad/mapa-do-nomad.md); quando este documento e o mapa divergirem, este vale para a montagem.

Estado em 14/12/2026: em uso na máquina o Caddy com HTTPS, o painel com interruptores, o Kiwix, os nomes `.local`, a base de conhecimento com o EmbeddingGemma (o chat recusa índice de outro modelo, e está respondendo), o chat dos livros com o Qwen4 local (`llama-server`, no lugar do Ollama desde 10/12), o 5eTools, o Mango e o modo sem rede. Tudo chega à máquina pelo [instalador](#instalar-e-conferir-14122026), e o commit instalado fica em `/opt/lampiao/COMMIT`. Os mapas (etapa 2) estão baixados desde 14/12/2026 (build 20261214, 494 MB); a cidade da casa, os locais úteis e a impressão vieram depois, no mesmo dia (seção [Mapas](#mapas)). As etapas 5 e 6 não começaram. As seções abaixo guardam o histórico de cada decisão, com data; onde uma seção antiga cita o Ollama, vale a seção [IA local: Qwen4 no lugar do Ollama](#ia-local-qwen4-no-lugar-do-ollama). Nomes de pacote, portas e opções de linha de comando estão marcados como "a conferir" quando dependem de versão ou de teste no CachyOS. As decisões em aberto estão na última seção.

## Visão geral

O Lampião é um conjunto de programas de terceiros instalados direto no CachyOS, cada um como serviço do systemd, com um único servidor web (Caddy) na frente. Só o Caddy aceita conexões da rede da casa; todos os outros serviços escutam em `127.0.0.1`. O painel é uma página estática servida pelo Caddy, sem servidor próprio.

```mermaid
flowchart LR
  subgraph casa[Rede da casa]
    cel[Celulares e notebooks]
    umbrel[Umbrel]
  end
  subgraph pc[PC com CachyOS]
    caddy[Caddy :80/:443]
    painel[Painel estático]
    kiwix[kiwix-serve]
    kolibri[Kolibri]
    mapas[Mapas PMTiles + MapLibre]
    estaticos[CyberChef, IT Tools, Excalidraw, Meshtastic Web]
    calibre[calibre-server]
    outros[Jellyfin, Vaultwarden, Homebox]
    hermes[Hermes Agent, API]
    mcp[Ferramentas MCP do Lampião]
    qwen4[Qwen4: llama-server]
    chat[lampiao-chat]
    vetor[Índice dos livros: sqlite-vec]
  end
  cel --> caddy
  caddy --> painel & kiwix & kolibri & mapas & estaticos & calibre & outros & hermes
  painel -. status por HTTP .-> umbrel
  hermes --> qwen4
  caddy --> chat
  chat --> qwen4
  chat --> vetor
  hermes -. com internet .-> nuvem[API de modelos na nuvem]
  hermes --> mcp
  mcp --> kiwix
  mcp --> vetor
```

Regras que valem para todas as peças:

1. Depois de montado, tudo funciona sem internet. A única peça que usa a internet quando ela existe é o modelo de conversa do Hermes (ver "Modelo de conversa"); sem rede, a IA local é o Qwen4, que também responde o chat dos livros. Modelos, conteúdo, fontes de mapa e pacotes são baixados antes (ver o mapa, seção "Requisito: funcionar sem internet").
2. Cada função usa um programa existente. Código próprio só existe onde nenhum programa resolve: o painel, a ingestão do RAG e as ferramentas MCP.
3. O conteúdo fica em uma pasta só (`/srv/lampiao`), separado dos programas, para copiar e fazer backup de uma vez.

## Serviços nativos

| Função (nome no painel) | Programa | Como roda | Porta interna | Caminho no Caddy |
|---|---|---|---|---|
| Painel | HTML + JS próprios | Arquivos servidos pelo Caddy | — | `/` |
| Biblioteca | `kiwix-serve` (pacote `kiwix-tools`) | Unidade própria, `--urlRootLocation=/biblioteca` | 8081 | `/biblioteca/` |
| Perguntar aos livros | [`lampiao-chat`](../ferramentas/lampiao-chat): RAG nos livros + Qwen4 (llama-server), stdlib | Unidade própria ([`lampiao-chat.service`](../sistema/systemd/lampiao-chat.service)) | 8090 | `/chat/` (página) e `/chat/api/` |
| Assistente | Hermes Agent, servidor de API | Unidade de usuário (`hermes gateway`) | 8642 | `/assistente/api/` |
| Qwen4 (IA local) | `llama-server` (llama.cpp b13146, CUDA 12.8) com Qwen4-35B-A3B UD-IQ3_XXS, programa em `<BASE>/apps/qwen4`, modelo no SSD com cópia no HD ([seção](#ia-local-qwen4-no-lugar-do-ollama)) | Unidade própria ([`lampiao-qwen4.service`](../sistema/systemd/lampiao-qwen4.service)), liga pelo ícone do Lampião | 8094 | `https://qwen4.local/` |
| Modelos de IA (antigo) | Ollama em `~/.local/bin`, unidade de usuário `ollama.service`, **desligado e fora do boot desde 10/12/2026** (modelos ainda no disco) | — | 11434 | não exposto |
| Base de conhecimento | Componente próprio: embeddings EmbeddingGemma com fastembed/ONNX na CPU, índice em sqlite-vec | Sem serviço: arquivo SQLite lido pelo servidor MCP | — | não exposto |
| Adicionar PDF (na página "Perguntar aos livros") | [`lampiao-envio`](../ferramentas/lampiao-envio), stdlib | Unidade própria ([`lampiao-envio.service`](../sistema/systemd/lampiao-envio.service)), parte da base (`lampiao-leve.target`) | 8095 | `/conhecimento/api/`, só do próprio PC |
| Mapas | Arquivos `.pmtiles` + página MapLibre ([seção Mapas](#mapas)) | Arquivos servidos pelo Caddy (aceita Range) | — | `/mapas/` (página) e `/mapas/arquivos/` |
| Escola | Kolibri (`pipx install kolibri`) | Unidade própria, prefixo de URL a conferir | 8082 | `/escola/` |
| Livros | `calibre-server` (pacote `calibre`) | Unidade própria, `--url-prefix /livros` | 8083 | `/livros/` |
| Ferramentas | CyberChef, IT Tools, Excalidraw | Builds estáticos | — | `/ferramentas/...` |
| Rádio | Meshtastic Web, MeshCore Web | Builds estáticos | — | `/radio/...` |
| Vídeos e músicas | Jellyfin (`jellyfin-server`) | Unidade do pacote, URL base `/midia` | 8096 | `/midia/` |
| Senhas | Vaultwarden | Unidade do pacote, `DOMAIN` com caminho `/senhas` | 8084 | `/senhas/` |
| Inventário | Homebox | Binário único, unidade própria | 8085 | porta própria se não aceitar prefixo (a conferir) |
| Notas | Pasta de Markdown versionada com git | Sem serviço | — | — |
| 5eTools (RPG) | Build estático do 5eTools, versões 2024 e 2014, em `<BASE>/apps/5etools` | Caddy só de arquivos ([`lampiao-5etools.service`](../sistema/systemd/lampiao-5etools.service), [`5etools.Caddyfile`](../sistema/caddy/5etools.Caddyfile)) | 8091 e 8092 | nomes próprios `5etools.local` e `5etools-2014.local` |
| Mangá | Mango (binário nativo em `<BASE>/apps/mango/app`) | Unidade própria na conta do dono ([`lampiao-mango.service`](../sistema/systemd/lampiao-mango.service)), `MANGO_PROXIED=on` | 8787 | nome próprio `mango.local` |
| Painel de serviços | Cockpit (pacote `cockpit`) | `cockpit.socket` do pacote, só em `127.0.0.1` ([drop-in](../sistema/systemd/cockpit.socket.d/so-local.conf)) | 9090 | não exposto |
| PDF e OCR | `ocrmypdf`, `qpdf`, `pdfarranger`, `tesseract-data-por` | Programas de linha de comando e desktop | — | — |
| Tradução | Tradução offline do Firefox | No navegador de cada aparelho | — | — |

Saem em relação ao N.O.M.A.D.: Docker, MySQL, Redis, Dozzle, Calibre-Web, o proxy de tradução e o instalador de apps personalizados. O papel deles passa para systemd, SQLite, `journalctl`, `calibre-server` e o Firefox.

### Pastas

```
/srv/lampiao/
  painel/          página inicial e servicos.json
  biblioteca/      arquivos .zim
  mapas/           brasil.pmtiles, sp-estado.pmtiles, sp-cidade.pmtiles, areas.json, lib/, fontes/, sprites/
  conhecimento/
    entrada/       PDFs e documentos a indexar
    indice/        livros.sqlite (trechos e vetores, sqlite-vec)
    modelo/        cache do modelo de embedding (fastembed)
  livros/          biblioteca do Calibre
  apps/            builds estáticos (CyberChef, IT Tools, Excalidraw, Meshtastic, MeshCore)
  escola/          dados do Kolibri
  notas/           repositório git de notas
```

Onde fica (decidido em 27/10/2026): os dados ficam no HD, em `<BASE>/dados/` (até 14/12/2026 em `<pasta antiga de dados>/`), e `/srv/lampiao` é um link para lá. Tudo do Lampião no HD fica em `<BASE>/`:

```
<BASE>/
  dados/      dono lampiao: o conteúdo que os serviços usam (= /srv/lampiao)
  admin/      dono o usuário: scripts de sudo fora do repositório, antes/ (versões guardadas pelo instalador), logs e relatórios
  apps/       dono o usuário: programas de terceiros que não vêm de pacote (17/12/2026)
    5etools/  builds estáticos 5etools-src e 5etools-2014-src (antes <pasta antiga do 5eTools>)
    mango/    app/ (binário) e data/ (biblioteca e mango.db) (antes <pasta antiga do Mango>)
    qwen4/    qwen4.sh, bin/ (llama.cpp), models/ (links para o SSD), backup-ssd/ (cópia do modelo) (antes <pasta antiga do Qwen4>)
```

O Kiwix não tem pasta em `apps/`: o programa vem do pacote `kiwix-tools` e os `.zim` ficam em `dados/biblioteca/`. A mudança para `apps/` é feita uma vez pelo `juntar-apps.sh` (em `<BASE>/admin/`, com os serviços desligados e antes do instalador), que também copia o modelo do Qwen4 do SSD para o HD e lista os arquivos de fora do repositório que ainda citam os caminhos antigos. As units usam o caminho real com "ã", que o systemd aceita (testado com `systemd-analyze verify` em 14/12/2026); Caddy e ferramentas usam `/srv/lampiao`, só ASCII. A partição do sistema tem só cerca de 73 GB livres, e o HD cerca de 700 GB (ext4). Dono `lampiao:lampiao`, pastas com modo `2775`. As pastas são criadas uma vez, à mão, e não por `systemd-tmpfiles`: o HD é montado com `nofail`, e se ele faltar no boot o tmpfiles criaria `<pasta antiga de dados>` vazio na partição do sistema. Pelo mesmo motivo, toda unidade do Lampião leva `RequiresMountsFor=<pasta antiga de dados>`, para não subir sem o HD. As outras pastas da árvore acima são criadas na etapa que as usa. Atenção: `install -d` só aplica dono e modo às pastas listadas, não às intermediárias que cria; por isso a raiz e `conhecimento/` aparecem explícitas no comando.

```bash
sudo install -d -o lampiao -g lampiao -m 2775 <BASE>/dados/{,painel,biblioteca,conhecimento,conhecimento/{entrada,indice}}
sudo ln -sfn <BASE>/dados /srv/lampiao
```

No repositório Bunker, os arquivos de configuração ficam em `sistema/` (Caddyfile, unidades systemd e `sysusers.d`), o painel em `painel/` e os scripts da base de conhecimento em `ferramentas/`.

## Organização com systemd

- Serviços que têm unidade no pacote (Jellyfin, Vaultwarden, Caddy) usam a unidade do pacote, com ajustes em arquivos `override.conf` (`systemctl edit`).
- Os demais (Kiwix, Kolibri, `calibre-server`, Homebox) ganham uma unidade própria, rodando como o usuário de sistema `lampiao`, sem acesso à pasta pessoal.
- Usuário `lampiao` (decidido em 27/10/2026): criado por `systemd-sysusers` a partir de [`sistema/sysusers.d/lampiao.conf`](../sistema/sysusers.d/lampiao.conf), sem senha, sem login (`/usr/bin/nologin`) e sem pasta pessoal. É dono de `/srv/lampiao`. O dono da casa (`<dono>`) entra no grupo `lampiao`, e as pastas de conteúdo ficam com modo `2775` (grupo com escrita e setgid), para pôr PDFs em `conhecimento/entrada/` sem `sudo` e para o servidor MCP, que roda na conta dele junto com o Hermes, ler `livros.sqlite`. Preferido a `DynamicUser=yes` porque o conteúdo é uma pasta só, compartilhada por vários serviços e pelo dono.
- O Hermes já está instalado na conta do usuário (`~/.hermes`) e continua lá, como unidade de usuário com `loginctl enable-linger` para subir sem login. O Ollama também roda na conta do usuário (`~/.config/systemd/user/ollama.service`), ver a seção do modelo de conversa.
- Dois alvos agrupam os serviços, pensando na energia off-grid:
  - `lampiao-leve.target`: hoje é a base (Caddy, nomes na rede e controle do painel); Kiwix, chat e apps têm `PartOf=` nele e ligam pelos interruptores (ver [Ligar e desligar](#ligar-e-desligar)). Roda sem usar a GPU.
  - `lampiao-ia.target`: Ollama e Hermes. Como os dois são unidades de usuário, este alvo também é de usuário (`~/.config/systemd/user/lampiao-ia.target`, ainda não criado): um alvo de sistema não sobe unidades de usuário. Liga com `systemctl --user start lampiao-ia.target`, depois do modo leve. A base de conhecimento não tem serviço: o servidor MCP abre o arquivo do índice quando o Hermes o inicia.
  - Trocar de modo é `systemctl --user start` ou `stop` do alvo de IA; o modo leve continua ligado. O painel mostra a IA como "desligada" quando ela não responde.
- Tarefas periódicas usam timers do systemd: backup para o Umbrel e verificação de checksum do conteúdo. Atualização de conteúdo e de pacotes é manual e só com internet.
- Logs: `journalctl -u <serviço>`.

### Apps com nome próprio e painel de serviços (10/12/2026)

- Apps que guardam dados no navegador por origem ou esperam estar na raiz (5eTools, Mango) ganham um nome `.local` próprio em vez de um caminho no Caddy. Cada nome é publicado por uma instância de [`lampiao-nome@.service`](../sistema/systemd/lampiao-nome@.service) (`avahi-publish` com o mesmo IP fixo) e tem um bloco no Caddyfile com `tls internal` e `so_lan`.
- 5eTools: as versões 2024 e 2014 ficam em origens separadas para configurações, homebrew e DM Screen não se misturarem. Substitui o Caddy avulso do atalho `5etools.sh` (porta 8080, `*.localhost`); os dados salvos no navegador nessa origem antiga não passam sozinhos para a nova.
- Mango: roda como `<dono>`, dono da biblioteca em `data/`; `HOME` aponta para `data/` porque o serviço não vê a pasta pessoal. Sem tela, as fontes que abrem web view usam `xvfb-run` (pacote `xorg-server-xvfb`). O app de desktop (`mango-desktop`) não deve rodar junto com o serviço: os dois abririam o mesmo banco.
- Atalhos: `5etools.desktop` e `mango.desktop` abrem os nomes `.local` com `brave --app` (o `5etools.sh` antigo, porta 8080, ficou sem uso); `servicos-do-pc.desktop` abre o Cockpit.
- Atalho na área de trabalho: [`lampiao.desktop`](../sistema/desktop/lampiao.desktop), instalado em `~/.local/share/applications/` (cópia em `~/Área de trabalho`), roda [`lampiao-abrir`](../ferramentas/lampiao-abrir) com o ícone de app da marca (`web/lampiao-app-icon.svg`, copiado para `/opt/lampiao/`). Detalhes em [Ligar e desligar](#ligar-e-desligar).
- Interruptores no painel (10/12/2026): cartões com o campo `servico` em `servicos.json` ganham um interruptor. O clique faz `POST /controle/ligar|desligar?servico=<unidade>`; o Caddy só repassa pedidos do próprio PC (`127.0.0.1`, `::1`, `<IP>`) com `Sec-Fetch-Site: same-origin` (barra outra página que tente postar) e responde `/controle/pode` com 204 para o painel saber se mostra o interruptor ativo. Por trás, [`webhook`](../sistema/controle/hooks.json) (pacote `webhook`, [`lampiao-controle.service`](../sistema/systemd/lampiao-controle.service), usuário `lampiao`, porta 8093) roda `systemctl --no-ask-password start|stop` só se a unidade casar com a lista; a [regra do polkit](../sistema/polkit/50-lampiao-controle.rules) libera ao `lampiao` só `start`/`stop` dessas mesmas unidades (5etools, mango, kiwix, chat, qwen4). Caddy e Mapas ficam sem interruptor. Nos outros aparelhos o interruptor aparece desativado. Estado ao subir (11/12/2026): enquanto a checagem não responde, o painel pergunta `GET /controle/estado?servico=<unidade>` (gancho `estado` do webhook, `systemctl is-active`); `activating`/`active` mostra "Ligando" e reconfere a cada 3 s até responder; o interruptor já fica habilitado nesse estado, mas marcado com `aria-disabled` e `title` "Ainda ligando", e ignora o clique. Passados 10 min desde que o cartão entrou em Ligando, o cartão vira "Ligado, sem resposta", para de reconferir e libera o interruptor para desligar. O cartão do chat confere `/chat/api/vivo`, que responde 204 sem perguntar à IA: com o Qwen4 desligado, o chat aparece "Funcionando", o Qwen4 "Parado", e a página do chat avisa que a IA está desligada (até 14/12/2026 a checagem era `/chat/api/modelos`, que dá 503 sem a IA, e o chat ficava 10 min em "Ligando"). Desde 14/12/2026 ligar o chat liga junto o Qwen4 (`Wants=lampiao-qwen4.service` no chat, sem `After=`: o chat responde na hora e a IA lê o modelo em paralelo); desligar o chat deixa a IA ligada. Sem o gancho, fica "Parado" como antes.
- Ligar/desligar cada serviço: Cockpit em `http://127.0.0.1:9090` (só no próprio PC; o Cockpit aceita HTTP sem redirecionar quando a conexão vem de localhost), tela Serviços, filtro `lampiao`. Login com a conta do Linux e "acesso administrativo" para mexer em serviços do sistema.
- Instalação: `servicos-a.sh` (fora do repo, hoje em `<BASE>/admin/antigos/`), com os passos copiados de `sistema/`.

### Ligar e desligar

Desde 11/12/2026 nada do Lampião sobe no boot. O ícone liga só a base e abre o painel; cada serviço liga pelo seu interruptor; o painel ou o menu do ícone desligam tudo.

- Base (`lampiao-leve.target`, desde 11/12/2026): Caddy, `lampiao-controle` (webhook dos interruptores), `lampiao-mdns` e as instâncias de `lampiao-nome@` (baratos, para os celulares acharem os nomes). É o mínimo para o painel abrir, mostrar o que está ligado e controlar o resto. Pedido do usuário: o ícone serve para ver e controlar, não para ligar as funções.
- Ligar: o ícone roda [`lampiao-abrir`](../ferramentas/lampiao-abrir), que dá `systemctl start lampiao-leve.target` (o alvo puxa o Caddy pelo `Wants=`; 1 a 2 s; quem já está ligado fica como está, e um pedaço da base que tenha caído volta), espera até 5 s o `lampiao.local` responder e abre `brave --app=https://lampiao.local/`. Biblioteca (kiwix), chat, 5eTools, Mango e Qwen4 não entram no `Wants=`: se estavam ligados continuam, se estavam desligados continuam, e ligam pelos interruptores do painel, um por um, sem mexer na base.
- Desligar tudo: botão "Desligar o Lampião" no painel (só no próprio PC, como os interruptores: `POST /controle/desligar-tudo`, gancho do webhook que roda `lampiao-abrir desligar`: `systemctl --no-block stop` no Qwen4, no Caddy e por último no alvo, uma unidade por chamada, porque o systemd 262 nega pelo polkit um `systemctl` com várias unidades) ou "Desligar o Lampião" no menu de botão direito do ícone (`lampiao-abrir desligar`). O kiwix, o chat, os apps, o mDNS, os nomes e o próprio webhook param junto (`PartOf=lampiao-leve.target`), inclusive se foram ligados à parte, com o alvo parado. Como o webhook e o Caddy param no meio do pedido, a resposta pode chegar como 502 ou conexão cortada (testado em 14/12/2026: o botão dizia "Não deu para desligar"); o painel então confere por até 10 s se o Lampião parou de responder antes de dizer que falhou. Depois disso, o próximo clique no ícone liga só a base.
- Ligar tudo: botão "Ligar tudo" no topo, ao lado do "Desligar o Lampião" (só no próprio PC): `POST /controle/ligar-tudo`, gancho que roda `lampiao-abrir ligar` e dá `systemctl --no-block start` em kiwix, chat, 5eTools, Mangá e Qwen4, um por chamada. Não mexe na base (ela serve o painel). Depois o painel reconfere os cartões, que mostram "Ligando" até responder. Fora do PC (celular, outro aparelho) os botões não aparecem e uma linha abaixo dos cartões diz por quê, com base no código de `/controle/pode` (403 = outro aparelho; sem resposta = não deu para saber). O painel estático sai com `Cache-Control: no-cache` (o navegador revalida pelo ETag), para um `painel.js` velho não ficar guardado por dias sem os botões novos.
- Sem senha: a [regra do polkit](../sistema/polkit/50-lampiao-controle.rules) libera `start`/`stop` do alvo, do Caddy e dos interruptores a quem está na sessão ativa do PC e é do grupo `wheel`; ao usuário `lampiao` (webhook) libera os interruptores e só o `stop` do alvo e do Caddy. A regra não mudou com a base: o polkit só confere a unidade pedida (o alvo), não as que ela puxa.
- Com o Lampião desligado, os outros aparelhos da casa não acham `lampiao.local` até alguém clicar no ícone no PC.
- Na mão: `sudo systemctl start lampiao-leve.target` (base) e `sudo systemctl start lampiao-kiwix` (um serviço); `sudo systemctl stop lampiao-leve.target lampiao-qwen4 caddy` (tudo). Para voltar a subir a base no boot: `sudo systemctl enable lampiao-leve.target caddy`.
- Conferir: `systemctl is-active caddy lampiao-kiwix lampiao-mdns lampiao-chat lampiao-5etools lampiao-mango lampiao-controle lampiao-qwen4`.
- Testado em 11/12/2026 com unidades de usuário de mentira (`systemctl --user`, mesmo alvo e mesmos `PartOf=` do repositório, `lampiao-abrir` de verdade com `systemctl`, `curl` e `brave` trocados): o ícone liga só a base; cada interruptor liga e desliga um serviço sem derrubar a base; clicar de novo não mexe no que está ligado ou desligado e religa a base que caiu; "Desligar o Lampião" para tudo, Qwen4 e Caddy inclusive. A versão anterior falhava em 10 desses itens (ligava tudo). A lógica do polkit foi conferida com um polkit de mentira em Node; o `pkcheck` não serve, porque o polkitd só aceita os detalhes `unit`/`verb` de quem é root. Os testes ficam em `<BASE>/admin/icone-so-painel-teste/` (`teste-unidades.sh <repositório>`, `polkit-teste.js <regra>` e `teste-script.sh`, que roda o script de instalação numa raiz de mentira).
- Instalação: pelo instalador único (`sistema/instalar.sh`, abaixo). Até 14/12/2026 eram `ligar-pelo-icone.sh` e `icone-so-painel.sh`, fora do repo.

## Instalar e conferir (14/12/2026)

Até 14/12/2026 cada mudança tinha um script avulso em `<pasta antiga de scripts>/` (hoje `<BASE>/admin/antigos/`), uns copiando da pasta de trabalho e outros de um commit fixo; a máquina divergiu do repositório mais de uma vez (Mango com `PrivateDevices=yes`, ícone antigo, chat com 5 trechos). Agora há um instalador só, [`sistema/instalar.sh`](../sistema/instalar.sh):

```fish
git -C <repositório> fetch origin
sudo bash <repositório>/sistema/instalar.sh --conferir origin/main   # só mostra o que difere
sudo bash <repositório>/sistema/instalar.sh origin/main              # instala o que difere
```

- Lê cada arquivo do commit com `git show`, nunca da pasta de trabalho, e confere tudo (JSON, Python, `bash -n`, `caddy adapt`) antes de trocar o primeiro arquivo.
- Troca só o que difere, guarda a versão anterior em `<BASE>/admin/antes/<data>/` e grava o commit em `/opt/lampiao/COMMIT`. Para voltar, rode de novo com o commit anterior, que ele mostra.
- Depois: `daemon-reload`, `reload` do Caddy e `try-restart` só do que mudou e já estava ligado. Não liga nada e não reinicia o Qwen4 (avisa).
- O lançador do Qwen4 (`ferramentas/qwen4.sh`) agora está no repositório e é instalado em `<BASE>/apps/qwen4/qwen4.sh` (até 17/12/2026 em `<pasta antiga do Qwen4>/`), onde o `lampiao-qwen4.service` o chama.
- Todo PR passa pela [verificação automática](../.github/workflows/verificar.yml): `bash -n` e `shellcheck` nos scripts, `pyflakes`, sintaxe do JavaScript, os JSON, `caddy adapt` nos dois Caddyfiles (Caddy 2.10.2) e o `teste_chat.py`. O `teste_conhecimento.py` fica de fora porque baixa o modelo.
- Fora do instalador: o venv e o `pip`, os links em `/usr/local/bin`, `enable`/`disable` de unidades, os dados de `/srv/lampiao` e a cópia do atalho na Área de trabalho.

### Outro computador (17/12/2026)

Pedido do usuário: instalar o mesmo Lampião em outro computador seguindo um passo a passo, e deixar o repositório pronto para outras pessoas. O passo a passo é o [manual](manual.md).

- Configuração por computador em `/etc/lampiao/lampiao.conf` ([modelo](../sistema/lampiao.conf.exemplo)): `DONO` (conta), `BASE` (pasta no HD), `IP` e `REDE`. As unidades, os Caddyfiles e o `sysusers.d` trazem `__DONO__`, `__CASA__` (pasta pessoal do dono, lida do `getent`), `__BASE__`, `__IP__` e `__REDE__`; o instalador lê o arquivo sem executá-lo, valida cada valor, preenche os campos ao ler cada arquivo de `sistema/` do commit e para se sobrar algum. Com os valores do PC de referência o resultado é igual ao instalado antes, salvo comentários e `RequiresMountsFor=<disco de dados>` → `<BASE>` (Mango, 5eTools, Qwen4), que pede o mesmo ponto de montagem. Escolhido em vez de variáveis de ambiente do Caddy e de `EnvironmentFile`, que não alcançam `User=`, `RequiresMountsFor=` nem o `sysusers.d`.
- O instalador acha o repositório pela pasta dele mesmo (antes fixo em `<repositório>`) e recusa rodar sem `/srv/lampiao`, que sem o link viraria uma pasta na partição do sistema.
- [`sistema/preparar.sh`](../sistema/preparar.sh): preparo de um computador novo, idempotente, que junta o que ficava fora do instalador: pacotes, usuário `lampiao`, pastas e link, venv, o próprio instalador, links em `/usr/local/bin`, `enable` do Avahi e da indexação automática, `MulticastDNS=no` no resolved, `offline.sh` e a regra do ufw. Não fixa o IP (o nome da conexão muda de PC para PC) nem baixa conteúdo.
- [`sistema/offline.sh`](../sistema/offline.sh) entrou no repositório (antes só em `<BASE>/admin/`), sem mudança de lógica.
- `lampiao-abrir` abre o painel no navegador padrão (`xdg-open`) quando não há `brave`.
- A verificação automática roda o instalador numa raiz de teste com a configuração de exemplo e faz o `caddy adapt` nos Caddyfiles já preenchidos.
- Licença: o usuário escolheu deixar o repositório sem licença por enquanto (17/12/2026).

### App para celular (19/12/2026)

Pedido do usuário: uma versão mobile first, com tela de instalação que deixe escolher o que baixar de cada coisa, país, região e cidade do mapa, e IA local ou MCP. Na conversa ficou claro que é um app para quem quer usar o Lampião no celular ou tablet sem o PC; o painel web do PC continua como está.

- APK em vez de PWA: o conteúdo passa de dezenas de GB, os downloads precisam continuar com a tela apagada e a IA precisa de código nativo. O usuário escolheu o APK.
- Leitor de ZIM e recorte de PMTiles escritos em Kotlin no próprio app: a libkiwix e o java-libkiwix são GPL-3 e o repositório não tem licença; o `go-pmtiles` não roda no Android. Os dois são testados contra as ferramentas oficiais no Actions.
- Telas em HTML no WebView, servidas por dentro do app: reaproveitam o estilo e a página de mapas do painel e seguem a marca, sem framework.
- "MCP" no celular: uma IA de fora (como o Claude) consulta os livros e os mapas do celular quando há rede, confirmado pelo usuário. Como o Claude Desktop e o Claude Code alcançam o celular só pela rede local, o app abre um servidor MCP por HTTP na Wi-Fi, com código de acesso.
- IA no celular: Qwen3.5 (0,8B, 2B ou 4B, Q4_K_M) com o llama.cpp na mesma versão do PC. A instalação recomenda pelo tamanho da memória, sem passar do modelo equilibrado.
- O APK é compilado no GitHub Actions porque o ambiente de desenvolvimento não alcança o SDK do Android.

### Primeiro teste num celular real (19/12/2026)

O usuário instalou o APK e escolheu a Bósnia para testar os mapas. Encontrou: o botão "Usar o app" piscando durante o download, a Wikipédia falhando com "Unable to resolve host download.kiwix.org" (os mapas baixaram), o mapa cinza com "Parte do mapa não carregou" e o resumo sem o tamanho dos pacotes. Pediu também atualização automática e uma tela de configurações (mapas, IA, tema claro e escuro).

- Botão piscando: o progresso redesenhava a tela inteira a cada segundo; agora só o texto que mudou é trocado.
- Kiwix: o espelho oficial do `ftp.fau.de` entra quando o servidor principal não é encontrado. Como o espelho não tem `.sha256`, a conferência passa a ser o MD5 interno do `.zim`.
- Tamanhos: os livros sem tamanho eram consequência do mesmo erro de nome; os mapas nunca tinham tamanho antes do download e passaram a ser medidos pelos diretórios do PMTiles.
- Mapa cinza: o Chromium do PC abria os mesmos recortes sem erro. O teste no emulador, com a Bósnia recortada do build real do Protomaps e com a amostra oficial de Florença, deu "Failed to fetch" nos dois: defeito do app, não do arquivo. Causa: o WebView aplica o cabeçalho Range sozinho, pulando o início do fluxo que o app entrega (`InputStreamReader::Seek` do Chromium); o app já entregava o fluxo posicionado no início do pedaço, então todo pedido fora do byte 0 falhava. Agora o fluxo começa no byte 0 e para no fim do pedaço, e o teste do emulador falha se a página de mapas não pedir os tiles.
- Atualização pelo GitHub Releases, que exige a chave de assinatura fixa e repositório público (o repositório continua privado até o usuário decidir).

### Auditoria do código (20/12/2026)

Depois de dois meses de mudanças rápidas, uma auditoria do repositório inteiro achou o desenho coerente e o problema em cópias. Decidido: o que o chat, a manutenção e o envio de PDF repetiam foi para [`servico.py`](../ferramentas/servico.py), e o que as páginas do chat e da manutenção repetiam foi para [`conversa.js`](../painel/conversa.js). A lista dos interruptores continua escrita em cada arquivo que a usa (gerar todos de uma fonte daria mais código do que economiza); o teste [`teste_listas.py`](../ferramentas/teste_listas.py) no CI falha se uma cópia divergir. Na mesma rodada: o instalador passou a entregar o logo do tema escuro (as páginas pediam e ele não existia num computador novo), o CI confere que tudo o que as páginas do painel pedem foi instalado, e o chat deixou de mandar o texto do erro interno do SQLite ao navegador.

### Teste de máquina limpa (25/12/2026)

A revisão de produto de 21/12/2026 apontou que o `preparar.sh` nunca tinha rodado num computador novo e que o uso sem rede nunca tinha sido testado. O [`sistema/teste/maquina-limpa.sh`](../sistema/teste/maquina-limpa.sh) passou a fazer as duas coisas no Actions, a cada PR que mexe em `sistema/`, `ferramentas/` ou `painel/` e toda segunda-feira (o Arch muda os pacotes toda semana): sobe um contêiner `archlinux:latest` com systemd, roda o `preparar.sh` três vezes (sem configuração, com configuração e de novo), corta a rede do contêiner e usa o painel por `lampiao.local` e pelo IP, liga a biblioteca pelo interruptor, confere que ela serve um ZIM e que o chat está no ar, e desliga tudo pelo botão do painel. O contêiner é só a bancada de teste: o Lampião continua nativo.

Na primeira rodada, o teste achou dois pacotes que o `preparar.sh` não instalava e que um Arch mínimo não traz:

- `diffutils`: sem o `cmp`, o instalador achava todos os arquivos diferentes, trocava os 62 e reiniciava os serviços ligados a cada execução, e o `--conferir` nunca dava zero.
- `polkit`: sem ele, os interruptores do painel respondiam "Access denied".

Também mostrou que, num sistema com o `systemd-networkd-wait-online` ligado e sem rede, o Caddy espera 2 minutos para subir (ele vem com `After=network-online.target`). O teste imita o NetworkManager do CachyOS, que dá a rede por pronta logo quando não há conexão, e falha se a base levar mais de 15 segundos.

## Caddy como porta de entrada

- Um único [`Caddyfile`](../sistema/caddy/Caddyfile), instalado em `/etc/caddy/Caddyfile`, com um bloco por caminho da tabela acima (`file_server` para os estáticos, `reverse_proxy 127.0.0.1:<porta>` para os serviços). Usa a unidade `caddy.service` do pacote, sem override.
- HTTPS na rede local com `tls internal` (decidido em 27/10/2026): o Caddy cria uma autoridade certificadora própria em `/var/lib/caddy`, e o certificado raiz é instalado uma vez em cada aparelho da casa. É necessário porque o Vaultwarden, o Web Serial/Bluetooth do Meshtastic Web e a instalação do painel como app (PWA) só funcionam em contexto seguro.
  - A porta 80 só redireciona para HTTPS e entrega o certificado raiz em `/lampiao-ca.crt` (também disponível por HTTPS). O painel tem um bloco "Primeira vez neste aparelho" com o link e o passo a passo.
  - `skip_install_trust`: o Caddy não mexe no repositório de certificados do sistema; instalar no próprio PC é feito à mão, como nos outros aparelhos.
  - `default_sni` com o IP do PC, para quem acessa pelo IP (sem nome, o navegador não manda SNI).
  - Custos aceitos: alguns apps Android ignoram autoridades instaladas pelo usuário (o app do Bitwarden ainda não foi testado), e quem copiar a chave da autoridade em `/var/lib/caddy` consegue se passar por qualquer site para os aparelhos da casa. A pasta é do usuário `caddy`, com acesso restrito; se entrar no backup, entra cifrada.
  - Cabeçalhos: `X-Content-Type-Options`, `Referrer-Policy` e, no painel, uma `Content-Security-Policy` que só aceita arquivos da própria origem.
- Serviço desligado (11/12/2026): o `reverse_proxy` para uma porta fechada devolve 502 sem corpo, e o navegador mostra a página de erro dele ("HTTP ERROR 502"); na janela do painel (`brave --app`), sem botão de voltar, parecia que o Lampião tinha quebrado. O snippet `(desligado)`, importado no `lampiao.local` e em todo app com nome próprio, responde 502, 503 e 504 de erro do proxy com [`painel/desligado.html`](../painel/desligado.html) ("Este serviço está desligado", link para `https://lampiao.local/`), mantendo o código. A página leva o próprio estilo, porque é entregue em qualquer nome (`5etools.local/qualquer/caminho`), e tem CSP própria (`default-src 'none'; style-src 'unsafe-inline'`). Resposta 503 vinda do próprio serviço (o `llama-server` carregando o modelo) não é erro do proxy e passa como está. Quem abre pelo IP e cai nessa página volta pelo botão do navegador, porque o link usa o nome.
- Nome na rede: `lampiao.local` via mDNS, publicado por [`lampiao-mdns.service`](../sistema/systemd/lampiao-mdns.service) (`avahi-publish --address`), sem mudar o nome do PC. O IP fixo (`<IP>`) é a alternativa para aparelhos sem mDNS e está escrito no Caddyfile e na unidade; mudou o IP, muda nos dois. Sem acesso ao roteador, o IP é fixado no próprio PC pelo NetworkManager (decidido em 28/10/2026): `nmcli con mod "Conexão cabeada 1" ipv4.method manual ipv4.addresses <IP>/24 ipv4.gateway <roteador> ipv4.dns <roteador>`. Risco aceito: o roteador pode entregar o mesmo IP a outro aparelho, já que não sabe da fixação.
- Nomes `.local` no próprio PC: `lampiao.local` e os apps com nome próprio vêm do `/etc/hosts` (`127.0.0.1`), para abrir sem rede; ver [Funcionar sem rede nenhuma](#funcionar-sem-rede-nenhuma-offline). Os outros nomes `.local` continuam vindo do `mdns_minimal [NOTFOUND=return]`, antes de `resolve` em `/etc/nsswitch.conf` (pacote `nss-mdns`), com `MulticastDNS=no` em `/etc/systemd/resolved.conf.d/lampiao-sem-mdns.conf`, para o systemd-resolved não disputar a porta 5353 com o Avahi.
- Certificado raiz por aparelho: no Brave/Chromium do Linux vai no banco do usuário, não no do sistema (`certutil -d sql:$HOME/.pki/nssdb -A -t "C,," -n "Lampião" -i lampiao-ca.crt` e reabrir o navegador). No Android vai como "Certificado CA" em Configurações → Segurança → Criptografia e credenciais; o Brave aceita CAs de usuário.
- Firewall: só as portas 80 e 443 abertas, e só para a faixa da rede local (`ufw allow from <REDE> to any port 80,443 proto tcp`; o ufw é o firewall ativo no CachyOS). Ollama, o painel do Hermes e as portas internas ficam fechados e escutam só em `127.0.0.1`. O Caddy também corta conexões de fora de `<REDE>`, como segunda barreira.
- Biblioteca: [`lampiao-kiwix.service`](../sistema/systemd/lampiao-kiwix.service) roda `kiwix-serve` como `lampiao` em `127.0.0.1:8081` com `--urlRootLocation=/biblioteca`, lendo `/srv/lampiao/biblioteca/biblioteca.xml` (montado com `kiwix-manage`) e relendo o arquivo quando ele muda (`--monitorLibrary`). Sistema de arquivos só leitura e o restante do endurecimento do systemd. `RestrictAddressFamilies` precisa incluir `AF_NETLINK`: o kiwix-serve usa `getifaddrs` para conferir o `--address` e, sem isso, sai com "IP address is not available".
- O Caddy injeta a chave da API do Hermes (`header_up Authorization "Bearer {env.HERMES_API_KEY}"`), para a chave não aparecer no navegador. A rota `/assistente/` pede usuário e senha (`basic_auth`).

### Funcionar sem rede nenhuma (offline)

Requisito: o PC abre o Lampião com roteador, cabo e wifi desligados. Medido em 11/12/2026 com `unshare -rnm` (namespace só com `lo`, `/etc/hosts` e `nsswitch.conf` trocados por cópias, sem resolved nem avahi, Caddy com o `Caddyfile` do repositório, Brave headless):

| | Antes | Depois |
|---|---|---|
| `getent hosts lampiao.local` | falha | `127.0.0.1` |
| `https://lampiao.local/` no Caddy | sem resposta (nome não resolve) | 200 |
| `/controle/pode` | sem resposta | 204 (cliente é `127.0.0.1`) |
| Certificado `tls internal` | — | válido para `lampiao.local` (CA do Caddy, `ssl_verify_result=0`) |
| Brave abre `https://lampiao.local/` | falha | abre |

Causa: o nome só existia por mDNS (`avahi-publish` ligado ao IP `<IP>`); sem rede o PC perde o IP e o Avahi não tem interface. O Caddy não estava amarrado ao IP: escuta em todas as interfaces, e `default_sni`/blocos com `<IP>` são só texto para o certificado (emitido sem rede). Ele sobe e responde em `127.0.0.1` sem mudança.

Correção (script [`sistema/offline.sh`](../sistema/offline.sh), no repositório desde 17/12/2026 e rodado pelo `preparar.sh`; antes ficava em `<BASE>/admin/`; com backup `*.lampiao-antes`):

- `/etc/hosts`: `127.0.0.1 lampiao.local qwen4.local 5etools.local 5etools-2014.local mango.local`, num bloco marcado `lampiao-offline`. App novo com nome próprio: acrescentar o nome aí.
- `/etc/nsswitch.conf`: `files` passa para logo depois de `mymachines`, antes de `mdns_minimal`: `hosts: mymachines files mdns_minimal [NOTFOUND=return] resolve [!UNAVAIL=return] myhostname dns`. Sem isso o `hosts` nunca é consultado para `.local`.
- `offline.sh desfazer` tira só o que o script pôs: o bloco `lampiao-offline` do `hosts` e, se a linha `hosts:` do `nsswitch.conf` ainda for a do script, a linha de antes volta (se foi mudada à mão, avisa e não mexe). O que foi editado à mão depois da instalação fica; os backups ficam só como rede de segurança.
- Os celulares não mudam: perguntam por mDNS ao Avahi, que publica `lampiao.local` → `<IP>` (`lampiao-mdns` e `lampiao-nome@`) e não lê `/etc/hosts`. O `/controle` continua só no PC.
- `lampiao-abrir` só teve o comentário ajustado: o `curl` já resolve na hora pelo `hosts`.
- Não medido: o `avahi-publish` com o PC sem interface (o `lampiao-mdns` entra por `Wants=` do alvo, então falhar não derruba o resto; `Restart=on-failure` tenta de novo). Não afeta o uso no PC. `caddy`, `lampiao-mango` e `lampiao-qwen4` têm `After/Wants=network-online.target`: no boot sem rede, isso pode atrasar a subida até o tempo-limite do `NetworkManager-wait-online` (cerca de 1 min), sem impedir.

## Como o painel conversa com cada serviço

O painel segue a lógica do [ponytail](https://github.com/DietrichGebert/ponytail): antes de escrever código, subir a escada (precisa existir? já existe no projeto? a biblioteca padrão ou a plataforma resolvem? uma dependência instalada resolve? cabe em uma linha?) e só então escrever o mínimo que funciona, sem cortar validação, tratamento de erro, segurança ou acessibilidade. Aplicado ao painel:

| Pergunta da escada | Resposta no Lampião |
|---|---|
| Precisa existir? | Sim, mas só como página inicial: links, status e o chat. Assistente de instalação, atualizador, benchmark e gestão de apps do N.O.M.A.D. não entram. |
| Já existe? | Cada serviço tem a própria interface; o painel só leva até ela. Configuração do Hermes fica no painel do próprio Hermes. |
| A plataforma resolve? | O navegador faz as checagens de status com `fetch` e o streaming do chat com `ReadableStream`. HTML, CSS e JS sem framework, sem etapa de build, sem servidor próprio. |
| Dependência instalada? | MapLibre e a biblioteca `pmtiles` só na página de mapas, servidas localmente. |
| Mínimo que funciona | Um `index.html`, um `painel.js`, um `painel.css` e um `servicos.json`. |

Como cada parte funciona:

- `servicos.json` lista nome, descrição, endereço e, quando for diferente do endereço, o caminho de checagem de cada serviço, inclusive os do Umbrel. Apps com nome próprio (`https://5etools.local/`, `https://mango.local/`) entram com endereço absoluto e checagem obrigatória num caminho da mesma origem (`/estado/<nome>`, que o Caddy repassa à porta interna), porque a CSP do painel só deixa conferir em `self`. Ícones entram quando a lista crescer. Acrescentar um serviço é editar esse arquivo, sem mexer no código.
- Status dos serviços do Lampião: `fetch` no próprio caminho do Caddy (mesma origem) com tempo limite curto. Resposta 2xx (o `fetch` segue redirecionamentos) é "Funcionando"; erro ou tempo esgotado (5 s) é "Parado". Os arquivos do painel e da marca (logos, favicons, `site.webmanifest`) são copiados para `/srv/lampiao/painel` (comando no fim desta lista). Endereços de checagem:

  | Serviço | Checagem |
  |---|---|
  | Biblioteca | `/biblioteca/catalog/v2/root.xml` (a conferir na versão instalada) |
  | Assistente | `/assistente/api/v1/models` (a conferir) |
  | Escola, livros, mídia, senhas | página inicial do caminho |
  | Mapas | `/mapas/arquivos/areas.json` (o `.pmtiles` não: a checagem baixaria o arquivo inteiro) |
  | Ferramentas, rádio | presença do arquivo principal |

- Status dos apps do Umbrel: outra origem, então o painel usa `fetch(url, {mode: "no-cors"})`. A resposta é opaca, mas distingue "respondeu" de "erro de rede", o que basta para o indicador.
- Busca na biblioteca: uma caixa de busca que abre `/biblioteca/search?pattern=...` do Kiwix. Sem código de busca próprio.
- Chat: página do painel que envia a conversa para `/chat/api/perguntar` (serviço `lampiao-chat`, seção [Chat do painel](#chat-do-painel-rag-direto-no-ollama)), lê a resposta em streaming e mostra as fontes. O histórico fica no navegador, só enquanto a página está aberta.
- Aparência: segue o [taste-skill](https://github.com/Leonxlnx/taste-skill), com as cores e tipos do [manual da marca](marca/manual-da-marca.md) e dos [tokens](marca/tokens.json).
- Página inicial redesenhada (14/12/2026): cabeçalho fixo com o logo e o botão "Desligar o Lampião", título "Serviços da casa" com o resumo ("4 de 7 serviços funcionando", `role="status"`), cartões em grade com ícone, estado (ponto + palavra) e "Abrir". Ícones Lucide 1.91.0 copiados em [`painel/icones.svg`](../painel/icones.svg) (`<use href="/icones.svg#nome">`); cada serviço escolhe o seu pelo campo `icone` de `servicos.json`.
- Caminho de volta (14/12/2026): todo cartão abre o serviço em outra aba (`target="_blank" rel="noopener"`); o painel fica na aba (ou na janela `brave --app`) de onde saiu. Escolhido no lugar de uma barra injetada pelo Caddy porque o Caddy padrão não reescreve o corpo das respostas (precisaria de plugin), e a barra quebraria apps que ocupam a tela inteira (5eTools, Mango, mapas).
- Estado depois de desligar (14/12/2026): o painel reconfere todos os cartões a cada 15 s e ao voltar para a aba. Se o Caddy não responde (`HEAD /servicos.json` com erro de rede), todos os cartões viram "Desligado", os interruptores ficam inativos, o botão de desligar some, e uma faixa diz como ligar de novo; quando o Lampião volta, o painel se recompõe sozinho. Antes os cartões ficavam com o último estado ("Funcionando") depois do "Desligar o Lampião".
- Comece aqui (25/12/2026): a página inicial abre com sete assuntos de crise (água, saúde, onde ir, luz e energia, comida, comunicação, consertos) antes dos cartões de serviço. Cada um leva a uma seção de [`painel/comece/`](../painel/comece/) com os números de emergência no alto e caminhos prontos: a pergunta já escrita no "Perguntar aos livros" (`/chat/?pergunta=`), a busca em português em todos os livros da biblioteca (`/biblioteca/search?books.filter.lang=por&pattern=`, busca em vários ZIMs do kiwix-serve) e o mapa com os locais certos marcados (`/mapas/?locais=farmacia,hospital`). Motivo: a revisão de produto de 21/12/2026 achou o painel com cara de console; quem chega numa crise procura "água", não "Kiwix".
- Só o instalado aparece (25/12/2026): cada cartão de `servicos.json` diz em `requer` o arquivo ou pasta sem o qual não funciona; o instalador confere na máquina, tira os cartões que faltam e o próprio campo, e a página "Comece aqui" esconde os caminhos para serviço ausente. Depois de instalar um app, rode o instalador de novo. O cartão "Qwen4" virou "Conversar com a IA", pelo nome da função.
- Páginas internas do painel (25/12/2026): chat, mapas, manutenção e Comece aqui ganharam o mesmo cabeçalho fixo da página inicial, com um botão "Início" visível (antes só o logo levava de volta, sem dizer). O chat mostra exemplos de pergunta até a primeira; o mapa sem área baixada esconde a moldura vazia; a manutenção diz "IA da casa" no lugar de "Qwen4"; o texto digitado nas caixas de pergunta deixou o negrito.
- Comece aqui no app (25/12/2026): o início do app Android abre com os mesmos assuntos de crise. Com a IA no celular, cada assunto abre a pergunta pronta (`/ia/?pergunta=`); sem ela, a busca de títulos da biblioteca (`/biblioteca/?q=`); "Onde ir" abre o mapa com os locais marcados. A tela da IA mostra exemplos de pergunta, e o título dela não some mais atrás do botão "Nova conversa".
- Textos do painel seguem a voz da marca: português, frases curtas, nomes de função ("Biblioteca", "Mapas") em vez de nomes de programa.
- Instalar ou atualizar o painel: copiar da raiz do repositório, na conta do dono (que está no grupo `lampiao`; a pasta tem setgid, então os arquivos ficam com o grupo certo, e o Caddy lê pela permissão de leitura de todos):

  ```bash
  install -d -m 2775 /srv/lampiao/painel/{chat,mapas}
  install -m 644 -t /srv/lampiao/painel/chat/ painel/chat/{index.html,chat.js}
  install -m 644 -t /srv/lampiao/painel/mapas/ painel/mapas/{index.html,mapas.js}
  install -m 644 -t /srv/lampiao/painel/ \
    painel/{index.html,painel.css,painel.js,servicos.json,desligado.html,icones.svg} \
    marca/lampiao/web/{favicon.ico,favicon.svg,apple-touch-icon.png,site.webmanifest,icon-192.png,icon-512.png,maskable-512.png} \
    marca/lampiao/svg/lampiao-horizontal-cor{,-fundo-escuro}.svg
  ```

O ponytail também pode ser instalado como skill no próprio Hermes (ele lista o Hermes Agent entre os agentes suportados), para que o Hermes siga a mesma regra quando ajudar a escrever código do Lampião.

## Integração com o Hermes Agent

O Hermes Agent (Nous Research) já está instalado na máquina e é a interface de conversa. Fatos da [documentação do Hermes](https://github.com/NousResearch/hermes-agent/tree/main/website/docs), lida em 27/10/2026:

- Aceita provedores de nuvem (OpenRouter, Anthropic, Nous Portal e outros) e o Ollama como provedor `ollama` (`providers.ollama.base_url: http://127.0.0.1:11434/v1`). O modelo local precisa ter chamada de ferramentas.
- Tem troca automática de provedor (`fallback_providers` em `~/.hermes/config.yaml`, ou `hermes fallback`): quando o provedor principal falha por queda de conexão, erro de servidor ou de autenticação, passa para o próximo da lista sem perder a conversa.
- Carrega ferramentas externas por MCP, configuradas em `mcp_servers` no mesmo arquivo, com filtro de quais ferramentas cada servidor expõe.
- Expõe uma API compatível com OpenAI (`API_SERVER_ENABLED=true`, porta 8642, chave obrigatória) quando roda `hermes gateway`.
- Lê `~/.hermes/SOUL.md` como identidade e aceita skills em `~/.hermes/skills/`.
- Tem um painel de administração próprio (`hermes dashboard`, porta 9119), que inclui terminal e configuração.

Como o Lampião usa isso:

| Peça | Configuração |
|---|---|
| Modelo | Um modelo de nuvem pela API. O Ollama local fica só para conversa, escolhido à mão (seção abaixo) |
| Identidade | `SOUL.md` em português: responder em português, citar a fonte local (livro e página, artigo da biblioteca), dizer quando não encontrou nada nas fontes, unidades métricas e datas dd/mm/aaaa |
| Ferramentas | Um servidor MCP do Lampião (abaixo) |
| Ferramentas desligadas para a API | Terminal, escrita de arquivos, navegador e busca na web, via `hermes tools` para a plataforma `api_server`. Quem conversa pelo painel só consulta. |
| Painel do Hermes | Continua em `127.0.0.1:9119`, só para o dono, no próprio PC ou por túnel SSH. Não passa pelo Caddy, porque dá acesso a terminal. |

### Modelo de conversa: nuvem no Hermes, Ollama só para conversa

Decisão de 27/10/2026, revista em 03/11/2026: o Hermes usa os modelos de nuvem pela API e **não tem fallback** para o Ollama. O `fallback_providers` com `qwen3:4b` ficou em uso de 28/10 a 03/11 e foi retirado, porque o Hermes com ferramentas num modelo local é lento demais nesta GPU (medições abaixo). Sem internet, o Ollama é usado direto, só para conversa simples, escolhido à mão (`ollama run` ou o seletor do chat do painel).

```yaml
# ~/.hermes/config.yaml (desde 03/11/2026)
model:
  provider: anthropic
  default: claude-opus-5
  ollama_num_ctx: 65536   # o Hermes exige ~64k de contexto para usar ferramentas

providers:
  ollama:
    base_url: http://127.0.0.1:11434/v1
```

O Ollama roda como serviço de usuário (`~/.config/systemd/user/ollama.service`, binário em `~/.local/bin`), só em `127.0.0.1`, com `OLLAMA_FLASH_ATTENTION=1` e `OLLAMA_KV_CACHE_TYPE=q8_0`. Não é pacote do sistema.

Medido na GTX 1060 6 GB com contexto de 64k (28/10/2026):

| Modelo | Velocidade | GPU/CPU | Chama ferramentas |
|---|---|---|---|
| `qwen3:4b` (escolhido) | 12,2 tokens/s | 53% GPU | Sim |
| `qwen3:8b` | 5,1 tokens/s | 43% GPU | Sim |

Medido em 03/11/2026: o prompt do Hermes tem de 15,1 mil a 15,2 mil tokens por requisição (log do Ollama). O `ollama_num_ctx` do config não chegou ao Ollama, que carregava o modelo com o padrão de 4.096 e cortava o prompt; o modelo perdia as instruções e os esquemas das ferramentas e entrava em loop. Com `OLLAMA_CONTEXT_LENGTH=32768` no serviço, o `qwen3:4b` ficou 76% na GPU e levou 250 s para responder; o `qwen3:8b` foi ainda mais lento. Com 16k o prompt mal cabe. Por isso o contexto global do Ollama voltou ao padrão (4.096, modelo inteiro na GPU, rápido para conversa), e quem precisar de mais pede `num_ctx` na própria requisição.

A GTX 1060 (Pascal) roda pela biblioteca CUDA 12 do Ollama; a CUDA 13 não a suporta. O `qwen3:4b` pensa antes de responder, o que gasta parte dos tokens.

Como a troca acontece:

| Situação | O que o Hermes faz |
|---|---|
| Internet funcionando | Usa o modelo de nuvem |
| Internet cai durante uma resposta | A chamada à nuvem falha por conexão; o Hermes passa para o Ollama e continua a mesma resposta com o histórico da conversa |
| Próxima mensagem | Tenta a nuvem primeiro de novo. Sem internet, falha e cai no Ollama outra vez |
| Internet volta | A mensagem seguinte já sai pela nuvem, sem nenhuma ação |
| Queda longa (horas ou dias) | Trocar o provedor principal para o Ollama com `hermes model` (ou `/model` dentro do chat), para não esperar a falha da nuvem a cada mensagem. Desfazer do mesmo jeito quando a internet voltar |

Cuidados:

- A troca automática só funciona se o Ollama estiver ligado (`systemctl --user is-active ollama`) e o `qwen3:4b` já baixado. No modo leve, sem internet, não há IA.
- Cada mensagem sem internet espera a falha da nuvem antes de cair no Ollama. Se essa espera ficar longa, reduzir o tempo limite de conexão do provedor de nuvem ou usar a troca manual. A medir no teste de aceite.
- O teste de aceite inclui a IA: desligar o roteador da internet no meio de uma conversa e conferir que a resposta continua pelo Ollama.
- Os embeddings do RAG são sempre locais (fastembed na CPU, dentro do servidor MCP e do script de indexação), com ou sem internet. Misturar embeddings de modelos diferentes quebra a busca, e assim a base de conhecimento não depende da nuvem nem do Ollama.
- Com internet, a conversa e os trechos que as ferramentas devolvem (livros, documentos da casa, notas) vão para o provedor de nuvem. Documentos pessoais que não devem sair do PC precisam ficar fora da base de conhecimento ou exigir a troca manual para o Ollama.
- A chave da API fica em `~/.hermes/.env`, fora do repositório.

### Servidor MCP do Lampião

Um único programa Python pequeno (`ferramentas/lampiao-mcp`), iniciado pelo Hermes via stdio, com três ferramentas de leitura. A primeira está pronta (etapa 4); as duas do Kiwix ficam para depois:

| Ferramenta | O que faz | Fala com |
|---|---|---|
| `buscar_conhecimento(pergunta, tema, limite)` | Gera o embedding da pergunta com fastembed, busca os trechos mais próximos e devolve texto, livro, página e semelhança. `tema` (opcional) restringe a uma subpasta; os temas existentes aparecem na descrição da ferramenta. `limite` vai de 1 a 20, padrão 5 | `conhecimento/indice/livros.sqlite` |
| `buscar_biblioteca(termo, livro)` | Busca de texto completo nos ZIMs e devolve título, trecho e link | `kiwix-serve` (`/biblioteca/search`) |
| `ler_artigo(link)` | Devolve o texto de um artigo da biblioteca | `kiwix-serve` |

A Wikipedia e os outros ZIMs ficam fora do banco vetorial: o Hermes consulta o Kiwix na hora. Indexar a Wikipedia inteira custaria dezenas de GB e horas de GPU sem ganho claro.

Antes de escrever as ferramentas do Kiwix, conferir se já existe um servidor MCP pronto para o Kiwix que as cubra.

O servidor fala o protocolo MCP direto, com a biblioteca padrão do Python (JSON-RPC, uma mensagem por linha), sem o SDK do MCP. Abre o índice só para leitura a cada busca, então enxerga o que o indexador acabou de gravar, e nunca baixa o modelo (`HF_HUB_OFFLINE`).

## RAG com livros

Decisão de 27/10/2026: RAG primeiro, ajuste fino só se o RAG não bastar.

Entram na base de conhecimento os documentos que não estão em ZIM: Sisteminha Embrapa, cartilhas da Infoteca-e e do Alice, livros de off-grid (energia, água, comunicação), Formulário e Memento Fitoterápico da Anvisa e documentos pessoais da casa.

A base de conhecimento é um componente próprio do Lampião, pequeno, com a mesma combinação já testada na máquina do usuário: embeddings com fastembed/ONNX na CPU e índice em sqlite-vec. Não passa pelo Ollama, que fica só para conversa, e não precisa de serviço: o índice é um arquivo SQLite.

| Peça | Escolha |
|---|---|
| Modelo de embedding | `google/embeddinggemma-300m`, 768 dimensões, treinado para busca. Desde a troca de 06/11/2026 (ver abaixo). Antes era o MiniLM de 384 dimensões |
| Prefixos | Pergunta: `task: search result \| query: `. Trecho: `title: none \| text: `. O fastembed não aplica o prefixo sozinho, então `ferramentas/conhecimento.py` põe os dois |
| Onde roda | fastembed, na CPU, dentro do script de indexação e do servidor MCP |
| Índice | `conhecimento/indice/livros.sqlite`, com a extensão sqlite-vec |

Teste de similaridade feito pelo usuário em 27/10/2026 com o MiniLM, modelo que saiu em 06/11/2026 (cosseno; quanto maior, mais parecido):

| Par de frases | Cosseno |
|---|---|
| "backup do meu vault do Obsidian" e "cópia de segurança das notas no Obsidian" | 0,615 |
| "backup do meu vault" e "receita de bolo de cenoura" | 0,183 |
| "ficha do personagem mago elfo da campanha" e "planilha do meu feitiçeiro élfico em Crônicas de Inagolor" | 0,692 |
| "ficha do personagem mago elfo" e "relatório trimestral de faturamento" | 0,042 |
| "o gato está dormindo no sofá" e "the cat is sleeping on the couch" | 0,985 |

O modelo entende paráfrase em português (0,62 a 0,69), separa bem o que não tem relação (0,04 a 0,18) e casa português com inglês (0,985). Isso permite perguntar em português e achar trechos das fontes em inglês que o Lampião mantém como alternativa.

Indexação (`ferramentas/lampiao-indexar`, sem argumentos, rodado à mão ou pelas unidades [`lampiao-indexar.path`](../sistema/systemd/lampiao-indexar.path) e [`.timer`](../sistema/systemd/lampiao-indexar.timer)):

1. Percorrer `conhecimento/entrada/` com as subpastas. A primeira subpasta vira o tema do livro (`entrada/saude/onde-nao-ha-medico.pdf` tem tema `saude`); PDF na raiz fica sem tema. O título é o nome do arquivo sem `.pdf`. Arquivos e pastas começados com ponto são ignorados.
2. Pular o que não mudou: mesmo tamanho e data, ou mesmo SHA-256. Arquivo movido ou renomeado (mesmo SHA-256 em outro caminho) só muda de caminho e tema, sem reindexar. Arquivo apagado sai do índice.
3. Extrair o texto com `pdftotext` (poppler), página a página. Se mais da metade das páginas vier sem texto, o PDF é escaneado e passa antes por `ocrmypdf -l por --force-ocr` numa cópia temporária (o `--skip-text` pulava PDFs do Word, que trazem uma camada de texto vazia sobre a imagem; páginas que já tinham texto ficam com o original) dentro de `indice/` (no HD, porque `/tmp` fica na RAM); o original não é alterado.
4. Dividir cada página em trechos de até 500 caracteres com 100 de sobreposição, cortando em fim de frase quando dá. O modelo lê até 2048 tokens por trecho (o MiniLM lia 128); os trechos continuam curtos para a busca ser precisa, e o trecho nunca atravessa páginas, então a página citada é exata.
5. Gerar o embedding de cada trecho com fastembed e gravar o livro e os trechos numa transação só: se a indexação parar no meio, o livro fica como estava.
6. Mostrar no log o que fez e terminar com código 1 se algum arquivo falhou (a próxima rodada tenta de novo; o resto do acervo segue indexado).

Os vetores ficam numa coluna comum da tabela `trechos`, e a busca calcula `vec_distance_cosine` do sqlite-vec em todos os trechos. Para dezenas de milhares de trechos isso leva décimos de segundo, e apagar em cascata e filtrar por tema continuam sendo SQL simples, sem tabela virtual `vec0` para manter em sincronia. O banco guarda o nome do modelo; abrir com outro modelo dá erro, em vez de misturar vetores.

Quando roda:

- [`lampiao-indexar.path`](../sistema/systemd/lampiao-indexar.path): dispara quando um arquivo é gravado, apagado ou movido em `entrada/`. O inotify não olha dentro das subpastas.
- [`lampiao-indexar.timer`](../sistema/systemd/lampiao-indexar.timer): a cada 15 minutos, para as subpastas de tema e o que chegar durante uma indexação. Sem mudança, a rodada só confere tamanho e data dos arquivos e não carrega o modelo.
- [`lampiao-indexar.service`](../sistema/systemd/lampiao-indexar.service): roda como `lampiao`, com prioridade baixa de CPU e disco, sem rede, escrevendo só em `conhecimento/indice/`.
- À mão: `lampiao-indexar`, na conta do dono. Uma trava em `indice/.trava` faz uma segunda indexação esperar a primeira. O indexador cria os arquivos com escrita para o grupo `lampiao`, então tanto faz quem rodou por último.

Adicionar PDF pela página (14/12/2026): a página "Perguntar aos livros" tem o botão "Adicionar PDF", que manda o arquivo a [`lampiao-envio`](../ferramentas/lampiao-envio) (`POST /conhecimento/api/enviar?nome=...`, corpo `application/pdf`). O serviço grava em `entrada/.enviando/` (pasta com ponto: o indexador ignora e o inotify não vê), confere que o conteúdo começa com `%PDF-`, e só então cria o link em `entrada/` com o nome saneado (sem pasta, sem caractere de controle, sem ponto no começo, até 120 caracteres; nome repetido vira `x (2).pdf`, nunca sobrescreve). O link na raiz de `entrada/` dispara o `lampiao-indexar.path`; o livro entra sem tema. Limites: 500 MB (no Caddy com `request_body max_size` e de novo no serviço), 1 GB livre no HD, 60 s sem receber dados derruba o envio. Como os interruptores, o Caddy só repassa do próprio PC e com `Sec-Fetch-Site: same-origin`; o serviço ainda exige `Content-Type: application/pdf`, que outro site não manda sem CORS. Nos outros aparelhos `/conhecimento/api/pode` dá 403 e o botão não aparece. `GET /conhecimento/api/estado` mostra a fila (PDFs de `entrada/` que o índice ainda não tem com aquele tamanho), se o indexador está rodando (trava `indice/.trava` ocupada) e os 5 últimos livros indexados; a página reconfere a cada 10 s enquanto houver fila. O serviço faz parte da base, não depende do chat nem do Qwen4, e escreve só em `entrada/`. Um PDF que o indexador não consegue ler fica na fila até ser apagado de `entrada/`.

Acervo atual (27/10/2026): 17 PDFs em `<BASE>/Base de conhecimento livros/` (primeiros socorros, Onde Não Há Médico, instalações elétricas e hidráulicas, eletrônica, radioamadorismo, fermentação, marcenaria, costura, manutenção de carros e edificações, Arquiteto Descalço, The Knowledge, Encyclopedia of Country Living). São **copiados** (não movidos) para `conhecimento/entrada/` como o usuário `lampiao`, para ficarem com dono e grupo certos; a pasta original fica intacta até o dono decidir o que fazer com ela:

```bash
sudo -u lampiao cp -t /srv/lampiao/conhecimento/entrada/ "<BASE>/Base de conhecimento livros/"*.pdf
```

O teste ([`ferramentas/teste_conhecimento.py`](../ferramentas/teste_conhecimento.py)) cria PDFs de exemplo numa pasta temporária, indexa, busca pelo servidor MCP e confere livro e página do trecho certo, o filtro por tema, os erros de argumento, e que arquivo sem mudança é pulado, movido só muda de caminho, alterado é reindexado e apagado sai do índice. O OCR não entra no teste. O modelo de embedding é baixado uma vez, na primeira indexação feita com internet, e fica em `conhecimento/modelo/`.

### Instalar e testar a base de conhecimento

Na conta do dono, a partir da raiz do repositório:

```bash
# 1. Programas do sistema e pasta do modelo
sudo pacman -S --needed poppler tesseract-data-por ghostscript
sudo install -d -o lampiao -g lampiao -m 2775 <BASE>/dados/conhecimento/modelo

# 2. Python isolado com fastembed, sqlite-vec e ocrmypdf (este só existe no AUR, por isso vem do pip)
sudo python -m venv /opt/lampiao/venv
sudo /opt/lampiao/venv/bin/pip install -r ferramentas/requisitos.txt

# 3. Scripts
sudo install -Dm644 -t /opt/lampiao/ferramentas/ ferramentas/conhecimento.py
sudo install -Dm755 -t /opt/lampiao/ferramentas/ ferramentas/lampiao-indexar ferramentas/lampiao-mcp
sudo ln -sf /opt/lampiao/ferramentas/lampiao-{indexar,mcp} /usr/local/bin/

# 4. Primeira indexação, com internet: baixa o modelo (~1,2 GB) e indexa os 17 PDFs.
#    Na conta do dono (precisa estar no grupo lampiao: conferir com `id`).
lampiao-indexar

# 5. Teste com PDFs de exemplo (não mexe em /srv/lampiao)
/opt/lampiao/venv/bin/python3 ferramentas/teste_conhecimento.py
#    O chat tem teste próprio, sem modelo nem índice (IA e busca falsas):
/opt/lampiao/venv/bin/python3 ferramentas/teste_chat.py

# 6. Indexar sozinho quando chegar arquivo
sudo install -m644 -t /etc/systemd/system/ sistema/systemd/lampiao-indexar.{service,path,timer}
sudo systemctl daemon-reload
sudo systemctl enable --now lampiao-indexar.path lampiao-indexar.timer
```

Se o `pip` não achar versão do `onnxruntime` para o Python do sistema (muito novo), criar o venv com uma versão anterior: `sudo uv venv --python 3.13 /opt/lampiao/venv` e `sudo uv pip install --python /opt/lampiao/venv/bin/python -r ferramentas/requisitos.txt`.

Conferir:

```bash
# Busca direto no servidor MCP, sem o Hermes
printf '%s\n' '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"buscar_conhecimento","arguments":{"pergunta":"como estancar um sangramento"}}}' | lampiao-mcp

# Indexação automática: copiar um PDF para entrada/ e olhar o log
journalctl -u lampiao-indexar -f
```

Ligar no Hermes, em `~/.hermes/config.yaml`, e reiniciar o Hermes (ou `/reload-mcp` no chat):

```yaml
mcp_servers:
  lampiao:
    command: /usr/local/bin/lampiao-mcp
```

Para atualizar os scripts depois, repetir o passo 3. Para reindexar tudo (por exemplo, ao trocar de modelo), apagar `/srv/lampiao/conhecimento/indice/livros.sqlite` e rodar `lampiao-indexar`.

Melhoria futura, sem data: trocar para o `bge-m3` (1024 dimensões, bem melhor em português). O custo é mudar a dimensão da tabela sqlite-vec, reindexar todos os livros e passar de cerca de 1,2 GB (EmbeddingGemma) para cerca de 2,2 GB de modelo. Só vale se o modelo atual começar a errar a busca com perguntas reais sobre os livros.

Por que o embedding é sempre local, mesmo com internet: o RAG tem duas etapas. Na busca, a pergunta vira um vetor e é comparada com os vetores dos trechos; isso exige o mesmo modelo de embedding na indexação e em toda pergunta, porque vetores de modelos diferentes não se comparam. Na resposta, o modelo de conversa lê os trechos encontrados; essa etapa segue a regra do Hermes (nuvem com internet, Ollama sem). Se o embedding fosse feito na nuvem, a busca pararia sem internet, ou seria preciso manter dois índices e indexar cada livro duas vezes. O modelo de embedding é pequeno e roda na CPU, e indexar localmente evita mandar os documentos inteiros para fora.

### Troca para o EmbeddingGemma (06/11/2026)

Benchmark com 60 perguntas, medido pelo time (o conjunto de perguntas não está no repositório). Acertos de cada modelo:

| Modelo de embedding | Acertos | Situação |
|---|---|---|
| `google/embeddinggemma-300m` | 48/60 | Escolhido |
| `e5-large` | 44/60 | Não escolhido |
| `paraphrase-multilingual-MiniLM-L12-v2` | 34/60 | Modelo anterior, a ser substituído |
| Qwen3 | — | Descartado por lentidão |

Estado em produção: o índice `livros.sqlite` ainda usa o MiniLM até o passo com sudo abaixo ser executado. Confira `meta.modelo` no banco para saber qual modelo está em uso. Os resultados de produção com o EmbeddingGemma ainda não foram medidos.

Passos da troca:

1. Refazer os vetores sem tocar no índice em uso. Rodar de `ferramentas/` do repositório com o Python do venv: `/opt/lampiao/venv/bin/python3 lampiao-reembutir /srv/lampiao/conhecimento/indice/livros-novo.sqlite`. O `lampiao-reembutir` não está no PATH. Para rodar de outro lugar, copiar o script junto com o `conhecimento.py` do Gemma, por exemplo para `<BASE>/admin/reembutir-bin/`; nunca de `/opt`. O modelo já precisa estar em `conhecimento/modelo/`, porque o script roda offline. Ele reaproveita o texto já extraído, mantém os ids dos trechos e pode ser interrompido e rodado de novo.
2. Com o reembutir concluído, trocar o índice com sudo: `sudo bash <BASE>/admin/antigos/embedding.sh`. O script troca `livros-novo.sqlite` por `livros.sqlite`, guarda o MiniLM em `livros-minilm.sqlite` (para desfazer) e reinstala as ferramentas. Ele fica fora do repositório, no HD, e só é executado pelo dono.
3. Reiniciar o Hermes (`systemctl --user restart hermes-gateway`) ou dar `/reload-mcp` no chat. Os `lampiao-mcp` que já estavam abertos continuam com o MiniLM carregado, e sem isso a busca quebra com erro de modelo diferente.
4. Conferir: `meta.modelo` é `google/embeddinggemma-300m` e a busca do servidor MCP acha a fonte esperada.

O `lampiao-reembutir` saiu do repositório em 20/12/2026, com a troca já feita; fica no histórico do git. Uma troca futura de modelo (o `bge-m3`, por exemplo) pode trazê-lo de volta ou simplesmente apagar o índice e indexar de novo.

### IA local: Qwen4 no lugar do Ollama

Decisão de 10/12/2026. O Qwen4-35B-A3B (MoE, 3B ativos) roda no `llama-server` e substitui o Ollama como IA local: é ela que responde o chat dos livros e tem chat próprio em `https://qwen4.local/`. Montagem, flags e benchmarks em `<BASE>/apps/qwen4/README.md`; instalado por `<BASE>/admin/antigos/qwen4.sh`.

- [`lampiao-qwen4.service`](../sistema/systemd/lampiao-qwen4.service): conta `<dono>` (dona dos arquivos do modelo), `127.0.0.1:8094`, `--alias qwen4`, `ProtectHome=read-only` (a tabela de n-gramas fica no SSD, em `~/.cache/qwen4`), `IPAddressAllow=localhost`. Não sobe no boot desde 11/12/2026 (sem `[Install]`) nem pelo ícone (desde a base, 11/12/2026): liga pelo interruptor do painel. Carregar leva 2 a 7 min: o `qwen4.sh` lê os 17 GB do shard 1 no HD para o cache antes de abrir a porta (no boot, disputando o disco, chegava a 7 min). Depois da leitura, o `llama-server` sobe em ~4 s (medido em `logs/server-cuda.log`).
- Onde fica o modelo (11/12/2026, backup em 17/12/2026): os shards rodam do SSD, em `~/.cache/qwen4`, e os arquivos em `apps/qwen4/models/` são links para lá (no SSD o Qwen4 fica pronto em ~40 s; do HD levava ~6 min). A cópia no HD fica em `<BASE>/apps/qwen4/backup-ssd/`, com `SHA256SUMS`; o serviço não usa essa cópia. Se o SSD falhar: `mkdir -p ~/.cache/qwen4; cp -a <BASE>/apps/qwen4/backup-ssd/. ~/.cache/qwen4/; rm ~/.cache/qwen4/SHA256SUMS`. Depois de trocar o modelo no SSD, a cópia fica velha: rodar de novo o `juntar-apps.sh` (abaixo) copia só o que mudou de tamanho.
- VRAM: `CTX=65536 CACHE=512` na unidade. 64k é o mínimo do Hermes, que usa o Qwen4 pelo apelido `qwen4` (`model_aliases` no `config.yaml`, `/model qwen4`). Com navegadores abertos o desktop usa até ~1,9 GB e um cache maior estoura (medido: `cudaMalloc failed: out of memory`); com 512 a geração ficou em ~16 t/s, igual à do 1024. O Qwen4 fica com ~4 GB da GPU enquanto ligado: para jogar, desligue pelo interruptor do painel. `StartLimitBurst=3` em 30 min impede tentar para sempre com a GPU cheia.
- Hermes: o prompt dele tem ~13,5 mil tokens; a 1ª mensagem leva ~2 min (leitura do prompt) e as seguintes ~40 s, porque o llama-server reaproveita o prefixo. Uso com ferramentas testado (terminal).
- Velocidade (GTX 1060): ~17 tokens/s de geração, ~185 tokens/s de leitura de prompt. No chat dos livros (prompt de 5 a 7 mil tokens): primeiro texto em ~45 s, resposta inteira em ~90 s. O `qwen3:4b-instruct` respondia em 15 s, mas o Qwen4 segue melhor as regras de citação.
- Caddy: site `qwen4.local` com `flush_interval -1` e `/estado/qwen4` → `/health` para o cartão do painel. Nome por `lampiao-nome@qwen4`, interruptor no webhook e no polkit como os outros.
- Ollama: `systemctl --user disable --now ollama`; os modelos continuam em `~/.ollama`. Os apelidos `local`/`local-fast` do Hermes apontam para ele e ficam sem resposta.

### Chat do painel: RAG direto na IA local

Decisão de 03/11/2026. Sem internet, o chat do painel não passa pelo Hermes: o prompt do Hermes tem cerca de 15 mil tokens e, num modelo local com contexto de 4096, chega truncado e entra em loop de chamadas de ferramenta (43 a 65 s por chamada no `qwen3:8b`). O [`ferramentas/lampiao-chat`](../ferramentas/lampiao-chat) faz o RAG ele mesmo, e o modelo só lê e resume, sem ferramentas:

1. `conhecimento.buscar()` acha os 5 trechos mais próximos da última pergunta (a mesma busca do servidor MCP). A pergunta anterior entra somando o vetor dela com peso 0,6 (`Q2 + 0,6·Q1`): "e quanto tempo leva?" ainda acha o assunto e, na troca de assunto, a anterior não toma a busca (na amostra, 47% das vagas do top-5 vinham do assunto antigo juntando o texto das duas perguntas, 9% somando os vetores).
2. `conhecimento.ampliar()` junta cada trecho aos vizinhos da mesma página, tirando a sobreposição de 100 caracteres. Trecho que já entrou no bloco de outro não ganha bloco próprio, então o modelo não lê o mesmo texto duas vezes. Cada bloco tem cerca de 1.500 caracteres. Um trecho de 500 caracteres sozinho costuma cortar a receita no meio, e o modelo completa o que falta inventando.
3. Os blocos vão numerados (`[n] livro, p. página`) no prompt de sistema, com temperatura 0,2 e `reasoning_effort: off` (sem a fase de pensar); o contexto de 64k (`CTX=65536`) é o do `lampiao-qwen4` (era 8192 no Ollama). As regras do prompt: usar só os trechos, citar `[n]` só onde a informação está, nunca inventar números, temperaturas, doses ou tempos, avisar quando o trecho está cortado em vez de montar a quantidade, não confundir solução concentrada com dose de uso, e dizer quando os livros não trazem a resposta.
4. A última mensagem do usuário ganha um lembrete curto com a mesma regra. Ele vai só para a IA, não volta para o navegador; modelos pequenos seguem melhor a instrução mais recente.
5. Busca e ampliação ficam no mesmo `try`: se o banco falhar, o chat responde 503 "Base de conhecimento indisponível" em JSON, em vez de derrubar a conexão.

Medido em 03/11/2026 com `qwen3:8b`, conferindo cada número da resposta contra os trechos: "Como fazer iogurte em casa?" e "Como purificar água para beber?" saíram sem número inventado, com o primeiro texto em cerca de 6 s e a resposta inteira em 35 a 55 s.

Modelo padrão trocado em 07/11/2026: o `qwen3:8b` não cabe na GPU (23 de 37 camadas) e levava 54 a 58 s na 1ª pergunta. O padrão agora é `qwen3:4b-instruct-2507-q4_K_M` (`MODELO_PADRAO` em `lampiao-chat`, ou `LAMPIAO_CHAT_MODELO`). O `qwen3:4b` comum só pensa (o Ollama ignora `think: false`) e o filtro de `modelos()` o exclui da lista; a variante instruct responde direto. Medido com o servidor real do chat e o Ollama com o modelo descarregado: 1ª pergunta com primeiro texto em 13,4 s e resposta em 15,8 s (inclui carregar o modelo); pergunta seguinte, primeiro texto em 0,6 s e resposta em 2,7 s. Nessa medição o Ollama pôs 86% do modelo na GPU com contexto de 8192 (o restante na CPU, com a GPU também em uso pelo desktop). A busca da medição foi por palavra-chave, pois o índice de produção ainda é o antigo (MiniLM) e a branch usa o Gemma: vale só para o tempo, não para a qualidade da resposta.

Integração ao painel (03/11/2026), instalada por `<BASE>/admin/antigos/chat.sh`:

- Serviço [`lampiao-chat.service`](../sistema/systemd/lampiao-chat.service): roda como `lampiao` em `127.0.0.1:8090`, sem `[Install]`, ligado pelo interruptor do painel (`PartOf=lampiao-leve.target` para parar junto). Sistema de arquivos só leitura, sem capabilities, `HF_HUB_OFFLINE=1` e `IPAddressAllow=localhost`: só recebe do Caddy e só fala com a IA local (`LAMPIAO_IA`, padrão `127.0.0.1:8094`, API OpenAI do llama-server desde 10/12/2026). Fica no modo leve porque não usa GPU; com a IA desligada, responde "A IA está desligada" em vez de cair, e "carregando" enquanto ela sobe.
- Caddy: `handle /chat/api/*` com `reverse_proxy 127.0.0.1:8090` e `flush_interval -1`, para o texto chegar ao navegador enquanto é gerado, sem buffer.
- Página [`painel/chat/`](../painel/chat/): HTML e JS próprios, sem biblioteca, dentro da CSP do painel. Lê a resposta em JSON por linha (`fontes`, depois `texto`, por fim `fim`), mostra o texto enquanto chega e as fontes como lista recolhível (`livro, p. página`, numeradas como os `[n]`). Botão Parar cancela a resposta. O histórico fica só na memória da página: recarregar apaga, e nada da conversa é gravado no PC. Vão no máximo 11 mensagens, sempre começando numa pergunta. Troca que deu erro não entra no histórico, e a pergunta volta para o campo.
- Seletor de modelo: a lista vem de `/chat/api/modelos`; a escolha fica no `localStorage` do navegador (chave `lampiao.chat.modelo`, só o nome do modelo, nada da conversa) e volta ao padrão quando o modelo some da IA.
- O painel mostra o cartão "Perguntar aos livros" com status pela rota `/chat/api/vivo`, que não depende da IA.
- Medido em 03/11/2026 pelo Caddy, no navegador, com `qwen3:8b`: primeiro texto em cerca de 10 s e resposta em 16 s para "Como ferver água para beber?". Na continuação "quanto tempo dura a água fervida guardada?", respondeu que os livros não trazem a informação.

### Manutenção: diagnóstico e RAG da documentação (17/12/2026)

Pedido do usuário: uma função de manutenção que diagnostique o que pode estar errado e um RAG para o Qwen4 orientar e ajustar o servidor com o que souber.

- Serviço [`lampiao-manutencao`](../ferramentas/lampiao-manutencao) ([unidade](../sistema/systemd/lampiao-manutencao.service), usuário `lampiao`, porta 8096), parte da base (`lampiao-leve.target`): o diagnóstico precisa abrir justamente quando o resto caiu. Página em `/manutencao/`, com o botão "Manutenção" no topo do painel. O Caddy só repassa `/manutencao/api/` do próprio PC e da própria página (`Sec-Fetch-Site: same-origin`), como `/controle/`: o diagnóstico mostra registros do sistema.
- Diagnóstico, só leitura: pasta de dados (`BASE/dados`, o HD montou?), espaço no disco do sistema e no da `BASE`, memória e swap, cada serviço da base, dos interruptores e do indexador (`systemctl show`, uma chamada só, sem polkit), se o serviço ligado responde na porta local (há quanto tempo está ligado, para não chamar de falha o Qwen4 que ainda carrega: mesmos 10 min do painel), reinícios automáticos, as últimas 15 linhas de aviso ou erro das últimas 24 h de cada serviço com problema (`journalctl`, por isso `SupplementaryGroups=systemd-journal`), o índice dos livros (livros, trechos e PDFs da entrada ainda fora do índice), outros serviços do PC com falha e o commit instalado. Serviço desligado não é problema: os interruptores ficam desligados até alguém ligar. Fora do diagnóstico: GPU e temperatura (o serviço roda com `PrivateDevices=yes`).
- RAG da documentação: o instalador copia `README.md` e `docs/*.md` do commit para `/opt/lampiao/docs/`. O serviço divide cada arquivo pelos títulos (ignora `#` dentro de bloco de código, que é comentário de shell), em trechos de até 1.200 caracteres com o caminho de títulos, e gera os vetores com o mesmo EmbeddingGemma da base de conhecimento, na memória, na primeira pergunta e quando um `.md` muda (cerca de 100 trechos hoje). A busca usa a pergunta mais o nome e o detalhe do que o diagnóstico marcou como falha ou atenção, e manda 6 trechos ao Qwen4 junto com o diagnóstico em texto. Sem o Qwen4, o diagnóstico funciona e a página oferece o botão de ligá-lo.
- Ajustar o servidor: o Qwen4 não executa nada. Ele pode sugerir uma ação de lista fechada (ligar, desligar ou reiniciar um dos serviços dos interruptores) numa linha `AÇÃO: <verbo> <serviço>`; o serviço só repassa as que estão na lista, e a página mostra cada uma como botão, que pede confirmação e usa o mesmo `/controle/` dos interruptores (reiniciar = desligar e ligar, porque o polkit só libera `start` e `stop`). Nenhuma permissão nova. O resto (editar arquivo, sudo, pacote) ele mostra como comando para o usuário rodar. Decidido assim para um modelo de 3 bilhões de parâmetros ativos não rodar comando livre como root.
- Teste: [`teste_manutencao.py`](../ferramentas/teste_manutencao.py) (divisão da documentação, lista de ações, diagnóstico de um serviço e conversa contra uma IA falsa), na verificação automática.

### Backup dos dados e busca por palavra (25/12/2026)

- **Busca por palavra testada e descartada.** A ideia era juntar uma busca por palavra (FTS5 do SQLite) à busca por vetor, para nomes exatos de remédio, peça ou planta. Medido com o EmbeddingGemma: num conjunto de 18 trechos e 20 perguntas, o vetor sozinho acertou o 1º lugar em 19 e a busca híbrida em 18 (uma palavra genérica puxou o trecho errado); num bulário sintético de 38 remédios com texto quase igual, os dois acertaram as 76 perguntas. Sem ganho medido, a busca segue só por vetor. Rever se um teste com os PDFs reais mostrar nome exato fora dos 5 primeiros.
- **`lampiao-backup`.** A auditoria de 20/12 apontou que não havia backup de `BASE` e que os PDFs enviados pelo botão só existiam no HD. O manual tinha o `rsync` à mão, mas o rsync não vem no `preparar.sh` e copiar o índice com o indexador rodando pode pegar o SQLite pela metade. O comando novo usa só a biblioteca padrão, nunca apaga no destino e se recusa a gravar no mesmo disco. Fica sem timer: um timer pede um disco de backup sempre ligado, o que ainda não foi decidido. Em PC já preparado, o atalho em `/usr/local/bin` vem com `sudo ln -sf /opt/lampiao/ferramentas/lampiao-backup /usr/local/bin/`.

## Mapas

Decisão de 30/11/2026, etapa 2 da ordem de montagem. Três recortes da build mundial do Protomaps, feitos com `pmtiles extract`, conforme a lista de conteúdo de 10/11/2026:

| Arquivo | Área | Zoom máximo | Estimativa |
|---|---|---|---|
| `brasil.pmtiles` | Brasil (`-74.0,-33.8,-34.8,5.3`) | 10 (rodovias, cidades, rios) | 0,3 a 0,6 GB |
| `sp-estado.pmtiles` | Estado de São Paulo (`-53.2,-25.4,-44.1,-19.7`) | 13 (estradas vicinais, bairros) | 0,3 a 0,8 GB |
| `sp-cidade.pmtiles` | Cidade de São Paulo (`-46.83,-24.01,-46.36,-23.36`) | 15 (ruas) | 0,1 a 0,4 GB |
| `<cidade>.pmtiles` | Cidade da casa e arredores, pedido de 14/12/2026 | 15 (ruas) | não medido |

As estimativas não foram medidas: `lampiao-mapas --simular` mostra o tamanho real antes de baixar. Medido na máquina em 14/12/2026 (build 20261214): Brasil 143 MB, estado 238 MB, cidade 99 MB; a pasta inteira com bibliotecas e fontes, 494 MB.

Locais úteis (14/12/2026): farmácias (`amenity=pharmacy`), hospitais (`amenity=hospital`, `healthcare=hospital`) e lojas de material de construção (`shop=hardware|doityourself|building_materials`, `trade=building_supplies`) da cidade da casa, tirados do OpenStreetMap pela API Overpass e gravados em `locais.json` (GeoJSON) por [`ferramentas/lampiao-locais.py`](../ferramentas/lampiao-locais.py). O estilo do Protomaps não mostra esses tipos, por isso viram uma camada própria. A página desenha um círculo por local (verde, vermelho e azul), o nome a partir do zoom 14 e uma ficha ao clicar (nome, tipo, endereço, telefone, horário, quando o OSM tem). Acima do mapa, uma lista que abre e fecha traz os locais em ordem alfabética, com caixas para mostrar ou esconder cada tipo; clicar num nome leva o mapa até ele. A lista vale para qualquer recorte. Os dados valem o que o OSM tem: loja sem cadastro no OSM não aparece, e endereço e telefone faltam em boa parte.

Impressão (14/12/2026): o botão "Imprimir" copia a imagem do mapa como está na tela, sempre no tema claro (no tema escuro, troca para o claro só durante a cópia e volta depois; pedido do usuário). O mapa é criado com `preserveDrawingBuffer` e imprime só ela, com área, escala, data e atribuição, seguida da lista dos locais marcados que caem dentro da área visível. Rotas de A até B ficaram para uma etapa própria, por decisão do usuário: exigem um motor de rotas rodando na máquina e os dados brutos do OSM.

Como funciona:

- Sem serviço. O Caddy serve `/srv/lampiao/mapas` em `/mapas/arquivos/` (`handle_path` + `file_server`, que aceita Range); o navegador lê do `.pmtiles` só os pedaços da tela, com a biblioteca `pmtiles`.
- Página [`painel/mapas/`](../painel/mapas/), dentro da CSP do painel: MapLibre GL 6.18.0 (módulo ES; o worker é um arquivo da mesma origem, então a CSP não precisa de `blob:`), estilo `@protomaps/basemaps` 5.7.2 com nomes em português (`lang: "pt"`), tema claro ou escuro conforme o aparelho, fontes Noto Sans e ícones (sprites v4) do `basemaps-assets`. Botões de zoom, escala métrica e "minha localização" (o GPS do celular funciona sem internet; o navegador só permite em HTTPS, que o Lampião já tem).
- Um seletor troca a área e enquadra o mapa nos limites gravados no arquivo. Passando do zoom máximo do recorte, o mapa amplia o último nível (até 18), sem detalhe novo. A troca automática de arquivo conforme o zoom ficou de fora: exigiria juntar os recortes num arquivo só ou montar o estilo com três fontes.
- `areas.json`, gravado pelo script no fim, lista só os recortes que existem. A página e o cartão do painel leem esse arquivo; sem ele, a página avisa que não há mapa baixado e o cartão mostra "Parado".
- Atribuição "© OpenStreetMap, Protomaps" no canto do mapa, exigida pela licença ODbL dos dados.

O [`ferramentas/lampiao-mapas`](../ferramentas/lampiao-mapas) baixa tudo, na conta do dono e sem sudo, com versões fixas: o programa `pmtiles` 1.31.2 (só para recortar) e os pacotes npm conferidos por SHA-256, e o `basemaps-assets` num commit fixo, conferido pelo git. Os recortes são gravados como `.parcial`, passam por `pmtiles verify` e só então substituem o arquivo em uso; o `locais.json` também, e uma falha do Overpass mantém o anterior. Sem `--build AAAAMMDD`, usa a build mais recente dos últimos 10 dias. Rodar de novo pula bibliotecas e fontes já conferidas e baixa de novo os recortes e os locais.

### Instalar os mapas

Na conta do dono, a partir da raiz do repositório, com internet:

```bash
# 1. Pasta dos mapas e Caddy com a rota /mapas/arquivos/
sudo install -d -o lampiao -g lampiao -m 2775 <BASE>/dados/mapas
sudo install -m644 sistema/caddy/Caddyfile /etc/caddy/Caddyfile
sudo systemctl reload caddy

# 2. Script e tamanho real de cada recorte, sem baixar
sudo install -Dm755 -t /opt/lampiao/ferramentas/ ferramentas/lampiao-mapas
sudo ln -sf /opt/lampiao/ferramentas/lampiao-mapas /usr/local/bin/
lampiao-mapas --simular

# 3. Baixar (bibliotecas, fontes e os recortes e os locais úteis)
lampiao-mapas

# Depois: só os locais úteis de novo (farmácias, hospitais, material de construção), sem rebaixar os ~500 MB de recortes
lampiao-mapas --so-locais

# 4. Página do mapa e cartão no painel (o comando de instalar o painel, acima, já inclui)
```

Conferir: abrir `https://lampiao.local/mapas/`, trocar entre as áreas e ampliar a cidade até ver nomes de rua. Sem internet, a página tem que abrir igual.

Testado em 14/12/2026 fora da máquina (cidade da casa, locais e impressão): Chromium nos temas claro e escuro com a CSP do painel, `.pmtiles` sintético e um `locais.json` gerado pelo conversor a partir de uma resposta do Overpass escrita à mão. A consulta real ao Overpass não foi testada: a rede da sessão bloqueia `overpass-api.de`.

Testado em 30/11/2026 fora da máquina: Caddy 2.10 com este Caddyfile (rota, Range com resposta 206 e tipo `text/javascript` no `.mjs`), Chromium nos temas claro e escuro e em 390 px de largura, sem erro de CSP, com um `.pmtiles` sintético no esquema do Protomaps. O script rodou inteiro com um `pmtiles` de mentira; o download do `pmtiles` real e o recorte da build não foram testados, porque a rede da sessão bloqueia o GitHub Releases e o `build.protomaps.com`.

## Conteúdo

### Pacotes de conteúdo e kit impresso (25/12/2026)

A curadoria dos livros vivia em listas fora do repositório, e o `lampiao-baixar biblioteca` sem nome trazia só a Wikipédia: outra pessoa que montasse o Lampião ficava sem os livros de água, rádio e plano familiar. Os pacotes em `conteudo/` levam a curadoria para o repositório. Cada pacote é um arquivo de texto com uma linha por livro, no mesmo estilo do `mapas.conf`, e o histórico do git é a versão de cada lista.

O repositório guarda só o nome no Kiwix ou o link na origem, nunca o arquivo, e só de obras que a própria editora distribui de graça. Os ZIMs são conferidos pelo SHA-256 que o Kiwix publica. Para os PDFs, governo, Embrapa e LABRE não publicam soma: o pacote fixa o SHA-256 de um download conferido à mão (aberto, livro inteiro). Sem valor fixo (`-`), o primeiro download é aceito se começar como PDF e o valor fica guardado para as rodadas seguintes. Em 26/12/2026 os cinco PDFs dos pacotes foram baixados com `curl`, abertos e fixados.

Na mesma conferência caíram quatro itens da lista de 17/12: a Cartilha do Radioamador e o Ato 3448/2026 (gov.br da Anatel responde ao `curl` com página anti-robô), o Manual do Agente Indígena de Saneamento (gov.br responde 401), a apostila de Eletrônica e Eletricidade da LABRE (página anti-robô) e o Guia Comunitário para a Saúde Ambiental da Hesperian (o link `_ob.pdf` tem só as duas páginas finais; o livro vem em capítulos). Ficam para baixar no navegador e copiar para `entrada/`.

Ficaram de fora até ter link direto conferido: Sol & Luz (BID, o servidor recusa download fora do navegador), o manual de fotovoltaica do CRESESB, os volumes do ABC da Agricultura Familiar, o segundo PDF do Sisteminha, RENAME, Memento Fitoterápico e Where There Is No Dentist (publicado em capítulos). O CSV de medicamentos da Anvisa muda todo dia e não cabe num SHA-256 fixo.

O kit impresso (`docs/kit-impresso.md`) cobre o caso em que o PC não liga: folhas para preencher à mão (como ligar, dados da casa, contatos, plano da família) e a lista dos trechos dos pacotes que valem papel.

## Time de bots

O desenvolvimento do Lampião usa catorze bots especializados, cada um um perfil do Hermes (`lampiao-<nome>`), descritos em `docs/bots.md`. Removidos em 20/12/2026 a pedido do usuário, na faxina depois da auditoria do código (`bots/`, `docs/bots.md` e a seção do `AGENTS.md`); ficam no histórico do git. Decisões de 06/11/2026:

- **Um perfil por bot**, criado e atualizado por `bots/instalar.sh` (sem sudo, idempotente). O repositório é a fonte: o `SOUL.md` de cada perfil é `bots/comum.md` + `bots/<nome>.md`.
- **Só Claude e Nvidia.** Haiku no nível 1, Sonnet no 2, Opus no 3; esforço `low`, `medium` e `high` presos ao modelo (`agent.reasoning_overrides`), para o fallback e a escalada rodarem com o esforço certo. O `nvidia/nemotron-3.5-lightning-30b-a3b` é o fallback do nível 1 e o segundo fallback dos níveis 2 e 3.
- **Trabalho pelo Kanban** do Hermes (board `default`, tenant `lampiao`): card com assignee dispara o bot pelo gateway; card sem assignee fica com a conversa.
- **Aprovação por bloqueio:** sudo, produção, dependências e mudanças destrutivas viram card bloqueado com `APROVAÇÃO:` até o usuário desbloquear.
- **Referências resumidas** em `docs/referencias/` (ponytail para a lógica, taste-skill para o visual); a marca vence o taste-skill quando divergem.
- **Regras do projeto** num `AGENTS.md` na raiz, que o Hermes carrega em qualquer sessão no repositório.

## Umbrel na mesma rede

Decidido: nada do Lampião é instalado no Umbrel, e ele continua sendo um sistema independente. O fato de o Umbrel usar Docker internamente não muda nada no Lampião.

- O painel lista os apps do Umbrel em `servicos.json`, com link e status (checagem `no-cors` descrita acima).
- Backup: se o Umbrel oferecer compartilhamento de rede (SMB), um timer do systemd copia `/srv/lampiao` para ele com `rsync`. A confirmar no Umbrel instalado.
- O Umbrel não acessa nada do Lampião além do que qualquer aparelho da casa acessa pelo Caddy.

### Comunicação sem internet (25/12/2026)

Da revisão de produto de 21/12/2026: o Lampião não tinha nada para a família se comunicar sem internet.

- Guia em [radio.md](radio.md), com fontes datadas: o que funciona sem internet, o que a Anatel permite (radiação restrita para LoRa, uso geral em 462/467 MHz, PX com cadastro, radioamador com COER), homologação, o que comprar, como configurar o Meshtastic e o plano de contato da família.
- Página estática [`painel/radio/`](../painel/radio/index.html) com a versão para a família e o plano para imprimir e preencher à mão. Papel porque funciona sem energia e sem aparelho.
- Região do Meshtastic: `ANZ` (915 a 928 MHz) no lugar de `BR_902`. As duas faixas são legais no Brasil, mas um nó só fala com outro da mesma região, e a comunidade brasileira e o próprio firmware usam `ANZ` para o Brasil.
- Integração ao painel (Meshtastic Web em `/radio/app/`, serviço `lampiao-radio`, posições no mapa) ficou como proposta em [radio.md](radio.md#proposta-de-integração-ao-painel): cada etapa precisa de um rádio de verdade para ser provada.

## Contexto brasileiro

A troca de cada conteúdo americano por fonte brasileira está no [mapa](nomad/mapa-do-nomad.md#contexto-brasileiro-e-próximos-passos). O que muda na arquitetura:

- Painel, `SOUL.md` do Hermes e textos de erro em português.
- OCR com `tesseract-data-por` e `ocrmypdf -l por`.
- Mapas: `brasil.pmtiles` em zoom médio e recortes do estado e da cidade em zoom alto, feitos com `pmtiles extract` a partir da build mundial do Protomaps.
- Rádio: Meshtastic na região `BR_902` (trocada por `ANZ` em 25/12/2026, ver [Comunicação sem internet](#comunicação-sem-internet-25122026)).
- Medicamentos: tabela da Anvisa e RENAME em SQLite com busca de texto (FTS5); a base da FDA continua como alternativa. Fica para depois do núcleo.
- Unidades métricas, Celsius, datas dd/mm/aaaa e fuso horário local configurado no sistema.

## Ordem de montagem sugerida

1. Caddy, painel estático e Kiwix com a Wikipedia em português (testa a rede local e o HTTPS).
2. Mapas do Brasil.
3. Hermes com o modelo de nuvem e o Qwen4 local (no lugar do Ollama desde 10/12/2026); testar desligando a internet.
4. Indexação dos livros e servidor MCP, começando pelos PDFs do Sisteminha.
5. Livros, ferramentas estáticas, rádio.
6. Jellyfin, Vaultwarden, Homebox, Grocy, backup para o Umbrel.

Revisada em 18/12/2026: o Kolibri saiu do roteiro e o Grocy (estoque de comida com validade, PHP e SQLite atrás do Caddy) entrou na etapa 6.
7. Teste de aceite: desligar o roteador da internet, manter a rede local e usar cada função.

## Decisões em aberto

Já respondidas (ver [decisões](decisoes.md)): HTTPS na rede local (`tls internal`), IP fixo do PC, qual Hermes (Hermes Agent da Nous Research), modelo de nuvem com internet e Ollama sem, modelo de nuvem (`claude-opus-5`, Anthropic) e local (`qwen3:4b`), RAG antes de ajuste fino (sim), base de conhecimento própria com embedding multilíngue na CPU e sqlite-vec (o que resolve banco vetorial e modelo de embedding) e Docker no Umbrel (nada é instalado nele).

| Decisão | Opções | Recomendação |
|---|---|---|
| Quem usa o chat | Só o dono ou a família toda pela rede | Família, com senha no Caddy e o Hermes da API sem terminal |

Dependem de levantamento na máquina (já listados nas [pendências](decisoes.md#pendências)): endereços dos apps do Umbrel e compartilhamento de rede do Umbrel.
