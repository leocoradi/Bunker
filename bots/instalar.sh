#!/usr/bin/env bash
# Cria ou atualiza os perfis lampiao-* do Hermes a partir de bots/*.md.
# Sem sudo, idempotente: rodar de novo só reaplica modelo, esforço, fallback e SOUL.md.
# Uso: bash bots/instalar.sh [nome ...]   (sem nomes: os 14)
set -euo pipefail

cd "$(dirname "$0")"
command -v hermes >/dev/null || { echo "erro: hermes não está no PATH" >&2; exit 1; }
[[ -f comum.md ]] || { echo "erro: bots/comum.md não encontrado" >&2; exit 1; }

NEMOTRON=nvidia/nemotron-3.5-lightning-30b-a3b
# Esforço por modelo: o fallback herda o esforço do próprio modelo (Opus sempre high).
ESFORCOS='{"claude-haiku-5-5":"low","claude-sonnet-5-5":"medium","claude-opus-5-5":"high","'$NEMOTRON'":"low"}'

declare -A NIVEL=(
  [orquestrador]=2 [arquiteto]=3 [backend]=2 [frontend]=2 [qa]=2 [revisor]=3 [seguranca]=3
  [manutencao]=2 [debug]=3 [devops]=2 [docs]=1 [triagem]=1 [designer]=3 [auditor-visual]=2
)
MODELO=([1]=claude-haiku-5-5 [2]=claude-sonnet-5-5 [3]=claude-opus-5-5)
ESFORCO=([1]=low [2]=medium [3]=high)
FALLBACK=(
  [1]='[{"provider":"nvidia","model":"'$NEMOTRON'"}]'
  [2]='[{"provider":"anthropic","model":"claude-opus-5-5"},{"provider":"nvidia","model":"'$NEMOTRON'"}]'
  [3]='[{"provider":"anthropic","model":"claude-sonnet-5-5"},{"provider":"nvidia","model":"'$NEMOTRON'"}]'
)

bots=("$@")
(( ${#bots[@]} )) || bots=("${!NIVEL[@]}")

for b in "${bots[@]}"; do
  n=${NIVEL[$b]:-}
  [[ -n $n && -f $b.md ]] || { echo "erro: bot desconhecido: $b" >&2; exit 1; }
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

  { cat comum.md; printf '\n---\n\n'; cat "$b.md"; } > "$dir/SOUL.md.novo"
  mv "$dir/SOUL.md.novo" "$dir/SOUL.md"
  echo "ok  $perfil  nível $n  ${MODELO[$n]} (${ESFORCO[$n]})"
done
