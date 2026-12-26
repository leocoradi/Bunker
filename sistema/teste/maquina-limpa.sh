#!/bin/bash
# Lampião: prova de instalação num Arch limpo e de uso sem rede, num contêiner com systemd.
# Uso: bash sistema/teste/maquina-limpa.sh [COMMIT]     COMMIT padrão: HEAD. Precisa de docker e de internet.
# Roda no CI (.github/workflows/maquina-limpa.yml) e em qualquer Linux com docker; não mexe na máquina fora do contêiner.
#
# O que prova, em ordem:
#  1. sistema/preparar.sh numa instalação nova de archlinux:latest: primeira vez sem configuração (cria e para),
#     depois com lampiao.conf preenchido, e uma segunda vez (tem de ser seguro repetir)
#  2. instalar.sh --conferir não vê diferença e o systemd aceita todas as unidades instaladas
#  3. com a rede do contêiner cortada (sem rota, sem DNS): o ícone sobe a base, o painel abre por lampiao.local
#     e pelo IP fixo com o certificado da CA local, o interruptor liga a biblioteca e ela serve um ZIM,
#     o chat responde que está no ar, e "Desligar o Lampião" desliga tudo
# O que NÃO prova: hardware real e CachyOS de verdade (kernel, Wayland, Brave), IA (Qwen4) e respostas do chat,
# mapas e conteúdo baixados por lampiao-baixar, celulares achando lampiao.local por mDNS, app Android.
set -euo pipefail

CT=lampiao-maquina-limpa
IMAGEM=${IMAGEM:-archlinux:latest}
CASA=/home/teste/Bunker
IP=192.168.77.200
REDE=192.168.77.0/24
CA=/var/lib/caddy/pki/authorities/local/root.crt
# ZIM pequeno e fixo para a biblioteca: o mesmo conjunto de teste do app Android (android.yml).
SUITE=2edf72096208e60c82b6ebbe313baa552cc6af52

passo() { printf '\n=== %s\n' "$*"; }
falha() { echo "FALHOU: $*" >&2; exit 1; }

# --- Dentro do contêiner (chamado pela parte de fora com --dentro FASE) ---

