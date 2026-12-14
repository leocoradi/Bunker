#!/bin/bash
# Lampião: instala na máquina os arquivos do repositório, todos de um commit só (lidos com git show,
# nunca da pasta de trabalho, que pode estar em outra branch ou com mudança solta).
#
# Uso: sudo bash sistema/instalar.sh --conferir COMMIT   só compara o instalado com o commit; não muda nada
#      sudo bash sistema/instalar.sh COMMIT              instala o que difere e reinicia só o que já estava ligado
# COMMIT: hash, branch ou tag (ex.: origin/main). O commit instalado fica em /opt/lampiao/COMMIT.
# Voltar: rode de novo com o commit anterior (o script mostra qual era). Cada arquivo trocado
# também fica guardado em /mnt/dados/Hermes/lampiao/antes/<data>/.
#
# Não liga nada que estava desligado e não reinicia o Qwen4 (leva minutos para carregar: o script só avisa).
# Teste sem sudo numa raiz falsa: RAIZ=/tmp/raiz bash sistema/instalar.sh COMMIT (sem chown nem systemctl).
set -euo pipefail

REPO=${REPO:-/mnt/dados/Bunker}
RAIZ=${RAIZ:-}
DONO_REPO=leocoradi
H=/home/$DONO_REPO
GUARDA=$RAIZ/mnt/dados/Hermes/lampiao/antes/$(date +%Y%m%d-%H%M%S)
REGISTRO=$RAIZ/opt/lampiao/COMMIT

# arquivo no repositório | destino | modo | dono | depois de trocar (unidade p/ try-restart, ou caddy, daemon, sysusers, qwen4, -)
ITENS=(
	"ferramentas/conhecimento.py|/opt/lampiao/ferramentas/conhecimento.py|644|root|lampiao-chat.service"
	"ferramentas/lampiao-chat|/opt/lampiao/ferramentas/lampiao-chat|755|root|lampiao-chat.service"
	"ferramentas/lampiao-mcp|/opt/lampiao/ferramentas/lampiao-mcp|755|root|-"
	"ferramentas/lampiao-indexar|/opt/lampiao/ferramentas/lampiao-indexar|755|root|-"
	"ferramentas/lampiao-reembutir|/opt/lampiao/ferramentas/lampiao-reembutir|755|root|-"
	"ferramentas/lampiao-mapas|/opt/lampiao/ferramentas/lampiao-mapas|755|root|-"
	"ferramentas/lampiao-abrir|/opt/lampiao/ferramentas/lampiao-abrir|755|root|-"
	"ferramentas/qwen4.sh|/mnt/dados/Hermes/qwen4/qwen4.sh|755|$DONO_REPO|qwen4"
	"marca/lampiao/web/lampiao-app-icon.svg|/opt/lampiao/lampiao-app-icon.svg|644|root|-"
	"sistema/desktop/lampiao.desktop|$H/.local/share/applications/lampiao.desktop|644|$DONO_REPO|-"
	"painel/index.html|/srv/lampiao/painel/index.html|644|lampiao|-"
	"painel/painel.js|/srv/lampiao/painel/painel.js|644|lampiao|-"
	"painel/painel.css|/srv/lampiao/painel/painel.css|644|lampiao|-"
	"painel/servicos.json|/srv/lampiao/painel/servicos.json|644|lampiao|-"
	"painel/desligado.html|/srv/lampiao/painel/desligado.html|644|lampiao|-"
	"painel/chat/index.html|/srv/lampiao/painel/chat/index.html|644|lampiao|-"
	"painel/chat/chat.js|/srv/lampiao/painel/chat/chat.js|644|lampiao|-"
	"painel/mapas/index.html|/srv/lampiao/painel/mapas/index.html|644|lampiao|-"
	"painel/mapas/mapas.js|/srv/lampiao/painel/mapas/mapas.js|644|lampiao|-"
	"marca/lampiao/svg/lampiao-horizontal-cor.svg|/srv/lampiao/painel/lampiao-horizontal-cor.svg|644|lampiao|-"
	"marca/lampiao/web/favicon.ico|/srv/lampiao/painel/favicon.ico|644|lampiao|-"
	"marca/lampiao/web/favicon.svg|/srv/lampiao/painel/favicon.svg|644|lampiao|-"
	"marca/lampiao/web/apple-touch-icon.png|/srv/lampiao/painel/apple-touch-icon.png|644|lampiao|-"
	"marca/lampiao/web/site.webmanifest|/srv/lampiao/painel/site.webmanifest|644|lampiao|-"
	"marca/lampiao/web/icon-192.png|/srv/lampiao/painel/icon-192.png|644|lampiao|-"
	"marca/lampiao/web/icon-512.png|/srv/lampiao/painel/icon-512.png|644|lampiao|-"
	"marca/lampiao/web/maskable-512.png|/srv/lampiao/painel/maskable-512.png|644|lampiao|-"
	"sistema/caddy/Caddyfile|/etc/caddy/Caddyfile|644|root|caddy"
	"sistema/caddy/5etools.Caddyfile|/etc/caddy/5etools.Caddyfile|644|root|lampiao-5etools.service"
	"sistema/controle/hooks.json|/etc/lampiao/controle-hooks.json|644|root|lampiao-controle.service"
	"sistema/polkit/50-lampiao-controle.rules|/etc/polkit-1/rules.d/50-lampiao-controle.rules|644|root|-"
	"sistema/sysusers.d/lampiao.conf|/etc/sysusers.d/lampiao.conf|644|root|sysusers"
	"sistema/systemd/cockpit.socket.d/so-local.conf|/etc/systemd/system/cockpit.socket.d/so-local.conf|644|root|daemon"
)
# Unidades: cada uma reinicia a si mesma (só se já estiver ligada).
for u in lampiao-5etools.service lampiao-chat.service lampiao-controle.service lampiao-indexar.path \
	lampiao-indexar.service lampiao-indexar.timer lampiao-kiwix.service lampiao-leve.target lampiao-mango.service \
	lampiao-mdns.service lampiao-nome@.service lampiao-qwen4.service; do
	depois=$u
	case $u in
		*@.service | *.target | lampiao-indexar.service) depois=daemon ;; # modelo, alvo e oneshot: só daemon-reload
		lampiao-qwen4.service) depois=qwen4 ;;
	esac
	ITENS+=("sistema/systemd/$u|/etc/systemd/system/$u|644|root|$depois")
