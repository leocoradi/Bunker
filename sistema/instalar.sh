#!/bin/bash
# Lampião: instala na máquina os arquivos do repositório, todos de um commit só (lidos com git show,
# nunca da pasta de trabalho, que pode estar em outra branch ou com mudança solta).
#
# Uso: sudo bash sistema/instalar.sh --conferir COMMIT   só compara o instalado com o commit; não muda nada
#      sudo bash sistema/instalar.sh COMMIT              instala o que difere e reinicia só o que já estava ligado
# COMMIT: hash, branch ou tag (ex.: origin/main). O commit instalado fica em /opt/lampiao/COMMIT.
# Voltar: rode de novo com o commit anterior (o script mostra qual era). Cada arquivo trocado
# também fica guardado em <BASE>/admin/antes/<data>/.
#
# Lê /etc/lampiao/lampiao.conf (modelo em sistema/lampiao.conf.exemplo) e preenche __DONO__, __CASA__, __BASE__,
# __IP__ e __REDE__ nos arquivos de sistema/, para o mesmo commit servir em qualquer computador.
# Não liga nada que estava desligado e não reinicia o Qwen4 (leva minutos para carregar: o script só avisa).
# Teste sem sudo numa raiz falsa: RAIZ=/tmp/raiz bash sistema/instalar.sh COMMIT (sem chown nem systemctl;
# a configuração vem de /tmp/raiz/etc/lampiao/lampiao.conf).
set -euo pipefail

REPO=${REPO:-$(cd "$(dirname "$(readlink -f "$0")")/.." && pwd)}
RAIZ=${RAIZ:-}
CONF=$RAIZ/etc/lampiao/lampiao.conf
REGISTRO=$RAIZ/opt/lampiao/COMMIT

falha() { echo "erro: $*" >&2; exit 1; }

# Configuração deste computador: só as quatro chaves, sem executar o arquivo.
DONO='' BASE='' IP='' REDE=''
[ -r "$CONF" ] || falha "falta $CONF. Crie a partir do modelo e preencha DONO=:
  sudo install -Dm644 $REPO/sistema/lampiao.conf.exemplo /etc/lampiao/lampiao.conf"
while IFS='=' read -r chave valor || [ -n "$chave" ]; do
	case $chave in
		'' | '#'*) ;;
		DONO | BASE | IP | REDE) printf -v "$chave" '%s' "$valor" ;;
		*) falha "linha que não entendi em $CONF: $chave" ;;
	esac
done <"$CONF"
BASE=${BASE%/}
octeto='([0-9]{1,3})'
[[ $DONO =~ ^[a-z_][a-z0-9_-]*$ ]] || falha "DONO= em $CONF precisa ser a sua conta no Linux (hoje: '$DONO')."
[[ $BASE == /?* && $BASE != *['|&\\ ']* ]] || falha "BASE= em $CONF precisa ser um caminho absoluto, sem espaço, | & ou \\ (o systemd separa caminhos por espaço)."
[[ $IP =~ ^$octeto\.$octeto\.$octeto\.$octeto$ ]] || falha "IP= em $CONF não é um IPv4 (hoje: '$IP')."
[[ $REDE =~ ^$octeto\.$octeto\.$octeto\.$octeto/[0-9]{1,2}$ ]] || falha "REDE= em $CONF não é uma faixa como 192.168.1.0/24."
if [ -n "$RAIZ" ]; then
	CASA=/home/$DONO
else
	CASA=$(getent passwd "$DONO" | cut -d: -f6) || falha "a conta $DONO (DONO= em $CONF) não existe."
fi
[[ $CASA == /?* && $CASA != *['|&\\']* ]] || falha "pasta pessoal de $DONO inesperada: $CASA"
GUARDA=$RAIZ$BASE/admin/antes/$(date +%Y%m%d-%H%M%S)

# arquivo no repositório | destino | modo | dono | depois de trocar, separado por espaço (unidade p/ try-restart, ou caddy, daemon, sysusers, qwen4, -)
ITENS=(
	"ferramentas/conhecimento.py|/opt/lampiao/ferramentas/conhecimento.py|644|root|lampiao-chat.service lampiao-envio.service lampiao-manutencao.service"
	"ferramentas/servico.py|/opt/lampiao/ferramentas/servico.py|644|root|lampiao-chat.service lampiao-envio.service lampiao-manutencao.service"
	"ferramentas/lampiao-chat|/opt/lampiao/ferramentas/lampiao-chat|755|root|lampiao-chat.service"
	"ferramentas/lampiao-envio|/opt/lampiao/ferramentas/lampiao-envio|755|root|lampiao-envio.service"
	"ferramentas/lampiao-manutencao|/opt/lampiao/ferramentas/lampiao-manutencao|755|root|lampiao-manutencao.service"
	"ferramentas/lampiao-mcp|/opt/lampiao/ferramentas/lampiao-mcp|755|root|-"
	"ferramentas/lampiao-indexar|/opt/lampiao/ferramentas/lampiao-indexar|755|root|-"
	"ferramentas/lampiao-mapas|/opt/lampiao/ferramentas/lampiao-mapas|755|root|-"
	"ferramentas/lampiao-baixar|/opt/lampiao/ferramentas/lampiao-baixar|755|root|-"
	"ferramentas/lampiao-locais.py|/opt/lampiao/ferramentas/lampiao-locais.py|644|root|-"
	"ferramentas/lampiao-abrir|/opt/lampiao/ferramentas/lampiao-abrir|755|root|-"
	"ferramentas/lampiao-backup|/opt/lampiao/ferramentas/lampiao-backup|755|root|-"
	"ferramentas/qwen4.sh|$BASE/apps/qwen4/qwen4.sh|755|$DONO|qwen4"
	"marca/lampiao/web/lampiao-app-icon.svg|/opt/lampiao/lampiao-app-icon.svg|644|root|-"
	"sistema/desktop/lampiao.desktop|$CASA/.local/share/applications/lampiao.desktop|644|$DONO|-"
	"marca/lampiao/svg/lampiao-horizontal-cor.svg|/srv/lampiao/painel/lampiao-horizontal-cor.svg|644|lampiao|-"
	"marca/lampiao/svg/lampiao-horizontal-cor-fundo-escuro.svg|/srv/lampiao/painel/lampiao-horizontal-cor-fundo-escuro.svg|644|lampiao|-"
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
for u in lampiao-5etools.service lampiao-chat.service lampiao-controle.service lampiao-envio.service lampiao-indexar.path \
	lampiao-indexar.service lampiao-indexar.timer lampiao-kiwix.service lampiao-leve.target lampiao-manutencao.service \
	lampiao-mango.service lampiao-mdns.service lampiao-nome@.service lampiao-qwen4.service; do
	depois=$u
	case $u in
		*@.service | *.target | lampiao-indexar.service) depois=daemon ;; # modelo, alvo e oneshot: só daemon-reload
		lampiao-qwen4.service) depois=qwen4 ;;
	esac
	ITENS+=("sistema/systemd/$u|/etc/systemd/system/$u|644|root|$depois")
