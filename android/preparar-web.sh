#!/usr/bin/env bash
# Junta nas telas do app (app/src/main/assets/www) o que vem de fora delas, antes de compilar:
#  1. do painel do PC: estilo, logos e a página de mapas (uma cópia só, sem divergir);
#  2. da internet, com SHA-256 conferido: MapLibre, pmtiles e estilo do Protomaps (npm), fontes e ícones do mapa
#     (protomaps/basemaps-assets) e a fonte Inter. São as mesmas versões do ferramentas/lampiao-mapas.
# Roda sozinho antes de cada compilação (tarefa prepararWeb do app). Downloads ficam em cache e não se repetem.
set -euo pipefail

AQUI=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$AQUI/.." && pwd)
WWW=$AQUI/app/src/main/assets/www
CACHE=${LAMPIAO_CACHE_WEB:-$AQUI/build/web-cache}
mkdir -p "$CACHE" "$WWW/mapas/arquivos/lib" "$WWW/mapas/arquivos/fontes" "$WWW/mapas/arquivos/sprites" "$WWW/fontes"

# Versões: as do lampiao-mapas (o mapa do app é o mesmo do PC).
mapfile -t NPM < <(sed -n '/^PACOTES_NPM=(/,/^)/p' "$REPO/ferramentas/lampiao-mapas" | grep -oE '"[^"]+\|[^"]+\|[0-9a-f]{64}"' | tr -d '"')
ASSETS_COMMIT=$(sed -n 's/^ASSETS_COMMIT=//p' "$REPO/ferramentas/lampiao-mapas")
NPM+=("@fontsource-variable/inter|5.3.2|3f4591ec7f7cf1763ce7afb6dc8c4c351ae7c942f18ec344491acb231b27a409")
((${#NPM[@]} == 4)) && [[ $ASSETS_COMMIT =~ ^[0-9a-f]{40}$ ]] || { echo "não consegui ler as versões de ferramentas/lampiao-mapas" >&2; exit 1; }

baixar() { # url arquivo sha256
	if [[ ! -f $2 ]] || ! echo "$3  $2" | sha256sum -c --quiet - 2>/dev/null; then
		curl -fsSL --retry 3 --connect-timeout 20 -o "$2.parcial" "$1"
		echo "$3  $2.parcial" | sha256sum -c --quiet - || { rm -f "$2.parcial"; echo "SHA-256 não confere: $1" >&2; exit 1; }
		mv "$2.parcial" "$2"
	fi
}

# 1. Painel do PC.
install -m 644 "$REPO/painel/painel.css" "$WWW/painel.css"
install -m 644 "$REPO/painel/mapas/mapas.js" "$WWW/mapas/mapas.js"
for f in lampiao-horizontal-cor.svg lampiao-horizontal-cor-fundo-escuro.svg; do
	install -m 644 "$REPO/marca/lampiao/svg/$f" "$WWW/$f"
done

# 2. Bibliotecas do mapa e a fonte.
for item in "${NPM[@]}"; do
	IFS='|' read -r nome versao hash <<<"$item"
	tgz=$CACHE/${nome//\//-}-$versao.tgz
	baixar "https://registry.npmjs.org/$nome/-/${nome#*/}-$versao.tgz" "$tgz" "$hash"
	temp=$(mktemp -d)
	tar -xzf "$tgz" -C "$temp"
	case $nome in
		maplibre-gl) install -m 644 -t "$WWW/mapas/arquivos/lib" "$temp"/package/dist/{maplibre-gl.mjs,maplibre-gl-worker.mjs,maplibre-gl.css} "$temp/package/LICENSE.txt" ;;
		pmtiles) install -m 644 "$temp/package/dist/pmtiles.js" "$WWW/mapas/arquivos/lib/pmtiles.js" ;;
		@protomaps/basemaps) install -m 644 "$temp/package/dist/basemaps.js" "$WWW/mapas/arquivos/lib/basemaps.js" ;;
		@fontsource-variable/inter)
			install -m 644 "$temp/package/files/inter-latin-wght-normal.woff2" "$WWW/fontes/inter-latin.woff2"
			install -m 644 "$temp/package/files/inter-latin-ext-wght-normal.woff2" "$WWW/fontes/inter-latin-ext.woff2"
			install -m 644 "$temp/package/LICENSE" "$WWW/fontes/LICENSE-inter.txt" ;;
	esac
	rm -rf "$temp"
done

# 3. Fontes e ícones do estilo do mapa (o git confere o conteúdo pelo commit).
assets=$CACHE/basemaps-assets
if [[ ! -d $assets/.git ]]; then
	git init -q "$assets"
	git -C "$assets" remote add origin https://github.com/protomaps/basemaps-assets
fi
if [[ $(git -C "$assets" rev-parse -q --verify HEAD || true) != "$ASSETS_COMMIT" ]]; then
	git -C "$assets" fetch -q --depth 1 origin "$ASSETS_COMMIT"
	git -C "$assets" checkout -q --detach "$ASSETS_COMMIT"
fi
for fonte in "Noto Sans Regular" "Noto Sans Medium" "Noto Sans Italic"; do
	rm -rf "$WWW/mapas/arquivos/fontes/$fonte"
	cp -R --no-preserve=mode "$assets/fonts/$fonte" "$WWW/mapas/arquivos/fontes/"
done
install -m 644 "$assets/fonts/OFL.txt" "$WWW/mapas/arquivos/fontes/OFL.txt"
install -m 644 -t "$WWW/mapas/arquivos/sprites" "$assets"/sprites/v4/{light,dark}{,@2x}.{json,png}
echo "telas do app prontas em $WWW"