done

falha() { echo "erro: $*" >&2; exit 1; }
git_repo() {
	# git como root recusa repositório de outro dono: lê como o dono.
	if [ -n "$RAIZ" ]; then git -C "$REPO" "$@"; else runuser -u "$DONO_REPO" -- git -C "$REPO" "$@"; fi
}

conferir=0
[ "${1:-}" = --conferir ] && { conferir=1; shift; }
[ $# = 1 ] || falha "uso: sudo bash $0 [--conferir] COMMIT"
[ -n "$RAIZ" ] || [ "$(id -u)" = 0 ] || falha "rode com sudo (ou com RAIZ=/pasta/de/teste)."
COMMIT=$(git_repo rev-parse --verify -q "$1^{commit}") || falha "o commit $1 não está em $REPO. Rode antes: git -C $REPO fetch origin"

TMPF=$(mktemp -d)
trap 'rm -rf "$TMPF"' EXIT
chmod 755 "$TMPF"

# 1. Lê tudo do commit e confere antes de mexer em qualquer coisa: se falhar aqui, nada muda.
diferentes=()
for i in "${ITENS[@]}"; do
	IFS='|' read -r arq dest _ _ _ <<<"$i"
	novo=$TMPF/${arq//\//_}
	git_repo show "$COMMIT:$arq" >"$novo" || falha "não consegui ler $arq do commit $COMMIT."
	[ -s "$novo" ] || falha "$arq veio vazio do commit."
	case $arq in
		*.json | *.webmanifest) python3 -m json.tool "$novo" >/dev/null || falha "$arq não é JSON válido." ;;
		*.py) python3 -m py_compile "$novo" || falha "$arq não compila." ;;
		ferramentas/lampiao-abrir | ferramentas/lampiao-mapas | ferramentas/qwen4.sh) bash -n "$novo" || falha "$arq tem erro de sintaxe." ;;
		ferramentas/lampiao-*) python3 -m py_compile "$novo" || falha "$arq não compila." ;;
		*Caddyfile) [ -n "$RAIZ" ] || caddy adapt --config "$novo" --adapter caddyfile >/dev/null || falha "o Caddy recusa $arq." ;;
	esac
	if ! cmp -s "$novo" "$RAIZ$dest"; then
		diferentes+=("$i")
		echo "$([ -e "$RAIZ$dest" ] && echo DIFERENTE || echo FALTA)  $dest"
	fi
done
antes=$(cat "$REGISTRO" 2>/dev/null || echo desconhecido)
echo "Commit instalado antes: $antes"
echo "Commit pedido:          $COMMIT"
echo "${#diferentes[@]} de ${#ITENS[@]} arquivos diferem do commit."
if ((conferir)) || ((${#diferentes[@]} == 0)); then
	exit 0
fi

# 2. Guarda o que vai ser trocado e instala.
mkdir -p "$GUARDA"
declare -A depois=()
for i in "${diferentes[@]}"; do
	IFS='|' read -r arq dest modo dono acao <<<"$i"
	[ -e "$RAIZ$dest" ] && cp -p "$RAIZ$dest" "$GUARDA/${dest//\//_}"
	if [ -n "$RAIZ" ]; then
		install -D -m "$modo" "$TMPF/${arq//\//_}" "$RAIZ$dest"
	else
		install -D -m "$modo" -o "$dono" -g "$dono" "$TMPF/${arq//\//_}" "$dest"
	fi
	[ "$acao" = - ] || depois[$acao]=1
done
echo "$COMMIT" >"$REGISTRO"
echo "Arquivos antigos guardados em $GUARDA"

# 3. Recarrega só o que mudou e só o que já estava ligado.
[ -n "$RAIZ" ] && { echo "RAIZ de teste: sem systemctl. Ações: ${!depois[*]}"; exit 0; }
systemctl daemon-reload
for acao in "${!depois[@]}"; do
	case $acao in
		daemon) ;;
		sysusers) systemd-sysusers ;;
		caddy) if systemctl is-active --quiet caddy; then systemctl reload caddy; fi ;;
		qwen4) echo "aviso: o Qwen4 mudou; vale na próxima vez que ligar (reiniciar agora leva minutos)." ;;
		*) systemctl try-restart "$acao" ;;
	esac
done
if [ "$antes" = desconhecido ]; then echo "Pronto. Para voltar, use os arquivos de $GUARDA."; else echo "Pronto. Para voltar: sudo bash $0 $antes"; fi