# curl só de dentro do PC, com a CA do Caddy: sem -k, para provar que o certificado vale para o nome e para o IP.
pagina() { curl -fsS --max-time 10 --cacert "$CA" "$@"; }
# Pedido como o painel faz: mesma origem.
controle() {
	local corpo codigo
	corpo=$(curl -sS --max-time 30 --cacert "$CA" -w '\n%{http_code}' -X POST -H 'Sec-Fetch-Site: same-origin' "https://lampiao.local/controle/$1") || return 1
	codigo=${corpo##*$'\n'}
	echo "controle/$1: $codigo ${corpo%$'\n'*}"
	[ "$codigo" = 200 ]
}
espera_ativo() {
	for _ in $(seq 60); do systemctl is-active --quiet "$1" && return 0; sleep 0.5; done
	systemctl status --no-pager "$1" >&2 || true
	falha "$1 não ficou ativo"
}

dentro_preparar() {
	local commit=$1
	passo "Sistema já instalado (o contêiner vem sem a base de pacotes que um CachyOS novo já tem)"
	pacman -Syu --noconfirm --needed git iproute2
	# IP fixo da casa numa interface que sobrevive ao corte da rede, como a placa do PC sem cabo.
	ip link add lan0 type dummy
	ip addr add "$IP/24" dev lan0
	ip link set lan0 multicast on up
	# O docker monta o /etc/hosts por cima; num PC ele é um arquivo comum, que o offline.sh edita.
	umount /etc/hosts
	# A imagem liga o systemd-networkd-wait-online, que sem rede segura o Caddy (After=network-online.target) por 2 min.
	# O CachyOS usa o NetworkManager, que dá a rede por pronta logo quando não há conexão: aqui imita isso.
	systemctl disable --now systemd-networkd-wait-online.service systemd-networkd.service 2>/dev/null || true
	systemctl mask systemd-networkd-wait-online.service

	passo "preparar.sh pela primeira vez, sem configuração: cria o modelo e para"
	if bash "$CASA/sistema/preparar.sh" "$commit" </dev/null; then falha "preparar.sh seguiu sem lampiao.conf"; fi
	[ -s /etc/lampiao/lampiao.conf ] || falha "preparar.sh não criou /etc/lampiao/lampiao.conf"
	sed -i -e 's/^DONO=$/DONO=teste/' -e "s/^IP=\$/IP=$IP/" -e "s|^REDE=\$|REDE=$REDE|" /etc/lampiao/lampiao.conf

	passo "preparar.sh com a configuração (Enter em toda pergunta do pacman)"
	bash "$CASA/sistema/preparar.sh" "$commit" < <(yes '')

	passo "preparar.sh de novo: tem de ser seguro repetir"
	bash "$CASA/sistema/preparar.sh" "$commit" < <(yes '')

	passo "Instalado = commit"
	bash "$CASA/sistema/instalar.sh" --conferir "$commit" | tee /tmp/conferir.txt
	grep -q '^0 de [0-9]* arquivos diferem' /tmp/conferir.txt || falha "instalar.sh --conferir viu diferença logo depois de instalar"

	passo "systemd aceita as unidades"
	# 5eTools, Mangá e IA ainda não foram baixados (lampiao-baixar): só a falta dos programas deles é esperada.
	local avisos
	avisos=$(systemd-analyze verify /etc/systemd/system/lampiao-*.service /etc/systemd/system/lampiao-*.path \
		/etc/systemd/system/lampiao-*.timer /etc/systemd/system/lampiao-leve.target lampiao-nome@mango.service 2>&1 |
		grep -vE "^lampiao-(5etools|mango|qwen4)\.service: Command .* is not executable: No such file or directory$" || true)
	[ -z "$avisos" ] || falha "systemd-analyze verify reclamou: $avisos"

	passo "Um livro na biblioteca, como o lampiao-baixar cadastra (na conta do dono, que está no grupo lampiao)"
	install -m 644 /root/pequeno.zim /srv/lampiao/biblioteca/pequeno.zim
	runuser -u teste -- kiwix-manage /srv/lampiao/biblioteca/biblioteca.xml add /srv/lampiao/biblioteca/pequeno.zim
	! systemctl is-active --quiet caddy || falha "o Caddy ficou ligado depois de preparar (o Lampião não sobe sozinho)"
}

dentro_sem_rede() {
	passo "Sem rede"
	ip -4 route
	! grep -q '^default' <<<"$(ip route)" || falha "o contêiner ainda tem rota para fora"
	! curl -fsS --max-time 5 -o /dev/null https://github.com 2>/dev/null || falha "o contêiner ainda alcança a internet"
	grep -q '^127\.0\.0\.1' <<<"$(getent hosts lampiao.local)" || falha "lampiao.local não aponta para 127.0.0.1 no PC"

	passo "Ícone: liga a base (em menos de 15 s, como o ícone espera)"
	local t0=$SECONDS
	systemctl start lampiao-leve.target
	((SECONDS - t0 < 15)) || falha "a base levou $((SECONDS - t0)) s para subir sem rede"
	espera_ativo caddy.service
	espera_ativo lampiao-controle.service
	for _ in $(seq 40); do [ -s "$CA" ] && pagina -o /dev/null https://lampiao.local/ 2>/dev/null && break; sleep 0.5; done

	passo "Painel por lampiao.local e pelo IP, com a CA local"
	grep -q 'Lampião' <<<"$(pagina https://lampiao.local/)" || falha "o painel não abriu por lampiao.local"
	grep -q 'Lampião' <<<"$(pagina "https://$IP/")" || falha "o painel não abriu pelo IP"
	pagina -o /dev/null http://lampiao.local/lampiao-ca.crt || falha "o certificado não sai pela porta 80"
	pagina -o /dev/null https://lampiao.local/mapas/ || falha "a página de mapas não abriu"
	pagina -o /dev/null -H 'Sec-Fetch-Site: same-origin' https://lampiao.local/controle/pode || falha "o painel não oferece os interruptores no PC"

	passo "Interruptor da biblioteca, pelo painel (webhook + polkit)"
	controle 'ligar?servico=lampiao-kiwix.service' || falha "o interruptor não ligou a biblioteca"
	espera_ativo lampiao-kiwix.service
	for _ in $(seq 40); do pagina -o /dev/null https://lampiao.local/biblioteca/ 2>/dev/null && break; sleep 0.5; done
	grep -q '<entry>' <<<"$(pagina https://lampiao.local/biblioteca/catalog/v2/entries)" || falha "a biblioteca não lista o ZIM"

	passo "Chat no ar (sem IA: só o serviço; a IA precisa do modelo)"
	systemctl start lampiao-chat.service
	espera_ativo lampiao-chat.service
	for _ in $(seq 40); do pagina -o /dev/null https://lampiao.local/chat/api/vivo 2>/dev/null && break; sleep 0.5; done
	[ "$(pagina -o /dev/null -w '%{http_code}' https://lampiao.local/chat/api/vivo)" = 204 ] || falha "o chat não respondeu"

	passo "Desligar o Lampião (botão do painel)"
	controle desligar-tudo || true # a resposta pode não chegar: o próprio Caddy desliga
	for _ in $(seq 60); do systemctl is-active --quiet caddy || break; sleep 0.5; done
	for u in caddy lampiao-kiwix lampiao-chat lampiao-controle; do
		! systemctl is-active --quiet "$u" || falha "$u continuou ligado depois de desligar tudo"
	done
	echo "Tudo certo sem rede."
}

if [ "${1:-}" = --dentro ]; then
	case ${2:-} in
		preparar) dentro_preparar "$3" ;;
		sem-rede) dentro_sem_rede ;;
		*) falha "fase desconhecida: ${2:-}" ;;
	esac
	exit 0
