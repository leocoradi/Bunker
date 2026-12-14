#!/usr/bin/env bash
# Cria ou atualiza os perfis lampiao-* do Hermes a partir de bots/*.md.
# Sem sudo, idempotente: rodar de novo só reaplica modelo, esforço, fallback, limites e SOUL.md.
# Uso: bash bots/instalar.sh [nome ...]   (sem nomes: todos os bots/*.md menos comum.md)
set -euo pipefail

cd "$(dirname "$0")"
command -v hermes >/dev/null || { echo "erro: hermes não está no PATH" >&2; exit 1; }
[[ -f comum.md ]] || { echo "erro: bots/comum.md não encontrado" >&2; exit 1; }

NEMOTRON=nvidia/nemotron-3.5-lightning-30b-a3b
# Esforço por modelo: o fallback herda o esforço do próprio modelo (Opus sempre high).
ESFORCOS='{"claude-haiku-5-5":"low","claude-sonnet-5-5":"medium","claude-opus-5-5":"high","'$NEMOTRON'":"low"}'
MODELO=([1]=claude-haiku-5-5 [2]=claude-sonnet-5-5 [3]=claude-opus-5-5)
ESFORCO=([1]=low [2]=medium [3]=high)
FALLBACK=(
  [1]='[{"provider":"nvidia","model":"'$NEMOTRON'"}]'
  # Níveis 2 e 3 sem o Nemotron: em 11/12 ele "aprovou" revisões sem os números pedidos. Sem Anthropic, o card para.
  [2]='[{"provider":"anthropic","model":"claude-opus-5-5"}]'
  [3]='[{"provider":"anthropic","model":"claude-sonnet-5-5"}]'
)
# O default libera reiniciar serviço sem perguntar; nos bots isso passa a pedir aprovação.
PERMITIDOS='["execute_code","script execution via -e/-c flag"]'

bots=("$@")
if (( ! ${#bots[@]} )); then
  for f in *.md; do [[ $f == comum.md ]] || bots+=("${f%.md}"); done
fi

for b in "${bots[@]}"; do
  [[ $b =~ ^[a-z-]+$ && -f $b.md ]] || { echo "erro: bot desconhecido: $b" >&2; exit 1; }
  # O nível mora só no .md do bot (linha "- **Nível:** N").
  n=$(sed -n 's/^- \*\*Nível:\*\* \([123]\)$/\1/p' "$b.md")
  [[ $n =~ ^[123]$ ]] || { echo "erro: $b.md sem a linha '- **Nível:** 1|2|3'" >&2; exit 1; }
  perfil=lampiao-$b
  dir=$(hermes profile show "$perfil" 2>/dev/null | sed -n 's/^ *Path: *//p' || true)
  if [[ -z $dir ]]; then
    descricao=$(sed -n '1s/^# //p' "$b.md")
    hermes profile create "$perfil" --clone-from default --no-alias --description "Lampião: $descricao" >/dev/null
    dir=$(hermes profile show "$perfil" | sed -n 's/^ *Path: *//p')
  fi
  [[ -d $dir ]] || { echo "erro: pasta do perfil $perfil não encontrada" >&2; exit 1; }

  h() { hermes -p "$perfil" config set "$@" >/dev/null; }
  h model.provider anthropic
  h model.default "${MODELO[$n]}"
  h agent.reasoning_effort "${ESFORCO[$n]}"
  h agent.reasoning_overrides "$ESFORCOS"
  h fallback_providers "${FALLBACK[$n]}"
  # Subagentes no mesmo modelo do bot: o default manda para o Nemotron, abaixo do nível 3.
  h delegation.provider anthropic
  h delegation.model "${MODELO[$n]}"
  h command_allowlist "$PERMITIDOS"
  # Quem julga comando perigoso é sempre o Opus: segurança nunca abaixo do nível 3.
  h auxiliary.approval.provider anthropic
  h auxiliary.approval.model claude-opus-5-5

  { cat comum.md; printf '\n---\n\n'; cat "$b.md"; } > "$dir/SOUL.md.novo"
  mv "$dir/SOUL.md.novo" "$dir/SOUL.md"
  echo "ok  $perfil  nível $n  ${MODELO[$n]} (${ESFORCO[$n]})"
done
