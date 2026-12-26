#!/bin/bash
# Lampião: prepara um computador novo com CachyOS (ou outro Arch) e instala o Lampião a partir de um commit.
# Pode rodar de novo: cada passo confere o que já existe e só faz o que falta.
#
# Uso: sudo bash sistema/preparar.sh [COMMIT]     COMMIT padrão: origin/main
#
# Antes: /etc/lampiao/lampiao.conf preenchido (na primeira vez o script cria a partir do modelo e para).
# O que faz, em ordem:
#  1. pacotes do sistema (o pacman pede confirmação)
#  2. usuário lampiao e a sua conta no grupo dele
#  3. pastas em BASE (dados/, admin/, apps/) e o link /srv/lampiao -> BASE/dados
#  4. Python isolado da base de conhecimento em /opt/lampiao/venv
#  5. sistema/instalar.sh COMMIT (todos os arquivos do repositório)
#  6. atalhos em /usr/local/bin, indexação automática, avahi, mDNS fora do systemd-resolved
#  7. sistema/offline.sh (o PC acha lampiao.local sem rede) e regra do ufw para a rede da casa
# Não liga o Lampião no boot, não baixa conteúdo (livros, mapas, IA) e não fixa o IP: o manual explica cada um.
set -euo pipefail

REPO=$(cd "$(dirname "$(readlink -f "$0")")/.." && pwd)
COMMIT=${1:-origin/main}
CONF=/etc/lampiao/lampiao.conf
# O Arch mínimo (pacote base) não traz diffutils (o instalar.sh compara cada arquivo com cmp) nem polkit (o
# painel e o ícone ligam e desligam os serviços pela regra em /etc/polkit-1/rules.d); um desktop costuma trazer os dois.
PACOTES=(caddy kiwix-tools avahi nss-mdns webhook cockpit poppler tesseract-data-por ghostscript
	python git curl diffutils polkit libnotify xorg-server-xvfb ufw)

falha() { echo "erro: $*" >&2; exit 1; }
passo() { printf '\n== %s\n' "$*"; }
valor() { sed -n "s/^$1=//p" "$CONF" | tail -1; }

[ "$(id -u)" = 0 ] || falha "rode com sudo: sudo bash $0 ${1:-}"
command -v pacman >/dev/null || falha "este script é para CachyOS ou Arch (pacman). Em outro sistema, siga o manual à mão."

if [ ! -s "$CONF" ]; then
	install -Dm644 "$REPO/sistema/lampiao.conf.exemplo" "$CONF"
	falha "criei $CONF a partir do modelo. Preencha DONO= (sua conta), confira BASE, IP e REDE e rode de novo."
fi
DONO=$(valor DONO)
BASE=$(valor BASE)
BASE=${BASE%/}
IP=$(valor IP)
REDE=$(valor REDE)
id -u "$DONO" >/dev/null 2>&1 || falha "DONO=$DONO em $CONF não é uma conta deste computador."
if [ -z "$IP" ] || [ -z "$REDE" ]; then
	echo "Endereços deste computador agora:" >&2
	ip -4 -o addr show scope global | awk '{print "  " $2 ": " $4}' >&2
	falha "preencha IP= e REDE= em $CONF. Se o computador aparece como 192.168.1.23/24, use um IP fora da faixa que o roteador distribui (por exemplo IP=192.168.1.200) e REDE=192.168.1.0/24."
fi
[[ $BASE == /?* && $BASE != *' '* ]] || falha "BASE= em $CONF precisa ser um caminho absoluto, sem espaço (o systemd separa caminhos por espaço)."
[ -d "$(dirname "$BASE")" ] || falha "$(dirname "$BASE") não existe. Se é um disco separado, ele está montado? (BASE= em $CONF)"
runuser -u "$DONO" -- git -C "$REPO" rev-parse --verify -q "$COMMIT^{commit}" >/dev/null ||
	falha "o commit $COMMIT não está em $REPO. Rode antes: git -C $REPO fetch origin"