fi

# --- Fora do contêiner ---

REPO=$(cd "$(dirname "$(readlink -f "$0")")/../.." && pwd)
COMMIT=$(git -C "$REPO" rev-parse --verify "${1:-HEAD}^{commit}")
command -v docker >/dev/null || falha "precisa do docker"
TMP=$(mktemp -d)
mostrar_falhas() {
	echo "--- unidades com falha e últimos registros do Lampião ---" >&2
	docker exec "$CT" systemctl --failed --no-pager >&2 || true
	docker exec "$CT" journalctl --no-pager -n 80 -u 'lampiao-*' -u caddy >&2 || true
}
trap 'rm -rf "$TMP"; docker rm -f "$CT" >/dev/null 2>&1 || true' EXIT
trap mostrar_falhas ERR

passo "ZIM de teste (openzim/zim-testing-suite $SUITE)"
git -C "$TMP" init -q suite
git -C "$TMP/suite" fetch -q --depth 1 https://github.com/openzim/zim-testing-suite "$SUITE"
git -C "$TMP/suite" show FETCH_HEAD:data/withns/small.zim >"$TMP/pequeno.zim"

passo "Contêiner $IMAGEM com systemd"
docker rm -f "$CT" >/dev/null 2>&1 || true
docker pull -q "$IMAGEM"
docker run -d --name "$CT" --privileged --cgroupns=host -v /sys/fs/cgroup:/sys/fs/cgroup:rw \
	--tmpfs /run --tmpfs /tmp "$IMAGEM" /usr/lib/systemd/systemd >/dev/null
for _ in $(seq 60); do docker exec "$CT" test -S /run/systemd/private && break; sleep 1; done
docker exec "$CT" test -S /run/systemd/private || { docker logs "$CT" >&2; falha "o systemd não subiu no contêiner"; }
docker exec "$CT" systemctl is-system-running --wait || true
docker exec "$CT" useradd -m -G wheel teste
docker cp "$REPO/." "$CT:$CASA"
docker exec "$CT" chown -R teste:teste "$CASA"
docker cp "$TMP/pequeno.zim" "$CT:/root/pequeno.zim"

docker exec "$CT" bash "$CASA/sistema/teste/maquina-limpa.sh" --dentro preparar "$COMMIT"

passo "Cortando a rede do contêiner"
for rede in $(docker inspect -f '{{range $n, $_ := .NetworkSettings.Networks}}{{$n}} {{end}}' "$CT"); do
	docker network disconnect "$rede" "$CT"
done

docker exec "$CT" bash "$CASA/sistema/teste/maquina-limpa.sh" --dentro sem-rede
