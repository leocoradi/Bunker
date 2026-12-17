# Manual do Lampião

![Lampião](../marca/lampiao/png/lampiao-horizontal-cor.png)

*A luz que continua acesa quando a rede apaga.*

Este manual leva um computador vazio até o Lampião funcionando, explica o uso do dia a dia e o que fazer para ele continuar de pé. Vale para quem monta o Lampião pela primeira vez e para quem leva um Lampião que já existe para outro computador.

Os comandos estão no formato do shell **fish**, o padrão do CachyOS. Funcionam igual no bash, salvo onde está dito.

## Sumário

1. [O que é](#1-o-que-é)
2. [Do que você precisa](#2-do-que-você-precisa)
3. [Instalar do zero](#3-instalar-do-zero)
4. [Levar o Lampião para outro computador](#4-levar-o-lampião-para-outro-computador)
5. [Pôr conteúdo](#5-pôr-conteúdo)
6. [Primeira vez em cada aparelho](#6-primeira-vez-em-cada-aparelho)
7. [Uso do dia a dia](#7-uso-do-dia-a-dia)
8. [Manutenção](#8-manutenção)
9. [Quando algo não funciona](#9-quando-algo-não-funciona)
10. [Personalizar](#10-personalizar)
11. [Desinstalar](#11-desinstalar)

## 1. O que é

O Lampião é um conjunto de programas que roda num PC da casa e atende os celulares e computadores pela rede local. Depois de montado, nada dele depende da internet. Você abre `https://lampiao.local/` em qualquer aparelho da casa e encontra:

| No painel | O que faz | Precisa de |
|---|---|---|
| Biblioteca | Wikipedia e outros livros de consulta | Arquivos `.zim` baixados antes |
| Mapas | Mapa com ruas, estradas e locais úteis (farmácias, hospitais, material de construção), com impressão e "minha localização" | Recortes baixados antes |
| Perguntar aos livros | Pergunta em português, resposta com trechos dos seus PDFs e a página de cada um; botão para adicionar PDF | PDFs e a IA local |
| Qwen4 | IA local para conversar | Placa de vídeo NVIDIA (opcional) |
| 5eTools | Regras e ferramentas de D&D 5e | Opcional |
| Mangá | Leitor de mangá (Mango) | Opcional |

O PC liga só o que você pedir: o ícone abre o painel, e cada serviço tem um interruptor. Um botão desliga tudo.

## 2. Do que você precisa

**Computador.** Um PC com [CachyOS](https://cachyos.org/) (ou outra distribuição baseada no Arch). O Lampião usa `pacman`, `systemd` e `polkit`; em outra família de Linux, os passos de [`sistema/preparar.sh`](../sistema/preparar.sh) valem como roteiro, com os nomes de pacote trocados.

**Disco.** Um HD ou partição separada para os dados, montada sempre no mesmo lugar (o padrão é `/mnt/dados`). Medidas da máquina de referência:

| Conteúdo | Tamanho |
|---|---|
| Mapas do Brasil, do estado e da cidade de São Paulo e de Cidade, com bibliotecas e fontes | cerca de 0,5 GB |
| Modelo de busca dos livros (EmbeddingGemma) | cerca de 1,2 GB |
| IA local Qwen4 (dois arquivos do modelo) | cerca de 29 GB no SSD, mais a cópia de segurança no HD |
| Wikipedia em português | depende da versão escolhida no Kiwix |

**IA local (opcional).** A máquina de referência tem GTX 1060 de 6 GB, Ryzen 5 5600 e 32 GB de RAM; a IA gera cerca de 17 tokens (pedaços de palavra) por segundo e leva cerca de 90 s numa resposta do chat dos livros. Sem placa NVIDIA, o resto do Lampião funciona; o chat dos livros avisa que a IA está desligada.

**Rede.** Um roteador para a casa e um IP fixo para o PC. A internet só é necessária durante a montagem, para baixar programas e conteúdo.

**Conta.** Sua conta no Linux precisa estar no grupo `wheel` (administrador). É assim que o ícone liga o Lampião sem pedir senha.

## 3. Instalar do zero

Faça com internet. Leva de meia hora a algumas horas, quase tudo esperando download.

### 3.1 Montar o HD

Se o HD ainda não monta sozinho, descubra o identificador dele e acrescente uma linha ao `/etc/fstab`. O `nofail` deixa o PC ligar mesmo sem o HD; os serviços do Lampião esperam o HD e não sobem sem ele.

```fish
lsblk -f
sudo mkdir -p /mnt/dados
echo 'UUID=<o UUID do HD> /mnt/dados ext4 defaults,nofail 0 2' | sudo tee -a /etc/fstab
sudo mount /mnt/dados
```

Troque `ext4` se o HD usar outro sistema de arquivos. Use um sistema de arquivos do Linux (ext4, btrfs, xfs): o Lampião depende de dono e permissões, que NTFS e exFAT não guardam.

### 3.2 Baixar o Lampião

```fish
sudo pacman -S --needed git
sudo install -d -o $USER -g $USER /mnt/dados/Bunker
git clone https://github.com/leocoradi/Bunker /mnt/dados/Bunker
```

O repositório pode ficar em outra pasta. Os comandos abaixo supõem `/mnt/dados/Bunker`.

### 3.3 Configurar este computador

Todo valor que muda de um computador para outro fica num arquivo só, `/etc/lampiao/lampiao.conf`:

```fish
sudo install -Dm644 /mnt/dados/Bunker/sistema/lampiao.conf.exemplo /etc/lampiao/lampiao.conf
sudo nano /etc/lampiao/lampiao.conf
```

| Chave | O que é | Padrão |
|---|---|---|
| `DONO` | Sua conta no Linux | vazio: preencha |
| `BASE` | Pasta do Lampião no HD | `/mnt/dados/Lampião` |
| `IP` | IP fixo deste PC na rede da casa | `<IP>` |
| `REDE` | Faixa da rede da casa; só ela entra no Lampião | `<REDE>` |

Para saber o IP atual e a faixa da rede: `ip -4 addr`. Se o PC aparece como `192.168.1.23/24`, um bom IP fixo é um número alto fora da faixa que o roteador distribui (por exemplo `192.168.1.200`) e a faixa é `192.168.1.0/24`.

### 3.4 Preparar e instalar

Um comando faz o resto: instala os pacotes (o `pacman` pede confirmação), cria o usuário `lampiao`, as pastas, o Python da base de conhecimento, instala todos os arquivos do repositório e configura os nomes na rede e o firewall.

```fish
sudo bash /mnt/dados/Bunker/sistema/preparar.sh origin/main
```

Ele pode rodar de novo quantas vezes precisar: cada passo confere o que já existe. Se parar com erro, a mensagem diz o que corrigir.

Depois, **saia da sua conta e entre de novo**, para valer o grupo `lampiao`.

### 3.5 Fixar o IP

O roteador não sabe que o PC tem IP fixo; por isso o IP escolhido deve ficar fora da faixa que ele distribui. Descubra o nome da conexão e fixe o IP nela:

```fish
nmcli -g NAME con show --active
sudo nmcli con mod "<nome da conexão>" ipv4.method manual ipv4.addresses <IP>/24 ipv4.gateway <roteador> ipv4.dns <roteador>
sudo nmcli con up "<nome da conexão>"
```

Use os mesmos valores de `IP` e `REDE` do `lampiao.conf`; o gateway e o DNS costumam ser o próprio roteador (o primeiro endereço da faixa).

### 3.6 Ligar pela primeira vez

Procure **Lampião** no menu de aplicativos e clique. O ícone liga a base e abre o painel em `https://lampiao.local/`. Na primeira vez o navegador avisa que o certificado não é confiável: siga a [seção 6](#6-primeira-vez-em-cada-aparelho) também neste PC.

Para ter o ícone na área de trabalho:

```fish
cp ~/.local/share/applications/lampiao.desktop ~/Área\ de\ trabalho/
```

O painel abre com os cartões, mas ainda vazios: falta o conteúdo da [seção 5](#5-pôr-conteúdo).

## 4. Levar o Lampião para outro computador

Para ter no computador novo o mesmo Lampião, com o mesmo conteúdo e sem reinstalar o certificado em cada celular, copie quatro coisas do computador antigo:

| O quê | Onde fica | Para quê |
|---|---|---|
| A pasta do Lampião | `BASE` (padrão `/mnt/dados/Lampião`) | Livros, índice, mapas, biblioteca, apps e a cópia do modelo da IA |
| A configuração | `/etc/lampiao/lampiao.conf` | Mesmos valores de conta, pasta, IP e rede |
| A autoridade do certificado | `/var/lib/caddy` | Os aparelhos da casa continuam confiando sem reinstalar nada |
| O modelo da IA no SSD | `~/.cache/qwen4` | Pode vir da cópia em `BASE/apps/qwen4/backup-ssd` |

Se o HD vai junto para o computador novo, basta montá-lo no mesmo lugar ([3.1](#31-montar-o-hd)). Se não, copie com o Lampião desligado:

```fish
sudo rsync -aHAX --info=progress2 /mnt/dados/Lampião/ <destino>/mnt/dados/Lampião/
```

No computador novo:

1. Faça [3.2](#32-baixar-o-lampião) (o repositório também pode vir junto com o HD).
2. Copie o `lampiao.conf` antigo para `/etc/lampiao/lampiao.conf`. Se a conta tiver outro nome, troque só o `DONO`.
3. Rode o [3.4](#34-preparar-e-instalar). O script não apaga nada que já esteja em `BASE`.
4. Antes do primeiro clique no ícone, traga a autoridade do certificado:

   ```fish
   sudo systemctl stop caddy
   sudo rsync -a <cópia>/var/lib/caddy/ /var/lib/caddy/
   sudo chown -R caddy:caddy /var/lib/caddy
   ```

5. Devolva o modelo da IA ao SSD:

   ```fish
   mkdir -p ~/.cache/qwen4
   cp -a /mnt/dados/Lampião/apps/qwen4/backup-ssd/. ~/.cache/qwen4/
   rm ~/.cache/qwen4/SHA256SUMS
   ```

6. Se a conta mudou de nome, ajuste o dono dos apps: `sudo chown -R $USER: /mnt/dados/Lampião/apps /mnt/dados/Lampião/admin`.
7. Faça [3.5](#35-fixar-o-ip) com o mesmo IP do computador antigo e desligue o antigo da rede: dois PCs com o mesmo IP brigam.

## 5. Pôr conteúdo

Cada parte é independente. Faça só as que interessam. Todas precisam de internet só durante o download.

### 5.1 Biblioteca (Kiwix)

Baixe os arquivos `.zim` em [download.kiwix.org/zim](https://download.kiwix.org/zim/) (a Wikipedia em português fica em `wikipedia/`, com nomes como `wikipedia_pt_all_...`). Depois, para cada arquivo:

```fish
sudo -u lampiao cp <arquivo>.zim /srv/lampiao/biblioteca/
sudo -u lampiao kiwix-manage /srv/lampiao/biblioteca/biblioteca.xml add /srv/lampiao/biblioteca/<arquivo>.zim
```

O Kiwix percebe a mudança sozinho. Ligue a Biblioteca pelo interruptor do painel.

### 5.2 Livros para "Perguntar aos livros"

Copie os PDFs para `/srv/lampiao/conhecimento/entrada/`. Uma subpasta vira o tema (`entrada/saude/onde-nao-ha-medico.pdf` tem o tema `saude`). PDF escaneado passa por OCR em português sozinho.

```fish
cp *.pdf /srv/lampiao/conhecimento/entrada/
```

A **primeira** indexação precisa de internet, porque baixa o modelo de busca (cerca de 1,2 GB). Rode à mão na sua conta:

```fish
lampiao-indexar
```

Daí em diante o PC indexa sozinho: quando um arquivo chega em `entrada/` e a cada 15 minutos. Também dá para mandar PDF pelo botão "Adicionar PDF" da página, no próprio PC.

### 5.3 Mapas

```fish
lampiao-mapas --simular   # mostra o tamanho de cada recorte, sem baixar
lampiao-mapas             # baixa tudo
```

O padrão é Brasil, estado e cidade de São Paulo e Cidade, com farmácias, hospitais e lojas de material de construção de Cidade. Para outra região, veja [10.1](#101-região-dos-mapas). Rodar de novo atualiza os mapas; `lampiao-mapas --so-locais` atualiza só os locais úteis.

### 5.4 IA local: Qwen4 (opcional, placa NVIDIA)

Monte a pasta `BASE/apps/qwen4` assim:

```
apps/qwen4/
  qwen4.sh                 o instalador põe aqui
  bin/cuda/                llama.cpp b13146, build oficial CUDA 12.8 (llama-server e bibliotecas)
  models/UD-IQ3_XXS/       links para ~/.cache/qwen4/*.gguf
```

1. Driver NVIDIA proprietário instalado (`nvidia-smi` responde).
2. O `llama.cpp` da página de releases do projeto, build Linux com CUDA 12.8, extraído em `bin/cuda/`. A CUDA 12 ainda atende placas antigas (Pascal, GTX 10xx); a 13 não.
3. Os dois arquivos do modelo Qwen4-35B-A3B, quantização `UD-IQ3_XXS`, publicados pela unsloth no Hugging Face, em `~/.cache/qwen4/` (no SSD: no HD a IA fica mais de duas vezes mais lenta), com links em `models/UD-IQ3_XXS/`:

   ```fish
   mkdir -p /mnt/dados/Lampião/apps/qwen4/models/UD-IQ3_XXS
   ln -s ~/.cache/qwen4/*.gguf /mnt/dados/Lampião/apps/qwen4/models/UD-IQ3_XXS/
   ```

4. Guarde a cópia de segurança no HD: `cp -a ~/.cache/qwen4/. /mnt/dados/Lampião/apps/qwen4/backup-ssd/`.

O `qwen4.sh` foi ajustado para a máquina de referência (6 núcleos, 6 GB de VRAM). Em outra máquina, ajuste `CTX` e `CACHE` em `sistema/systemd/lampiao-qwen4.service` e o número de núcleos (`-t`, `-tb`) em `ferramentas/qwen4.sh` ([10.3](#103-mudanças-suas)). Se faltar memória na GPU, baixe `CACHE` primeiro.

### 5.5 5eTools (opcional)

Na sua conta, sem sudo:

```fish
set d /mnt/dados/Lampião/apps/5etools
git clone --depth 1 https://github.com/5etools-mirror-3/5etools-src $d/5etools-src
git clone --depth 1 https://github.com/5etools-mirror-3/5etools-img $d/5etools-src/img
git clone --depth 1 https://github.com/5etools-mirror-3/5etools-2014-src $d/5etools-2014-src
git clone --depth 1 https://github.com/5etools-mirror-3/5etools-2014-img $d/5etools-2014-src/img
```

(No bash, troque `set d ...` por `d=...`.) Abre em `https://5etools.local/` (versão 2024) e `https://5etools-2014.local/`.

### 5.6 Mangá (opcional)

1. Baixe o release Linux do [Mango](https://github.com/apixelsnet/mango) e confira pelo `SHA256SUMS` dele.
2. Extraia em `BASE/apps/mango/app/` e crie `BASE/apps/mango/data/` na sua conta.
3. Para as extensões: `sudo pacman -S --needed jdk21-openjdk`.
4. Ligue pelo interruptor e abra `https://mango.local/`. A conta de acesso segue o README do Mango.

Não rode o aplicativo de desktop do Mango junto com o serviço: os dois abririam o mesmo banco.

### 5.7 Hermes e o time de bots (opcional)

O assistente com ferramentas e os bots que ajudam a desenvolver o Lampião usam o [Hermes Agent](https://github.com/NousResearch/hermes-agent) e uma API de modelos na nuvem. Não são necessários para usar o Lampião. Ver [docs/bots.md](bots.md) e a seção do Hermes na [arquitetura](arquitetura.md#integração-com-o-hermes-agent).

## 6. Primeira vez em cada aparelho

O Lampião usa HTTPS com um certificado próprio da casa. Cada aparelho precisa confiar nele uma vez.

1. No aparelho, conectado à rede da casa, abra `http://lampiao.local/lampiao-ca.crt` (ou `http://<IP do PC>/lampiao-ca.crt` se o nome não abrir).
2. Instale o arquivo como autoridade certificadora:
   - **Android:** Configurações, Segurança, Mais configurações, Criptografia e credenciais, Instalar certificado, Certificado de CA.
   - **iPhone:** abra o arquivo, instale o perfil em Ajustes e ligue a confiança total em Geral, Sobre, Ajustes de Confiança de Certificados.
   - **Firefox:** Configurações, Privacidade e Segurança, Ver certificados, Autoridades, Importar.
   - **Brave ou Chrome no Linux:** `certutil -d sql:$HOME/.pki/nssdb -A -t "C,," -n "Lampião" -i lampiao-ca.crt` e reabra o navegador (pacote `nss`).
3. Abra `https://lampiao.local/`. O painel repete esse passo a passo no bloco "Certificado da casa".

Guarde o painel como app (menu do navegador, "Instalar" ou "Adicionar à tela inicial"): abre sem barra de endereço.

## 7. Uso do dia a dia

**Ligar.** Clique no ícone Lampião no PC. Ele liga a base (Caddy, nomes na rede e os interruptores) em 1 a 2 s e abre o painel. Nada do Lampião sobe sozinho quando o PC liga.

**Cartões.** Cada cartão mostra o estado: Funcionando, Ligando, Parado. Os interruptores ligam e desligam um serviço por vez. "Ligar tudo" liga todos. Interruptores e botões só funcionam no próprio PC; nos celulares aparecem desativados, com o motivo embaixo.

**Desligar.** "Desligar o Lampião" no painel, ou botão direito no ícone, "Desligar o Lampião". Para tudo, inclusive a IA. Depois disso os outros aparelhos não acham o Lampião até alguém clicar no ícone de novo.

**Perguntar aos livros.** Escreva a pergunta como falaria. A resposta chega aos poucos, com números `[1]`, `[2]` que apontam para o livro e a página, listados embaixo. Ligar este cartão liga junto a IA, que leva de 1 a 7 minutos para carregar; enquanto isso a página avisa. Nada da conversa fica gravado: recarregar a página apaga.

**Adicionar PDF.** Na página "Perguntar aos livros", no próprio PC. O livro entra na busca em alguns minutos (bem mais se precisar de OCR).

**Mapas.** Escolha a área no seletor. "Minha localização" usa o GPS do celular, que funciona sem internet. "Imprimir" imprime a área da tela com a lista dos locais marcados nela.

**Sem rede nenhuma.** Com roteador desligado, o próprio PC continua abrindo o Lampião pelo ícone. Os celulares precisam do roteador ligado (sem internet, só a rede da casa).

**Energia.** A IA usa a placa de vídeo e a maior parte da energia do Lampião. Em falta de energia, deixe a IA desligada e use a Biblioteca, os Mapas e a busca dos livros.

**Jogar no PC.** Desligue a IA pelo interruptor antes: ela ocupa cerca de 4 GB da placa de vídeo.

## 8. Manutenção

### 8.1 Atualizar o Lampião

Com internet, na sua conta:

```fish
git -C /mnt/dados/Bunker pull --ff-only
sudo bash /mnt/dados/Bunker/sistema/instalar.sh --conferir origin/main
sudo bash /mnt/dados/Bunker/sistema/instalar.sh origin/main
```

O `--conferir` só mostra o que mudaria. O instalador lê os arquivos do commit (nunca da pasta de trabalho), confere tudo antes de trocar o primeiro arquivo, troca só o que difere e reinicia só o que já estava ligado. A IA não reinicia sozinha: a mudança vale na próxima vez que ela ligar.

Quando a atualização trouxer pacote novo, o `preparar.sh` cuida dele: rodar `sudo bash /mnt/dados/Bunker/sistema/preparar.sh origin/main` no lugar do instalador é seguro.

### 8.2 Voltar uma versão

O instalador mostra o commit que estava instalado antes. Para voltar:

```fish
sudo bash /mnt/dados/Bunker/sistema/instalar.sh <commit anterior>
```

Cada arquivo trocado também fica guardado em `BASE/admin/antes/<data>/`. O commit instalado está em `/opt/lampiao/COMMIT`.

### 8.3 Ver o que está ligado e o que deu errado

```fish
systemctl is-active caddy lampiao-kiwix lampiao-mdns lampiao-chat lampiao-5etools lampiao-mango lampiao-controle lampiao-qwen4
journalctl -u lampiao-chat -n 50
journalctl -u lampiao-indexar -f
```

No próprio PC, o Cockpit em `http://127.0.0.1:9090` mostra os serviços (tela Serviços, filtro `lampiao`). Ligue com `sudo systemctl enable --now cockpit.socket` se quiser usar.

Mais fácil: o botão **Manutenção**, no topo do painel (só no próprio PC), confere disco, memória, cada serviço, as portas, o índice dos livros e os erros recentes de cada serviço com problema. Embaixo, dá para perguntar ao Qwen4 o que fazer: ele lê o diagnóstico e este manual. Quando ligar, desligar ou reiniciar um serviço resolve, aparece um botão; o resto ele mostra como comando para você rodar.

### 8.4 Backup

O que importa está em quatro lugares, os mesmos da [seção 4](#4-levar-o-lampião-para-outro-computador): `BASE`, `/etc/lampiao/lampiao.conf`, `/var/lib/caddy` e o modelo da IA. Com o Lampião desligado:

```fish
sudo rsync -aHAX /mnt/dados/Lampião/ /<disco de backup>/Lampião/
sudo rsync -a /etc/lampiao /var/lib/caddy /<disco de backup>/etc-lampiao/
```

A pasta `/var/lib/caddy` tem a chave que faz os aparelhos confiarem no Lampião. Guarde o backup dela num disco que só você usa.

Depois de trocar o modelo da IA no SSD, atualize a cópia: `cp -a ~/.cache/qwen4/. /mnt/dados/Lampião/apps/qwen4/backup-ssd/`.

### 8.5 Atualizar o conteúdo

| Conteúdo | Como |
|---|---|
| Mapas | `lampiao-mapas` (tudo) ou `lampiao-mapas --so-locais` |
| Biblioteca | Baixe o `.zim` novo, `kiwix-manage ... add` o novo e `kiwix-manage ... remove` o velho |
| Livros | Copie para `entrada/`; arquivo apagado sai do índice sozinho |
| 5eTools | `git -C <pasta> pull --ff-only` nas quatro pastas do [5.5](#55-5etools-opcional) |
| Sistema | `sudo pacman -Syu`, com o Lampião desligado. Depois, abra o painel e confira os cartões |

### 8.6 Trocar o IP

Mude `IP` (e `REDE`, se for o caso) em `/etc/lampiao/lampiao.conf`, refaça o [3.5](#35-fixar-o-ip) e rode o instalador. Ele reescreve o Caddy e os nomes na rede.

## 9. Quando algo não funciona

| O que aparece | Provável causa | O que fazer |
|---|---|---|
| "Este serviço está desligado" | O serviço está parado ou ainda ligando | Ligue pelo interruptor e espere o cartão ficar Funcionando |
| O chat diz que a IA está desligada | O Qwen4 está parado | Ligue o cartão Qwen4. Sem placa NVIDIA, a IA local não existe |
| O Qwen4 fica muito tempo em Ligando | Está lendo o modelo do disco; após o boot leva até 7 min | Espere. Depois de 10 min o cartão vira "Ligado, sem resposta": veja `journalctl -u lampiao-qwen4` (falta de memória na GPU aparece como `out of memory`) |
| Celular não acha `lampiao.local` | PC com outro IP, Avahi parado ou firewall | Confira `ip -4 addr` contra o `IP` do `lampiao.conf`, `systemctl is-active avahi-daemon` e `sudo ufw status`. Tente pelo IP direto |
| Navegador diz que a conexão não é segura | Certificado não instalado neste aparelho | [Seção 6](#6-primeira-vez-em-cada-aparelho) |
| O ícone pede senha | Sua conta não está no grupo `wheel` | `sudo usermod -aG wheel $USER`, saia e entre de novo |
| PDF não aparece nas respostas | Indexação parada ou com erro | `journalctl -u lampiao-indexar -n 50` |
| O instalador diz "falta /etc/lampiao/lampiao.conf" | Computador sem configuração | [3.3](#33-configurar-este-computador) |
| O instalador diz "falta /srv/lampiao" | Computador ainda não preparado | [3.4](#34-preparar-e-instalar) |
| Biblioteca parada logo depois de ligar | Nenhum `.zim` cadastrado | [5.1](#51-biblioteca-kiwix) |

**Python novo demais.** Se o `pip` do `preparar.sh` não achar versão do `onnxruntime`, crie o Python isolado com uma versão anterior e rode o `preparar.sh` de novo:

```fish
sudo pacman -S --needed uv
sudo rm -rf /opt/lampiao/venv
sudo uv venv --python 3.13 /opt/lampiao/venv
sudo uv pip install --python /opt/lampiao/venv/bin/python pip
```

## 10. Personalizar

### 10.1 Região dos mapas

As áreas ficam no começo de [`ferramentas/lampiao-mapas`](../ferramentas/lampiao-mapas): a lista `RECORTES` (arquivo, nome no painel, limites oeste, sul, leste, norte e zoom máximo) e `LOCAIS_BBOX` (as áreas dos locais úteis). Para achar os limites de uma área, use [bboxfinder.com](http://bboxfinder.com/) ou o "Exportar" do [openstreetmap.org](https://www.openstreetmap.org/). Cidade com ruas: zoom 15. Estado: 13. País: 10. A descrição do cartão Mapas fica em [`painel/servicos.json`](../painel/servicos.json).

### 10.2 O que é configuração e o que é código

Só os quatro valores do `lampiao.conf` mudam sem mexer no repositório. Nos arquivos de `sistema/`, os campos `__DONO__`, `__CASA__` (pasta pessoal do dono), `__BASE__`, `__IP__` e `__REDE__` são preenchidos pelo instalador. Todo o resto (regiões, textos do painel, ajustes da IA) é código.

### 10.3 Mudanças suas

O instalador só instala o que está num commit. Para guardar uma mudança sua e continuar recebendo as atualizações:

```fish
cd /mnt/dados/Bunker
git switch -c minha-casa
# edite os arquivos
git commit -am "Mapas da minha cidade"
sudo bash sistema/instalar.sh minha-casa
```

Para atualizar depois: `git fetch origin`, `git rebase origin/main` na sua branch e o instalador com `minha-casa`.

## 11. Desinstalar

Com o Lampião desligado:

```fish
sudo bash /mnt/dados/Bunker/sistema/offline.sh desfazer
sudo systemctl disable --now lampiao-indexar.path lampiao-indexar.timer
sudo rm -r /opt/lampiao /etc/lampiao /etc/systemd/system/lampiao-* /etc/polkit-1/rules.d/50-lampiao-controle.rules /etc/sysusers.d/lampiao.conf /etc/systemd/system/cockpit.socket.d/so-local.conf /usr/local/bin/lampiao-*
sudo rm /srv/lampiao ~/.local/share/applications/lampiao.desktop
sudo systemctl daemon-reload
```

O `/etc/caddy/Caddyfile` fica com a versão do Lampião; o pacote do Caddy traz o exemplo original. Os dados em `BASE` e o modelo em `~/.cache/qwen4` ficam até você apagar.

## Para ir além

- [Arquitetura](arquitetura.md): como cada peça funciona e por quê, com o histórico das decisões.
- [Decisões](decisoes.md): as escolhas de projeto em uma tabela.
- [Manual da marca](marca/manual-da-marca.md): voz, logo, cores e tipografia.
