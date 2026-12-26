<picture>
  <source media="(prefers-color-scheme: dark)" srcset="imagens/capa-escuro.png">
  <img src="imagens/capa-claro.png" alt="Lampião. A luz que continua acesa quando a rede apaga." width="880">
</picture>

# Manual do Lampião

Este manual leva um computador vazio até o Lampião funcionando, explica o uso do dia a dia e o que fazer para ele continuar de pé. Tudo o que ele pede está no repositório: os programas vêm dos pacotes do sistema e o conteúdo (biblioteca, mapas, IA) é baixado por comandos do próprio Lampião.

Os comandos estão no formato do shell **fish**, o padrão do CachyOS. No bash funcionam igual, salvo onde o manual avisa. Onde aparece `BASE`, leia a pasta escolhida em `/etc/lampiao/lampiao.conf` (seção [3.3](#33-configurar-este-computador)).

## Sumário

1. [O que é](#1-o-que-é)
2. [Antes de começar](#2-antes-de-começar)
3. [Instalação](#3-instalação)
4. [Conteúdo](#4-conteúdo)
5. [Certificado em cada aparelho](#5-certificado-em-cada-aparelho)
6. [Uso do dia a dia](#6-uso-do-dia-a-dia)
7. [Manutenção](#7-manutenção)
8. [Quando algo não funciona](#8-quando-algo-não-funciona)
9. [Levar o Lampião para outro computador](#9-levar-o-lampião-para-outro-computador)
10. [Personalizar](#10-personalizar)
11. [Desinstalar](#11-desinstalar)
12. [App para celular](#12-app-para-celular)

## 1. O que é

O Lampião é um conjunto de programas que roda num PC da casa e atende os celulares e computadores pela rede local. Depois de montado, nada dele depende da internet. Em qualquer aparelho da casa, `https://lampiao.local/` abre o painel:

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="imagens/painel-escuro.png">
  <img src="imagens/painel-claro.png" alt="Painel do Lampião: no alto, Comece aqui com os assuntos água, saúde, onde ir, luz e energia, comida, comunicação e consertos; embaixo, os cartões dos serviços da casa" width="880">
</picture>

| Cartão | O que faz | Precisa de |
|---|---|---|
| Biblioteca | Wikipedia e outros livros de consulta (Kiwix) | Arquivos `.zim`, baixados com `lampiao-baixar biblioteca` |
| Mapas | Ruas, estradas e locais úteis (farmácias, hospitais, material de construção), com impressão e "minha localização" | Áreas baixadas com `lampiao-mapas` |
| Perguntar aos livros | Pergunta em português; a resposta cita o livro e a página de cada trecho. Tem botão para adicionar PDF | Seus PDFs e a IA local |
| Conversar com a IA | IA local (Qwen4) para conversar | Placa de vídeo com 6 GB ou mais |
| 5eTools | Regras e ferramentas de D&D 5e | Opcional |
| Mangá | Leitor de mangá (Mango) | Opcional |

No alto do painel, **Comece aqui** reúne o que a família procura numa crise: água, saúde, onde ir, luz e energia, comida, comunicação e consertos. Cada assunto mostra os números de emergência e leva direto à pergunta pronta nos livros, à busca na biblioteca e ao mapa com farmácias e hospitais marcados.

O painel mostra só os cartões do que está instalado: o instalador confere a coluna "Precisa de" na máquina. Instalou ou baixou algo depois (biblioteca, mapas, IA, 5eTools, Mangá)? Rode o instalador de novo ([7.2](#72-atualizar-o-lampião)) para o cartão aparecer.

Nada sobe sozinho quando o PC liga. O ícone **Lampião** liga a base e abre o painel; cada cartão tem um interruptor, e um botão desliga tudo.

## 2. Antes de começar

| | O que precisa | Observação |
|---|---|---|
| Sistema | [CachyOS](https://cachyos.org/) ou outro Linux baseado no Arch (`pacman`, `systemd`) | Em outra família de Linux, [`sistema/preparar.sh`](../sistema/preparar.sh) vale como roteiro, com os nomes dos pacotes trocados |
| Conta | Sua conta no grupo `wheel` (administrador) | É o que deixa o ícone ligar o Lampião sem pedir senha |
| Rede | Um roteador e um IP fixo para o PC | A internet só é necessária durante a montagem e nas atualizações |
| Disco | Espaço para o conteúdo escolhido | Ver a tabela abaixo |
| IA local | Opcional. Placa NVIDIA (CUDA) ou AMD/Intel (Vulkan) com 6 GB ou mais | Sem ela, o resto do Lampião funciona e o chat dos livros avisa que a IA está desligada |

Espaço em disco de cada parte:

| Conteúdo | Tamanho |
|---|---|
| Programas e o Python da base de conhecimento | cerca de 2 GB |
| Modelo de busca dos livros (EmbeddingGemma) | cerca de 1,2 GB |
| Mapas de um país em zoom 10, um estado em 13 e duas cidades em 15 | cerca de 0,5 GB |
| Wikipedia em português | de alguns GB (sem imagens) a dezenas de GB (completa); `lampiao-baixar` mostra o tamanho antes |
| IA local (modelo Qwen4-35B-A3B) | cerca de 29 GB, de preferência num SSD |

Como referência de desempenho: com GTX 1060 de 6 GB, Ryzen 5 5600 e 32 GB de RAM, a IA gera cerca de 17 tokens (pedaços de palavra) por segundo e responde ao chat dos livros em cerca de 90 s.

## 3. Instalação

Faça com internet. Leva de meia hora a algumas horas, quase tudo esperando download.

### 3.1 Disco para os dados (opcional)

Por padrão o Lampião guarda tudo em `/var/lib/lampiao`, no disco do sistema. Para usar um HD ou partição separada, monte-o sempre no mesmo lugar antes de continuar. Exemplo com `/mnt/dados`:

```fish
lsblk -f                                    # anote o UUID do disco
sudo mkdir -p /mnt/dados
echo 'UUID=<UUID do disco> /mnt/dados ext4 defaults,nofail 0 2' | sudo tee -a /etc/fstab
sudo systemctl daemon-reload
sudo mount /mnt/dados
```

Troque `ext4` pelo sistema de arquivos do disco. Use um sistema de arquivos do Linux (ext4, btrfs, xfs): o Lampião depende de dono e permissões, que NTFS e exFAT não guardam. O `nofail` deixa o PC ligar mesmo sem o disco; os serviços do Lampião esperam por ele.

### 3.2 Baixar o Lampião

```fish
sudo pacman -S --needed git
git clone https://github.com/leocoradi/Bunker ~/lampiao
```

O repositório pode ficar em qualquer pasta da sua conta. Este manual usa `~/lampiao`.

### 3.3 Configurar este computador

Todo valor que muda de um computador para outro fica num arquivo só:

```fish
sudo install -Dm644 ~/lampiao/sistema/lampiao.conf.exemplo /etc/lampiao/lampiao.conf
ip -4 addr                                  # mostra o IP atual e a faixa da rede
sudo nano /etc/lampiao/lampiao.conf
```

| Chave | O que é | Exemplo |
|---|---|---|
| `DONO` | Sua conta no Linux | `ana` |
| `BASE` | Pasta de todos os dados do Lampião | `/var/lib/lampiao` (padrão) ou `/mnt/dados/lampiao` |
| `IP` | IP fixo deste PC na rede da casa | `192.168.1.200` |
| `REDE` | Faixa da rede da casa; só ela acessa o Lampião | `192.168.1.0/24` |

Se `ip -4 addr` mostra o PC como `192.168.1.23/24`, a faixa é `192.168.1.0/24`. Para o IP fixo, escolha um número alto, fora da faixa que o roteador distribui (no roteador, a opção costuma se chamar "DHCP"). Uma chave por linha, sem aspas e sem espaço em volta do `=`.

### 3.4 Preparar e instalar

Um comando faz o resto:

```fish
sudo bash ~/lampiao/sistema/preparar.sh
```

Em ordem, ele:

1. instala os pacotes do sistema (o `pacman` pede confirmação);
2. cria o usuário `lampiao` e põe sua conta no grupo dele;
3. cria as pastas em `BASE` (`dados/`, `admin/`, `apps/`) e o atalho `/srv/lampiao`, que aponta para `BASE/dados`;
4. monta o Python isolado da base de conhecimento em `/opt/lampiao/venv`;
5. instala todos os arquivos do repositório com `sistema/instalar.sh`;
6. instala os comandos `lampiao-baixar`, `lampiao-mapas` e `lampiao-indexar`, liga a indexação automática dos livros e os nomes `.local` na rede;
7. faz o PC achar `lampiao.local` mesmo sem rede e libera a rede da casa no firewall.

Pode rodar de novo quantas vezes precisar: cada passo confere o que já existe e só faz o que falta. Se parar com erro, a mensagem diz o que corrigir. Ele não liga nada, não baixa conteúdo e não fixa o IP.

> [!IMPORTANT]
> Ao terminar, **saia da sua conta e entre de novo**. Só assim o grupo `lampiao` vale, e sem ele os comandos de conteúdo não conseguem gravar nas pastas.

### 3.5 Fixar o IP

Descubra o nome da conexão e fixe nela o mesmo `IP` do `lampiao.conf`. O gateway e o DNS costumam ser o próprio roteador (o primeiro endereço da faixa):

```fish
nmcli -g NAME con show --active
sudo nmcli con mod "<nome da conexão>" ipv4.method manual ipv4.addresses 192.168.1.200/24 ipv4.gateway 192.168.1.1 ipv4.dns 192.168.1.1
sudo nmcli con up "<nome da conexão>"
```

### 3.6 Primeiro acesso

Procure **Lampião** no menu de aplicativos e clique. O ícone liga a base e abre o painel em `https://lampiao.local/`. Na primeira vez o navegador avisa que o certificado não é confiável: faça a [seção 5](#5-certificado-em-cada-aparelho) também neste PC.

Os cartões aparecem, mas ainda vazios. Falta o conteúdo da [seção 4](#4-conteúdo).

## 4. Conteúdo

Cada parte é independente: baixe só o que interessa. Todos os comandos rodam na sua conta, **sem sudo**, e podem rodar de novo: o que já foi baixado e conferido é pulado. Cada arquivo é conferido pela soma SHA-256 antes de entrar no Lampião.

**Pacotes prontos.** O jeito mais curto de encher a Biblioteca e "Perguntar aos livros" é baixar os pacotes do Lampião: listas revisadas de livros de distribuição livre, em português sempre que existe, guardadas no repositório em [`conteudo/`](../conteudo/).

```fish
lampiao-baixar pacote              # lista os pacotes, com o que cada um traz
lampiao-baixar pacote agua plano   # baixa os pacotes escolhidos
lampiao-baixar pacote todos        # cerca de 12,5 GB, quase tudo da Wikipédia e do iFixit
```

| Pacote | O que traz |
|---|---|
| `consulta` | Wikipédia em português completa sem imagens e Wikilivros (Biblioteca) |
| `saude` | Wikipédia médica em português (Biblioteca) |
| `reparos` | iFixit, em inglês (Biblioteca) |
| `agua` | Manual de Saneamento da Funasa e cisterna rural da Embrapa (PDFs) |
| `radio` | Questões da prova de radioamador, da LABRE (PDF) |
| `plano` | Plano de contingência da família e Defesa Civil no Bolso (PDFs) |

Os livros da Biblioteca seguem as regras da [4.1](#41-biblioteca). Os PDFs vão para `conhecimento/entrada/<tema>/` e entram em "Perguntar aos livros" na indexação seguinte. Um livro que falhar (endereço mudou, edição nova na origem) fica de fora com um aviso, sem atrapalhar os outros; o que já estava em `entrada/` nunca é sobrescrito. Como os pacotes conferem cada PDF está em [`conteudo/README.md`](../conteudo/README.md).

Vários desses livros são feitos para virar papel: o [kit impresso](kit-impresso.md) diz o que imprimir para o dia em que o PC não ligar.

### 4.1 Biblioteca

```fish
lampiao-baixar biblioteca                         # Wikipedia em português, completa
lampiao-baixar biblioteca wikipedia_pt_all_nopic  # a mesma, sem imagens (bem menor)
```

O nome é o começo do arquivo no [catálogo do Kiwix](https://download.kiwix.org/zim/), sem a data; o comando pega a versão mais recente, mostra o tamanho, confere o espaço livre e cadastra na biblioteca. Dá para passar vários nomes de uma vez. Ligue a Biblioteca pelo interruptor do painel.

### 4.2 Livros para "Perguntar aos livros"

Copie os PDFs para `/srv/lampiao/conhecimento/entrada/`. Uma subpasta vira o tema: `entrada/saude/manual.pdf` tem o tema `saude`. PDF escaneado passa por OCR em português sozinho.

```fish
cp *.pdf /srv/lampiao/conhecimento/entrada/
lampiao-indexar
```

A primeira indexação precisa de internet, porque baixa o modelo de busca. Daí em diante o PC indexa sozinho, quando um arquivo chega em `entrada/` e a cada 15 minutos. No próprio PC, o botão "Adicionar PDF" da página faz o mesmo que a cópia.

### 4.3 Mapas

As áreas ficam em `/etc/lampiao/mapas.conf`. Comece pelo exemplo e troque pelas áreas que interessam:

```fish
sudo install -Dm644 ~/lampiao/sistema/mapas.conf.exemplo /etc/lampiao/mapas.conf
sudo nano /etc/lampiao/mapas.conf
lampiao-mapas --simular     # mostra o tamanho de cada área, sem baixar
lampiao-mapas               # baixa
```

Cada linha `recorte` é uma área do seletor do mapa: `recorte|arquivo.pmtiles|nome no painel|oeste,sul,leste,norte|zoom`. Zoom 10 mostra rodovias e cidades (país), 13 estradas vicinais e bairros (estado), 15 ruas (cidade). A linha `locais` marca farmácias, hospitais e lojas de material de construção numa área do tamanho de uma cidade. Para achar os limites de uma área, use [bboxfinder.com](http://bboxfinder.com/) ou "Exportar" em [openstreetmap.org](https://www.openstreetmap.org/).

Sem o `mapas.conf`, o `lampiao-mapas` baixa só o Brasil em zoom 10. Rodar de novo atualiza; `lampiao-mapas --so-locais` atualiza só os locais.

### 4.4 IA local (opcional)

```fish
lampiao-baixar ia                   # placa NVIDIA (precisa do driver: nvidia-smi responde)
lampiao-baixar ia --vulkan          # placa AMD ou Intel
lampiao-baixar ia --copia-no-hd     # também guarda uma cópia do modelo em BASE
```

Baixa o `llama.cpp` na versão testada com o Lampião e os dois arquivos do modelo Qwen4-35B-A3B (cerca de 29 GB). O modelo fica em `~/.cache/qwen4`, na sua pasta pessoal, que costuma estar no SSD: num HD a IA carrega e responde mais devagar. A `--copia-no-hd` guarda uma cópia conferida em `BASE/apps/qwen4/backup-ssd`, útil para reinstalar sem internet.

Os ajustes vêm calibrados para uma placa de 6 GB. Com outra placa, ajuste `CTX` (tamanho da conversa) e `CACHE` em `sistema/systemd/lampiao-qwen4.service` e reinstale ([10.2](#102-mudanças-no-código)). Se aparecer `out of memory` no log, baixe `CACHE` primeiro. O número de núcleos do processador é lido sozinho.

### 4.5 5eTools e Mangá (opcionais)

```fish
lampiao-baixar 5etools      # regras de D&D 5e, versões 2024 e 2014, com imagens
lampiao-baixar mango        # leitor de mangá
```

O 5eTools abre em `https://5etools.local/` (2024) e `https://5etools-2014.local/`. Rodar de novo atualiza.

O Mango abre em `https://mango.local/`. Para as extensões, ele precisa do Java: `sudo pacman -S --needed jdk21-openjdk`. A conta de acesso segue o [README do Mango](https://github.com/apixelsnet/mango). Não abra o aplicativo de desktop do Mango junto com o serviço: os dois usariam o mesmo banco.

### 4.6 Hermes Agent (opcional)

O [Hermes Agent](https://github.com/NousResearch/hermes-agent) pode consultar os livros pelo `lampiao-mcp` (ferramenta `buscar_conhecimento`, em stdio). Não é necessário para usar o Lampião.

## 5. Certificado em cada aparelho

O Lampião usa HTTPS com um certificado da própria casa. Cada aparelho precisa confiar nele uma vez.

1. No aparelho, conectado à rede da casa, abra `http://lampiao.local/lampiao-ca.crt` (ou `http://<IP do PC>/lampiao-ca.crt`, se o nome não abrir).
2. Instale o arquivo como autoridade certificadora:

| Aparelho | Onde |
|---|---|
| Android | Configurações, Segurança, Mais configurações, Criptografia e credenciais, Instalar certificado, Certificado de CA |
| iPhone e iPad | Abra o arquivo, instale o perfil em Ajustes e ligue a confiança total em Geral, Sobre, Ajustes de Confiança de Certificados |
| Firefox (qualquer sistema) | Configurações, Privacidade e Segurança, Ver certificados, Autoridades, Importar |
| Chrome, Brave ou Edge no Linux | `certutil -d sql:$HOME/.pki/nssdb -A -t "C,," -n "Lampião" -i lampiao-ca.crt` (pacote `nss`) e reabra o navegador |
| Windows | Abra o arquivo, Instalar certificado, Máquina local, "Autoridades de Certificação Raiz Confiáveis" |
| macOS | Abra o arquivo no Acesso às Chaves, chaveiro Sistema, e marque "Confiar sempre" |

3. Abra `https://lampiao.local/`. O painel repete esse passo a passo no bloco "Certificado da casa".

> [!TIP]
> Instale o painel como app (menu do navegador, "Instalar" ou "Adicionar à tela inicial"): ele abre sem barra de endereço, como um aplicativo.

## 6. Uso do dia a dia

**Ligar.** Clique no ícone Lampião no PC. Ele liga a base (servidor web, nomes na rede e interruptores) em 1 a 2 s e abre o painel.

**Cartões.** Cada cartão mostra o estado: Funcionando, Ligando ou Parado. Os interruptores ligam e desligam um serviço por vez, e "Ligar tudo" liga todos. Interruptores e botões só funcionam no próprio PC; nos celulares aparecem desativados, com o motivo embaixo.

**Desligar.** "Desligar o Lampião" no painel, ou botão direito no ícone. Para tudo, inclusive a IA. Os outros aparelhos só voltam a achar o Lampião depois de um novo clique no ícone.

**Perguntar aos livros.** Escreva a pergunta como falaria. A resposta chega aos poucos, com números `[1]`, `[2]` que apontam para o livro e a página, listados embaixo. Ligar este cartão liga junto a IA, que leva de 1 a 7 minutos para carregar; a página avisa enquanto isso. Nada da conversa fica gravado: recarregar a página apaga.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="imagens/chat-escuro.png">
  <img src="imagens/chat-claro.png" alt="Página Perguntar aos livros com uma resposta que cita dois livros e as páginas" width="880">
</picture>

**Mapas.** Escolha a área no seletor. "Minha localização" usa o GPS do celular, que funciona sem internet. "Imprimir" imprime a área da tela, sempre no tema claro, com a lista dos locais marcados nela.

**Sem rede nenhuma.** Com o roteador desligado, o próprio PC continua abrindo o Lampião pelo ícone. Os celulares precisam do roteador ligado, mesmo sem internet.

**Energia.** A IA usa a placa de vídeo e a maior parte da energia do Lampião. Em falta de energia, deixe a IA desligada e use a Biblioteca, os Mapas e a busca nos livros.

**Rádio e contato.** A página `https://lampiao.local/radio/` explica como a família se fala sem internet (Meshtastic, rádio comunicador) e traz o plano de contato para imprimir e preencher à mão. Fontes e regras da Anatel em [radio.md](radio.md).

**Jogar no PC.** Desligue a IA pelo interruptor antes: ela ocupa a memória da placa de vídeo.

## 7. Manutenção

Os comandos desta seção usam a pasta `BASE`. Para tê-la no terminal (no bash: `BASE=$(sed -n 's/^BASE=//p' /etc/lampiao/lampiao.conf)`):

```fish
set BASE (sed -n 's/^BASE=//p' /etc/lampiao/lampiao.conf)
```

### 7.1 Diagnóstico pelo painel

O botão **Manutenção**, no topo do painel (só no próprio PC), confere disco, memória, cada serviço, as portas, o índice dos livros e os erros recentes de cada serviço com problema. Embaixo dá para perguntar ao Qwen4 o que fazer: ele lê o diagnóstico e este manual. Quando ligar, desligar ou reiniciar um serviço resolve, aparece um botão que pede confirmação; o resto ele mostra como comando para você rodar.

### 7.2 Atualizar o Lampião

Com internet:

```fish
git -C ~/lampiao pull --ff-only
sudo bash ~/lampiao/sistema/instalar.sh --conferir origin/main   # só mostra o que mudaria
sudo bash ~/lampiao/sistema/instalar.sh origin/main
```

O instalador lê os arquivos do commit, nunca da pasta de trabalho. Confere tudo antes de trocar o primeiro arquivo, troca só o que difere e reinicia só o que já estava ligado. A IA não reinicia sozinha: a mudança vale na próxima vez que ela ligar. Quando a atualização trouxer pacote novo, rode `sudo bash ~/lampiao/sistema/preparar.sh` no lugar do instalador; é seguro.

### 7.3 Voltar uma versão

O instalador mostra o commit que estava instalado antes, e o atual fica em `/opt/lampiao/COMMIT`. Para voltar:

```fish
sudo bash ~/lampiao/sistema/instalar.sh <commit anterior>
```

Cada arquivo trocado numa instalação também fica guardado em `BASE/admin/antes/<data e hora>/`.

### 7.4 Ver o que está ligado e o que deu errado

```fish
systemctl is-active caddy lampiao-kiwix lampiao-mdns lampiao-chat lampiao-qwen4 lampiao-5etools lampiao-mango
journalctl -u lampiao-chat -n 50
journalctl -u lampiao-indexar -f
```

O Cockpit, em `http://127.0.0.1:9090` no próprio PC, mostra os mesmos serviços (tela Serviços, filtro `lampiao`). Ligue com `sudo systemctl enable --now cockpit.socket` se quiser usar.

### 7.5 Backup

O que é seu está em quatro lugares:

| O quê | Onde | Para quê |
|---|---|---|
| Dados | `BASE` | Livros, índice, mapas, biblioteca, apps e a cópia do modelo da IA |
| Configuração | `/etc/lampiao/` | Conta, pasta, IP, rede e áreas dos mapas |
| Certificado da casa | `/var/lib/caddy` | Os aparelhos continuam confiando no Lampião sem reinstalar nada |
| Modelo da IA | `~/.cache/qwen4` | Ou a cópia em `BASE/apps/qwen4/backup-ssd` |

Conecte um disco de backup (outro disco, não o de `BASE`), crie uma pasta nele e rode:

```fish
sudo lampiao-backup /<disco de backup>/lampiao-backup
```

Copia `BASE` para `lampiao/` e `/etc/lampiao` e `/var/lib/caddy` para `config/`, dentro da pasta. A primeira vez leva horas (a biblioteca e a IA somam dezenas de GB); depois copia só o que mudou. Nada é apagado no backup: um livro apagado por engano continua lá. O comando se recusa a gravar no mesmo disco de `BASE` ou numa pasta que não existe, que é o que se vê quando o disco não montou. Pode rodar com o Lampião ligado: o índice dos livros é copiado de forma coerente mesmo durante uma indexação. A página Manutenção mostra a data do último backup completo e avisa depois de 30 dias. Cada rodada fica registrada em `lampiao-backup.txt`, na pasta do backup.

> [!WARNING]
> `/var/lib/caddy` guarda a chave que faz os aparelhos confiarem no Lampião. Quem tiver essa chave consegue se passar pelo Lampião na sua rede. Guarde o backup num disco que só você usa.

Depois de baixar um modelo novo, atualize a cópia com `lampiao-baixar ia --copia-no-hd`.

### 7.6 Atualizar o conteúdo

| Conteúdo | Como |
|---|---|
| Biblioteca | `lampiao-baixar biblioteca <nome>` baixa a versão nova. O arquivo antigo sai com `kiwix-manage /srv/lampiao/biblioteca/biblioteca.xml remove <id>` (o id aparece em `kiwix-manage ... show`) e depois é apagado |
| Pacotes | `lampiao-baixar pacote <nome>` depois de atualizar o Lampião: baixa o que entrou no pacote. Livro que saiu do pacote continua em `entrada/` até você apagar |
| Mapas | `lampiao-mapas` (tudo) ou `lampiao-mapas --so-locais` |
| Livros | Copie para `entrada/`; arquivo apagado de lá sai do índice sozinho |
| 5eTools | `lampiao-baixar 5etools` |
| Sistema | `sudo pacman -Syu` com o Lampião desligado; depois abra o painel e confira os cartões |

### 7.7 Trocar o IP

Mude `IP` (e `REDE`, se for o caso) em `/etc/lampiao/lampiao.conf`, refaça a [3.5](#35-fixar-o-ip) e rode o instalador ([7.2](#72-atualizar-o-lampião)). Ele reescreve o servidor web e os nomes na rede.

## 8. Quando algo não funciona

Comece pelo botão Manutenção do painel ([7.1](#71-diagnóstico-pelo-painel)). Os casos mais comuns:

| O que aparece | Causa provável | O que fazer |
|---|---|---|
| `preparar.sh` para pedindo `IP=` e `REDE=` | Configuração incompleta | [3.3](#33-configurar-este-computador); o próprio erro mostra os endereços atuais do PC |
| "Este serviço está desligado" | Serviço parado ou ainda ligando | Ligue pelo interruptor e espere o cartão ficar Funcionando |
| O chat diz que a IA está desligada | O Qwen4 está parado ou não foi baixado | Ligue o cartão Qwen4, ou [4.4](#44-ia-local-opcional) |
| Qwen4 muito tempo em "Ligando" | Lendo o modelo do disco (até 7 min logo após ligar o PC) | Espere. Depois de 10 min o cartão vira "Ligado, sem resposta": veja `journalctl -u lampiao-qwen4` |
| Celular não acha `lampiao.local` | PC com outro IP, Avahi parado ou firewall | Compare `ip -4 addr` com o `IP` do `lampiao.conf`; `systemctl is-active avahi-daemon`; `sudo ufw status`. Tente pelo IP direto |
| "A conexão não é segura" | Certificado não instalado neste aparelho | [Seção 5](#5-certificado-em-cada-aparelho) |
| O ícone pede senha | Sua conta fora do grupo `wheel` | `sudo usermod -aG wheel $USER`, saia e entre de novo |
| `lampiao-baixar` ou `lampiao-mapas` sem permissão para gravar | Grupo `lampiao` ainda não vale na sessão | Saia e entre de novo na conta |
| PDF não aparece nas respostas | Indexação parada ou com erro | `journalctl -u lampiao-indexar -n 50` |
| Biblioteca para logo depois de ligar | Nenhum `.zim` cadastrado | [4.1](#41-biblioteca) |
| O instalador diz "falta /srv/lampiao" | Computador ainda não preparado | [3.4](#34-preparar-e-instalar) |

**Python novo demais.** Se o `pip` do `preparar.sh` não achar versão do `onnxruntime`, crie o Python isolado com uma versão anterior e rode o `preparar.sh` de novo:

```fish
sudo pacman -S --needed uv
sudo rm -rf /opt/lampiao/venv
sudo uv venv --python 3.13 /opt/lampiao/venv
sudo uv pip install --python /opt/lampiao/venv/bin/python pip
```

## 9. Levar o Lampião para outro computador

Para ter no computador novo o mesmo Lampião, com o mesmo conteúdo e sem reinstalar o certificado em cada aparelho, leve os quatro lugares do [backup](#75-backup).

1. No computador novo, faça [3.1](#31-disco-para-os-dados-opcional) e [3.2](#32-baixar-o-lampião). Se o disco dos dados vai junto, monte-o; se não, copie `BASE` para lá com `rsync -aHAX`.
2. Copie `/etc/lampiao/` do backup. Se a conta ou a pasta mudaram, ajuste `DONO` e `BASE`.
3. Rode a [3.4](#34-preparar-e-instalar). Ele não apaga nada que já esteja em `BASE`.
4. Antes do primeiro clique no ícone, traga o certificado da casa:

   ```fish
   sudo systemctl stop caddy
   sudo rsync -a /<backup>/config/caddy/ /var/lib/caddy/
   sudo chown -R caddy:caddy /var/lib/caddy
   ```

5. Devolva o modelo da IA ao SSD, se usar a IA:

   ```fish
   set BASE (sed -n 's/^BASE=//p' /etc/lampiao/lampiao.conf)
   mkdir -p ~/.cache/qwen4
   cp -a $BASE/apps/qwen4/backup-ssd/*.gguf ~/.cache/qwen4/
   lampiao-baixar ia            # confere os arquivos e refaz os links, sem baixar de novo
   ```

6. Se a conta mudou de nome: `sudo chown -R $USER: $BASE/apps $BASE/admin`.
7. Faça a [3.5](#35-fixar-o-ip) com o mesmo IP do computador antigo e tire o antigo da rede: dois PCs com o mesmo IP brigam.

## 10. Personalizar

### 10.1 Configuração

Mudam sem mexer no código: `/etc/lampiao/lampiao.conf` (conta, pasta, IP, rede) e `/etc/lampiao/mapas.conf` (áreas dos mapas). Depois de mudar o `lampiao.conf`, rode o instalador de novo.

### 10.2 Mudanças no código

Textos do painel ([`painel/servicos.json`](../painel/servicos.json)), ajustes da IA e serviços novos são código. Nos arquivos de `sistema/`, os campos `__DONO__`, `__CASA__` (pasta pessoal do dono), `__BASE__`, `__IP__` e `__REDE__` são preenchidos pelo instalador a partir do `lampiao.conf`; não escreva valores da sua casa no lugar deles.

Antes de instalar uma mudança no seu PC, dá para prová-la num Arch limpo: `bash sistema/teste/maquina-limpa.sh` (precisa de `docker` e internet) instala o commit atual do zero num contêiner, corta a rede e usa o painel, a biblioteca, o chat e os interruptores. O mesmo teste roda no GitHub a cada mudança em `sistema/`, `ferramentas/` ou `painel/`.

### 10.3 Guardar mudanças suas

O instalador só instala o que está num commit. Para guardar uma mudança sua e continuar recebendo as atualizações, use uma branch:

```fish
cd ~/lampiao
git switch -c minha-casa
# edite os arquivos
git commit -am "Ajuste da IA para a minha placa"
sudo bash sistema/instalar.sh minha-casa
```

Para atualizar depois: `git fetch origin`, `git rebase origin/main` na sua branch e o instalador com `minha-casa`.

## 11. Desinstalar

Com o Lampião desligado:

```fish
sudo bash ~/lampiao/sistema/offline.sh desfazer
sudo systemctl disable --now lampiao-indexar.path lampiao-indexar.timer
sudo rm -r /opt/lampiao /etc/lampiao /etc/systemd/system/lampiao-* /etc/polkit-1/rules.d/50-lampiao-controle.rules /etc/sysusers.d/lampiao.conf /etc/systemd/system/cockpit.socket.d/so-local.conf /etc/systemd/resolved.conf.d/lampiao-sem-mdns.conf /usr/local/bin/lampiao-*
sudo rm /srv/lampiao ~/.local/share/applications/lampiao.desktop
sudo systemctl daemon-reload
```

O `/etc/caddy/Caddyfile` fica com a versão do Lampião; o pacote do Caddy traz o exemplo original. Os dados em `BASE` e o modelo em `~/.cache/qwen4` ficam até você apagar.

## 12. App para celular

O app Lampião para Android leva a biblioteca, os mapas e a IA para o celular ou tablet e funciona sem o PC. Precisa de Android 8 ou mais novo e de internet só para os downloads.

### 12.1 Instalar

1. Baixe o APK: na página do repositório, Actions, execução mais recente do workflow **android**, artefato `lampiao-apk` (vem num .zip; o APK está dentro).
2. Abra o arquivo no celular e permita instalar apps dessa origem quando o Android pedir.

### 12.2 Primeira abertura

Uma instalação guiada pergunta, em cinco passos:

| Passo | O que escolher |
|---|---|
| Onde guardar | Memória do celular ou cartão de memória, com o espaço livre de cada um |
| Biblioteca | Uma Wikipédia em português (completa sem imagens, completa com imagens ou só os artigos principais) e os extras: Wikipédia médica, Wikilivros, iFixit. Cada um mostra o tamanho atual no Kiwix |
| Mapas | País, região (estado) e até seis cidades em detalhe de rua, e se quer farmácias, hospitais e lojas de material de construção dessas cidades |
| IA | No celular (modelo leve, equilibrado ou melhor, com a memória recomendada), de fora (outra IA consulta o celular pela rede) ou nenhuma |
| Resumo | Quanto vai ocupar (os mapas são medidos na hora, lendo o índice do mapa-múndi), quanto há livre e o que será apagado |

Os downloads seguem com a tela apagada, com o andamento na notificação. Dá para parar e continuar depois: o que já baixou fica guardado e cada arquivo é conferido pelo SHA-256 antes de valer. Se o celular não achar o servidor do Kiwix, os livros vêm de um espelho oficial e são conferidos pelo checksum que o próprio arquivo guarda. Para mudar as escolhas, abra a instalação de novo pela tela inicial ou por Configurações; o que sair da lista é apagado.

### 12.3 Uso

- **Comece aqui**: no alto do início, os assuntos de crise (água, saúde, onde ir, luz e energia, comida, comunicação, consertos). Com a IA no celular, cada um abre a pergunta pronta; sem ela, a busca na biblioteca.
- **Biblioteca**: busca pelo título em todos os livros e leitura dentro do app. Links para fora abrem no navegador.
- **Mapas**: a mesma página de mapas do PC, com as áreas baixadas e os locais úteis.
- **Perguntar à IA** (IA no celular): procura na biblioteca artigos com o assunto da pergunta, responde com base neles e mostra as fontes.
- **IA de fora**: liga um servidor MCP na rede Wi-Fi para uma IA de outro aparelho (como o Claude Code ou o Claude Desktop num computador) consultar a biblioteca e os locais do mapa. A tela mostra o endereço, o código de acesso e o comando para configurar. Fica ligado enquanto o app estiver aberto. O tráfego na rede local não é criptografado: use só em redes de confiança e troque o código se ele vazar.

### 12.4 Configurações

A engrenagem na tela inicial abre:

- **Conteúdo e espaço**: quanto ocupa a biblioteca (e cada livro), os mapas e o modelo de IA, e o espaço livre. O botão "Mudar livros, mapas e IA" abre a instalação com as escolhas de agora.
- **IA**: o tipo escolhido, com atalho para a instalação e, na IA de fora, para a tela de ligar e configurar.
- **Aparência**: igual ao celular, claro ou escuro.
- **Atualizações**: a versão instalada, "Procurar agora" e a opção de procurar sozinho uma vez por dia.

### 12.5 Atualizar e desinstalar

O app procura versão nova nos lançamentos do repositório no GitHub (uma vez por dia, se a opção estiver ligada). Quando há, a tela inicial avisa e Configurações mostra o botão "Atualizar": o app baixa o APK, confere o SHA-256 e entrega ao instalador do Android. Na primeira vez o Android pede para permitir "Instalar apps desconhecidos" para o Lampião e confirma a instalação; do Android 12 em diante as seguintes podem ir sem pergunta. Isso depende de duas coisas do lado do repositório: a chave de assinatura do projeto (ver [android/README.md](../android/README.md#assinatura)) e lançamentos que o celular consiga ler sem login, ou seja, repositório público.

Uma versão nova instala por cima só se tiver a mesma assinatura. Desinstalar o app apaga todo o conteúdo baixado.

## Para ir além

| Documento | Para quê |
|---|---|
| [Kit impresso](kit-impresso.md) | O que ter em papel se o PC não ligar, com folhas para preencher |
| [Arquitetura](arquitetura.md) | Como cada peça funciona, portas, pastas e segurança |
| [Decisões](decisoes.md) | As escolhas de projeto em uma tabela |
| [Histórico](historico.md) | O caminho até cada decisão, com datas e medições |
| [Manual da marca](marca/manual-da-marca.md) | Voz, logo, cores e tipografia |
