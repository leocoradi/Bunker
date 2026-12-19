#!/usr/bin/env bash
# Teste de fumaça do APK no emulador (Actions): instala, abre, espera a primeira tela da instalação aparecer
# e confere que o app não caiu. A captura de tela vai para o log em base64 (entre as marcas TELA-INICIO/FIM).
# Uso: bash abrir-no-emulador.sh PASTA_DO_APK
set -euo pipefail

PACOTE=io.github.leocoradi.lampiao
apk=$(ls "$1"/*.apk)
adb install -r "$apk"
adb logcat -c
adb shell am start -W -n "$PACOTE/.Principal"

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
adb logcat -d > logcat.txt
grep -iE "lampiao|AndroidRuntime|DEBUG|libc|ActivityManager|ActivityTaskManager|chromium|cr_" logcat.txt | tail -n 200 || true

if grep -q "Process: $PACOTE" < <(adb logcat -d); then
	echo "o app caiu" >&2
	exit 1
fi
adb shell pidof "$PACOTE" >/dev/null || { echo "o app não está rodando" >&2; exit 1; }
((achou)) || { echo "a primeira tela da instalação não apareceu" >&2; exit 1; }
echo "ok: a instalação abriu"