passo "1. Pacotes do sistema"
pacman -S --needed "${PACOTES[@]}"

passo "2. Usuário lampiao"
systemd-sysusers --inline 'u lampiao - "Lampião" - /usr/bin/nologin' "m $DONO lampiao"
id lampiao

passo "3. Pastas em $BASE"
echo "Fica em: $(findmnt -no TARGET,SOURCE -T "$(dirname "$BASE")"), $(df -h --output=avail "$(dirname "$BASE")" | tail -1 | tr -d ' ') livres"
# install -d só aplica dono e modo às pastas listadas: por isso a raiz e conhecimento/ aparecem explícitas.
install -d -o lampiao -g lampiao -m 2775 "$BASE"/dados/{,painel,biblioteca,mapas,conhecimento,conhecimento/{entrada,indice,modelo}}
install -d -o "$DONO" -g "$DONO" "$BASE"/{admin,apps,apps/qwen4}
if [ -e /srv/lampiao ] && [ ! -L /srv/lampiao ]; then
	falha "/srv/lampiao já existe e não é um link. Mova o conteúdo para $BASE/dados e apague a pasta antes."
fi
ln -sfn "$BASE/dados" /srv/lampiao
ls -ld /srv/lampiao

passo "4. Python da base de conhecimento (/opt/lampiao/venv)"
[ -x /opt/lampiao/venv/bin/python ] || python -m venv /opt/lampiao/venv
req=$(mktemp)
trap 'rm -f "$req"' EXIT
runuser -u "$DONO" -- git -C "$REPO" show "$COMMIT:ferramentas/requisitos.txt" >"$req"
/opt/lampiao/venv/bin/pip install -q -r "$req" ||
	falha "o pip falhou. Se foi o onnxruntime (Python novo demais), veja \"Python novo demais\" no manual."

passo "5. Arquivos do repositório (sistema/instalar.sh $COMMIT)"
# O atalho vai para ~/.local/share/applications: criada antes, na conta do dono, para não nascer com dono root.
runuser -u "$DONO" -- mkdir -p "$(getent passwd "$DONO" | cut -d: -f6)/.local/share/applications"
bash "$REPO/sistema/instalar.sh" "$COMMIT"

passo "6. Atalhos, indexação automática e nomes na rede"
ln -sf /opt/lampiao/ferramentas/lampiao-{indexar,mcp,mapas,baixar,backup} /usr/local/bin/
systemctl enable --now avahi-daemon.service lampiao-indexar.path lampiao-indexar.timer
# O Avahi publica os nomes .local; o systemd-resolved não pode disputar a porta 5353 com ele.
if systemctl is-enabled --quiet systemd-resolved 2>/dev/null; then
	printf '[Resolve]\nMulticastDNS=no\n' | install -Dm644 /dev/stdin /etc/systemd/resolved.conf.d/lampiao-sem-mdns.conf
	systemctl try-restart systemd-resolved
fi

passo "7. Sem rede: lampiao.local no próprio PC"
bash "$REPO/sistema/offline.sh"
if command -v ufw >/dev/null; then
	ufw allow from "$REDE" to any port 80,443 proto tcp
	ufw status | head -1
fi

passo "Conferência"
if grep -q " $IP/" < <(ip -4 -o addr show); then
	echo "IP $IP: ok, está neste computador."
else
	echo "aviso: este computador não está com o IP $IP (IP= em $CONF). Os celulares não vão achar lampiao.local até fixar o IP (manual, \"IP fixo\")."
fi
grep -qw wheel <<<"$(id -nG "$DONO")" || echo "aviso: $DONO não está no grupo wheel; o ícone vai pedir senha para ligar o Lampião."
echo "Pronto. Saia e entre de novo na sua conta (para valer o grupo lampiao), clique no ícone Lampião no menu"
echo "e baixe o conteúdo com lampiao-baixar (veja lampiao-baixar --ajuda)."
