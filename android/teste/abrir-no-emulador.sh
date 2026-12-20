#!/usr/bin/env bash
# Teste do APK no emulador (Actions): instala, abre e anda pelos três primeiros passos da instalação
# (início, biblioteca com o catálogo do Kiwix, mapas), sem começar downloads. Com PASTA_DO_MAPA (recortes
# .pmtiles e areas.json), copia os mapas para o app e abre a página de mapas. Confere que o app não caiu.
# As capturas de tela vão para o log em base64, entre as marcas TELA-INICIO <nome> e TELA-FIM.
# Uso: bash abrir-no-emulador.sh PASTA_DO_APK [PASTA_DO_MAPA]
set -euo pipefail

PACOTE=io.github.leocoradi.lampiao
apk=$(ls "$1"/*.apk)
adb install -r "$apk"
adb logcat -c
adb logcat -v threadtime > logcat.txt &
leitor=$!

tela() { adb shell uiautomator dump /sdcard/tela.xml >/dev/null 2>&1 && adb shell cat /sdcard/tela.xml; }

# esperar TEXTO [SEGUNDOS]: espera um elemento cujo texto contém TEXTO.
esperar() {
	local fim=$((SECONDS + ${2:-60}))
	while ((SECONDS < fim)); do
		if grep -qF "$1" < <(tela || true); then return 0; fi
		sleep 2
	done
	echo "não apareceu na tela: $1" >&2
	return 1
}

# tocar TEXTO: toca no centro do elemento com esse texto exato.
tocar() {
	local caixa
	caixa=$(grep -oE "text=\"$1\"[^>]*bounds=\"\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]\"" < <(tela) | head -n 1 | grep -oE '[0-9]+' | tail -n 4 | tr '\n' ' ')
	[[ -n $caixa ]] || { echo "não achei para tocar: $1" >&2; return 1; }
	read -r x1 y1 x2 y2 <<< "$caixa"
	adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2))
}

foto() {
	adb exec-out screencap -p > "$1.png"
	echo "TELA-INICIO $1"; base64 -w0 "$1.png"; echo; echo "TELA-FIM"
}

relatorio() {
	kill "$leitor" 2>/dev/null || true
	echo "--- logcat do app e de quedas ---"
	grep -E " ${pid:-sem-pid} .* (Lampiao|chromium|AndroidRuntime|DEBUG)|FATAL|F DEBUG" logcat.txt | head -n 300 || true
	echo "--- fim do processo e do WebView ---"
	grep -iE "lampiao.*(died|kill|anr|crash|remov|low ?mem)|(died|kill|anr|crash|lowmemory).*lampiao|render(er)? process|cr_.*crash|lowmemorykiller" logcat.txt | head -n 80 || true
	echo "--- textos na tela ---"
	grep -oE 'text="[^"]+"' < <(tela || true) | head -n 60 || true
}
trap relatorio EXIT

adb shell am start -W -n "$PACOTE/.Principal"
sleep 3
pid=$(adb shell pidof "$PACOTE" || true)
echo "pid do app: ${pid:-nenhum}"

esperar "Lampião no celular" 90
foto inicio
tocar "Continuar"
esperar "Passo 2 de 5"
esperar " GB" 90 # tamanhos vindos do catálogo do Kiwix (precisa de internet no emulador)
foto biblioteca
tocar "Continuar"
esperar "Passo 3 de 5"
foto mapas

mapa=${2:-}
if [[ -n $mapa && -f $mapa/areas.json ]]; then
	destino=/sdcard/Android/data/$PACOTE/files/conteudo/mapas
	adb shell mkdir -p "$destino"
	adb push "$mapa/." "$destino/"
	adb shell am force-stop "$PACOTE"
	adb shell am start -W -n "$PACOTE/.Principal"
	sleep 3
	pid=$(adb shell pidof "$PACOTE" || true)
	esperar "Herzegovina" 60
	foto inicio-com-mapas
	antes=$(wc -l < logcat.txt)
	tocar "Mapas"
	sleep 25 # a página carrega o MapLibre e os tiles
	foto pagina-de-mapas
	if tail -n "+$antes" logcat.txt | grep -F "tela: ERROR"; then
		mapa_falhou=1
	fi
	# Com os tiles lidos, o MapLibre pede as fontes dos nomes (.pbf): sem esses pedidos, o mapa ficou vazio.
	fontes=$(tail -n "+$antes" logcat.txt | grep -c "\.pbf 200" || true)
	echo "fontes do mapa pedidas: $fontes"
	((fontes > 0)) || mapa_falhou=1
	echo "--- console da página ---"
	grep -F "tela:" logcat.txt | tail -n 60 || true
	echo "--- pedidos de mapas ---"
	grep -E "Lampiao.*(mapas|fontes|sprites)" logcat.txt | grep -v "tela:" | tail -n 60 || true

	# A mesma página com a amostra oficial do PMTiles (Florença): separa defeito do arquivo de defeito do WebView.
	if curl -fsSL --max-time 60 -o florenca.pmtiles "https://github.com/protomaps/PMTiles/raw/main/spec/v3/protomaps(vector)ODbL_firenze.pmtiles"; then
		adb push florenca.pmtiles "$destino/florenca.pmtiles"
		echo '[{"nome":"Florença","arquivo":"florenca.pmtiles"}]' > areas-florenca.json
		adb push areas-florenca.json "$destino/areas.json"
		adb shell am force-stop "$PACOTE"
		adb logcat -c
		adb shell am start -W -n "$PACOTE/.Principal"
		sleep 3
		pid=$(adb shell pidof "$PACOTE" || true)
		esperar "Florença" 60
		tocar "Mapas"
		sleep 25
		foto pagina-florenca
		echo "--- console da página (Florença) ---"
		grep -F "tela:" logcat.txt | tail -n 30 || true
	fi
fi

if [[ -n ${mapa_falhou:-} ]]; then
	echo "a página de mapas não carregou os tiles do recorte real (ver console acima)" >&2
	exit 1
fi
if grep -q "Process: $PACOTE" logcat.txt; then
	echo "o app caiu" >&2
	exit 1
fi
adb shell pidof "$PACOTE" >/dev/null || { echo "o app não está rodando" >&2; exit 1; }
echo "ok: a instalação abriu e os passos 1 a 3 funcionaram${mapa:+; página de mapas aberta}"
