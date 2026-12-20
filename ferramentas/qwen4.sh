#!/usr/bin/env bash
# Qwen4-35B-A3B num PC modesto (ajustado numa GTX 1060 6 GB, 32 GB de RAM, Ryzen 5 5600).
# Uso: ./qwen4.sh [server|cli] [flags extras do llama.cpp]   (padrão: server em http://127.0.0.1:8094, a porta do Lampião)
# Ajuste por variável de ambiente, ex.: CTX=32768 CACHE=1024 ./qwen4.sh
set -euo pipefail
D="$(cd "$(dirname "$0")" && pwd)"
BIN="${BIN:-$D/bin/cuda}"                    # cuda (CUDA 12.8 ainda suporta Pascal) ou vulkan
[[ -d "$BIN" || ! -d "$D/bin/vulkan" ]] || BIN="$D/bin/vulkan"   # sem a build CUDA, usa a Vulkan (AMD, Intel)
QUANT="${QUANT:-UD-IQ3_XXS}"
CTX="${CTX:-16384}"
CACHE="${CACHE:-1536}"                       # MiB de VRAM p/ cache dos experts mais usados
MTP="${MTP:-0}"                              # 1 = decodificação especulativa com o MTP (gasta ~1,5 GB de VRAM)

M=$(ls "$D/models/$QUANT"/*-00001-of-*.gguf)
args=(
  -m "$M" -c "$CTX" --jinja -np 1
  -ngl 99 --fit off                          # parte densa toda na GPU…
  --cpu-moe                                  # …experts (≈90% do peso) na RAM
  --moe-cache-mib "$CACHE"                   # experts "quentes" copiados pra VRAM (2048 estoura a 1060)
  --moe-cache-cpu-share 0.5                  # metade dos misses a CPU calcula em vez de mandar pela PCIe (+1 t/s)
  -ot per_layer_token_embd=CPU               # tabela de n-gramas (11,5 GB) fica fora da VRAM;
                                             # o lazy-mode padrão (auto) lê só as linhas usadas dela.
                                             # NÃO usar --lazy-mode on: lê os experts direto do disco (0,4 t/s no HDD)
  -fa on -ctk q8_0 -ctv q8_0                 # KV cache pela metade
  -b 512 -ub 512
  -t "$(( $(nproc) > 1 ? $(nproc) / 2 : 1 ))" -tb "$(nproc)"   # geração nos núcleos físicos (metade dos threads), leitura do prompt em todos
)
[[ "$MTP" == 1 ]] && args+=(--spec-type draft-mtp --spec-draft-n-max 2 -md "$D/models/MTP/mtp-Qwen4-35B-A3B-Q4_K.gguf")

# Pré-aquece: leitura sequencial do shard 1 (experts) pro cache de páginas. No HDD isso leva ~2 min
# na primeira vez, mas evita milhares de leituras aleatórias durante a geração.
echo "aquecendo $(basename "$M")…" >&2; cat "$M" > /dev/null

export LD_LIBRARY_PATH="$BIN${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
case "${1:-server}" in
  cli) exec "$BIN/llama-cli" "${args[@]}" "${@:2}" ;;
  *)   exec "$BIN/llama-server" "${args[@]}" --host 127.0.0.1 --port "${PORT:-8094}" "${@:2}" ;;
esac
