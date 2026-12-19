#!/usr/bin/env bash
# Teste de fumaça do APK no emulador (Actions): instala, abre, espera a primeira tela da instalação aparecer
# e confere que o app não caiu. A captura de tela vai para o log em base64 (entre as marcas TELA-INICIO/FIM).
# Uso: bash abrir-no-emulador.sh PASTA_DO_APK
set -euo pipefail

PACOTE=io.github.leocoradi.lampiao
apk=$(ls "$1"/*.apk)
adb install -r "$apk"
adb logcat -c
adb logcat -v threadtime > logcat.txt &
leitor=$!
adb shell am start -W -n "$PACOTE/.Principal"
sleep 3
pid=$(adb shell pidof "$PACOTE" || true)
echo "pid do app: ${pid:-nenhum}"

achou=0
for _ in $(seq 1 30); do
	sleep 2
	if adb shell uiautomator dump /sdcard/tela.xml >/dev/null 2>&1 && grep -q 'Lampião no celular' < <(adb shell cat /sdcard/tela.xml); then
		achou=1
		break
	fi
done

adb exec-out screencap -p > tela.png
echo "TELA-INICIO"; base64 -w0 tela.png; echo; echo "TELA-FIM"
kill "$leitor" || true
echo "--- logcat do app e de quedas ---"
grep -E " ${pid:-sem-pid} .* (Lampiao|chromium|AndroidRuntime|DEBUG)|FATAL|F DEBUG" logcat.txt | head -n 300 || true
echo "--- fim do processo e do WebView ---"
grep -iE "lampiao.*(died|kill|anr|crash|finish|remov|low ?mem)|(died|kill|anr|crash|finish|lowmemory|lmkd).*lampiao|sandboxed_process|render(er)? process|cr_AwBrowserTerm|cr_.*crash|lowmemorykiller|lmkd" logcat.txt | head -n 80 || true
echo "--- textos na tela ---"
grep -oE 'text="[^"]+"' < <(adb shell cat /sdcard/tela.xml) | head -n 60 || true

if grep -q "Process: $PACOTE" < <(adb logcat -d); then
	echo "o app caiu" >&2
	exit 1
fi
adb shell pidof "$PACOTE" >/dev/null || { echo "o app não está rodando" >&2; exit 1; }
((achou)) || { echo "a primeira tela da instalação não apareceu" >&2; exit 1; }
echo "ok: a instalação abriu"