done

git_repo() {
	# git como root recusa repositório de outro dono: lê como o dono.
	if [ -n "$RAIZ" ]; then git -C "$REPO" "$@"; else runuser -u "$DONO" -- git -C "$REPO" "$@"; fi
}

conferir=0
[ "${1:-}" = --conferir ] && { conferir=1; shift; }
[ $# = 1 ] || falha "uso: sudo bash $0 [--conferir] COMMIT"
[ -n "$RAIZ" ] || [ "$(id -u)" = 0 ] || falha "rode com sudo (ou com RAIZ=/pasta/de/teste)."
[ -n "$RAIZ" ] || [ -d /srv/lampiao/ ] || falha "falta /srv/lampiao (link para $BASE/dados). Em computador novo, rode antes: sudo bash $REPO/sistema/preparar.sh"
COMMIT=$(git_repo rev-parse --verify -q "$1^{commit}") || falha "o commit $1 não está em $REPO. Rode antes: git -C $REPO fetch origin"

# Painel: todo arquivo de painel/ no commit, para arquivo novo da página não ficar de fora da lista.
while IFS= read -r arq; do
	ITENS+=("$arq|/srv/lampiao/$arq|644|lampiao|-")
done < <(git_repo ls-tree -r --name-only "$COMMIT" -- painel/)
# Pacotes de conteúdo: o lampiao-baixar procura em /opt/lampiao/conteudo.
while IFS= read -r arq; do
	case $arq in *.txt) ITENS+=("$arq|/opt/lampiao/$arq|644|root|-") ;; esac
done < <(git_repo ls-tree --name-only "$COMMIT" -- conteudo/)
# Documentação: fonte do RAG da manutenção (lampiao-manutencao lê /opt/lampiao/docs/*.md e refaz os vetores sozinho).
while IFS= read -r arq; do
	case $arq in *.md) ITENS+=("$arq|/opt/lampiao/docs/${arq##*/}|644|root|-") ;; esac
done < <(git_repo ls-tree --name-only "$COMMIT" -- README.md docs/)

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
		sistema/*)
			sed -i -e "s|__DONO__|$DONO|g" -e "s|__CASA__|$CASA|g" -e "s|__BASE__|$BASE|g" -e "s|__IP__|$IP|g" -e "s|__REDE__|$REDE|g" "$novo"
			! grep -qE '__[A-Z]+__' "$novo" || falha "$arq tem um __CAMPO__ que o instalador não conhece."
			;;
	esac
	# Painel: só os cartões do que está instalado. Cada cartão diz em "requer" o arquivo ou pasta sem o qual
	# não funciona; o instalador confere e tira o campo (o caminho do PC não vai para os aparelhos da rede).
	# Instalou um app depois? Rode o instalador de novo: o servicos.json filtrado muda e é trocado.
	if [ "$arq" = painel/servicos.json ]; then
		python3 - "$novo" "$RAIZ" "$BASE" "$CASA" <<-'PY' || falha "$arq: não consegui filtrar os cartões."
			import json, os, sys
			arq, raiz, base, casa = sys.argv[1:]
			cartoes = json.load(open(arq, encoding="utf-8"))
			ficam = []
			for c in cartoes:
			    requer = c.pop("requer", None)
			    if requer is not None:
			        caminho = requer.replace("__BASE__", base).replace("__CASA__", casa)
			        if not os.path.isabs(caminho) or not os.path.exists(raiz + caminho):
			            continue
			    ficam.append(c)
			with open(arq, "w", encoding="utf-8") as f:
			    json.dump(ficam, f, ensure_ascii=False, indent=2)
			    f.write("\n")
			print(f"Painel: {len(ficam)} de {len(cartoes)} cartões instalados.", file=sys.stderr)
		PY
	fi
	case $arq in
		*.json | *.webmanifest) python3 -m json.tool "$novo" >/dev/null || falha "$arq não é JSON válido." ;;
		*.py) python3 -m py_compile "$novo" || falha "$arq não compila." ;;
		ferramentas/lampiao-abrir | ferramentas/lampiao-mapas | ferramentas/lampiao-baixar | ferramentas/qwen4.sh) bash -n "$novo" || falha "$arq tem erro de sintaxe." ;;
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
	if [ "$acao" != - ]; then for a in $acao; do depois[$a]=1; done; fi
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
