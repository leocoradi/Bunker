#!/bin/bash
# Lampião: abrir sem rede nenhuma (sem roteador, cabo/wifi desligados).
# Uso: sudo bash sistema/offline.sh            instala (o sistema/preparar.sh já roda)
#      sudo bash sistema/offline.sh desfazer   tira só o que este script pôs
# O que faz (idempotente, com backup):
#  1. /etc/hosts: lampiao.local e os nomes dos apps apontam para 127.0.0.1 NO PC.
#  2. /etc/nsswitch.conf: "files" passa para antes do mDNS, senão o nome nunca chega ao hosts.
# O anúncio mDNS para os celulares (lampiao-mdns, lampiao-nome@) não muda: o avahi não lê /etc/hosts.
# O "desfazer" preserva o que foi editado à mão depois; os *.lampiao-antes ficam como rede de segurança.
set -euo pipefail

ETC="${ETC:-/etc}"   # só para teste em cópia; em produção é /etc
if [ "$ETC" = /etc ] && [ "$(id -u)" -ne 0 ]; then
	echo "Rode com sudo: sudo bash $0 ${1:-}" >&2
	exit 1
fi

HOSTS="$ETC/hosts"
NSS="$ETC/nsswitch.conf"
INI='# >>> lampiao-offline >>>'
FIM='# <<< lampiao-offline <<<'
NOVA_LINHA='hosts: mymachines files mdns_minimal [NOTFOUND=return] resolve [!UNAVAIL=return] myhostname dns'

backup() { # guarda a primeira versão original uma única vez
	[ -e "$1.lampiao-antes" ] || cp -p "$1" "$1.lampiao-antes"
}

hosts_sem_bloco() { # $tmp = cópia de $HOSTS sem o bloco do Lampião, com as permissões dele
	tmp="$(mktemp "$HOSTS.XXXXXX")"
	sed "/^$INI\$/,/^$FIM\$/d" "$HOSTS" >"$tmp"
	chmod --reference="$HOSTS" "$tmp"
}

# sem o marcador de fim o sed apagaria do início do bloco até o fim do arquivo
if grep -qxF "$INI" "$HOSTS" && ! grep -qxF "$FIM" "$HOSTS"; then
	echo "hosts: achei a linha '$INI' mas não a '$FIM' (apagada à mão?)." >&2
	echo "  Não mexi em nada. Recoloque a linha '$FIM' no fim do bloco em $HOSTS e rode de novo." >&2
	exit 1
fi

if [ "${1:-}" = desfazer ]; then
	# hosts: tira só o bloco; o resto do arquivo fica como está
	if grep -qxF "$INI" "$HOSTS"; then
		hosts_sem_bloco
		mv -f "$tmp" "$HOSTS"
		echo "hosts: bloco lampiao-offline removido."
	else
		echo "hosts: sem bloco lampiao-offline, nada a tirar."
	fi
	# nsswitch: volta a linha hosts: de antes só se a atual ainda for a que o script pôs
	atual="$(grep '^hosts:' "$NSS" || true)"
	antes="$(grep '^hosts:' "$NSS.lampiao-antes" 2>/dev/null || true)"
	if [ -z "$antes" ] || [ "$(printf '%s\n' "$antes" | wc -l)" != 1 ]; then
		echo "nsswitch.conf: backup $NSS.lampiao-antes ausente ou sem uma única linha 'hosts:'. Não mexi." >&2
	elif [ "$atual" = "$antes" ]; then
		echo "nsswitch.conf: a linha hosts: já é a de antes."
	elif [ "$atual" = "$NOVA_LINHA" ]; then
		tmp="$(mktemp "$NSS.XXXXXX")"
		ANTES="$antes" awk '/^hosts:/ { print ENVIRON["ANTES"]; next } { print }' "$NSS" >"$tmp"
		chmod --reference="$NSS" "$tmp"
		mv -f "$tmp" "$NSS"
		echo "nsswitch.conf: a linha hosts: voltou à de antes."
	else
		echo "nsswitch.conf: a linha hosts: foi mudada depois da instalação. Não mexi." >&2
		echo "  atual: $atual" >&2
		echo "  antes: $antes" >&2
	fi
	exit 0
fi

# --- 1. /etc/hosts ---
backup "$HOSTS"
hosts_sem_bloco   # tira o bloco antigo (se houver); o atual vai no fim
cat >>"$tmp" <<EOF
$INI
# Nomes do Lampião no próprio PC, sem depender de rede nem de mDNS.
# Os outros aparelhos continuam achando estes nomes por mDNS (avahi).
127.0.0.1 lampiao.local qwen4.local 5etools.local 5etools-2014.local mango.local
$FIM
EOF
mv -f "$tmp" "$HOSTS"

# --- 2. nsswitch.conf ---
if grep -qxF "$NOVA_LINHA" "$NSS"; then
	echo "nsswitch.conf já está certo."
else
	n="$(grep -c '^hosts:' "$NSS" || true)"   # grep -c sai com 1 quando conta 0; sem o || true o set -e encerra calado
	if [ "$n" != 1 ]; then
		echo "nsswitch.conf: esperava 1 linha 'hosts:', achei $n. Não mexi." >&2
		exit 1
	fi
	cp -p "$NSS" "$NSS.lampiao-antes"   # renovado a cada troca: o desfazer volta à linha de agora
	tmp="$(mktemp "$NSS.XXXXXX")"
	sed "s|^hosts:.*|$NOVA_LINHA|" "$NSS" >"$tmp"
	chmod --reference="$NSS" "$tmp"
	mv -f "$tmp" "$NSS"
fi

grep '^hosts:' "$NSS"
if [ "$ETC" = /etc ]; then
	getent hosts lampiao.local qwen4.local mango.local 5etools.local 5etools-2014.local | head -1
fi
echo "Pronto. Teste: desligue a rede e clique no ícone do Lampião."
