# App Lampião para Android

O Lampião de bolso: biblioteca, mapas e IA no próprio celular ou tablet, sem o PC e sem internet depois dos downloads. O uso está no [manual](../docs/manual.md#12-app-para-celular); a arquitetura, na [arquitetura](../docs/arquitetura.md#app-para-celular). Este arquivo é para quem compila e mexe no código.

## Partes

| Pasta | O que tem |
|---|---|
| `nucleo/` | Kotlin puro, testável no PC: leitor de ZIM, recorte de PMTiles, downloads com retomada e SHA-256, catálogo do Kiwix, locais do mapa, escolhas da instalação, consulta à biblioteca e servidor MCP |
| `app/src/main/kotlin` | O app: tela com WebView, servidor interno das páginas, serviço de downloads, IA no celular e IA de fora |
| `app/src/main/assets/www` | As telas (HTML, CSS e JavaScript sem framework) |
| `app/src/main/cpp` | Ponte JNI para o llama.cpp (baixado pelo CMake na compilação, versão fixa pelo commit) |
| `preparar-web.sh` | Copia do painel do PC o estilo, os logos e a página de mapas, e baixa as bibliotecas do mapa e a fonte Inter com SHA-256 conferido. Roda sozinho antes de cada compilação |
| `gerar-regioes.py` | Gera `instalar/regioes.json` (países e estados com os limites) a partir do Natural Earth. Só precisa rodar de novo para atualizar fronteiras |

## Compilar

O [GitHub Actions](../.github/workflows/android.yml) testa o núcleo e compila o APK em todo PR que mexe em `android/`. O APK fica nos artefatos da execução (`lampiao-apk`, 30 dias). Na `main`, com a chave do projeto configurada, o job `publicar` cria o lançamento `app-v<número>` com o `lampiao.apk`, que o app instalado encontra em Configurações. O `versionCode` é o número da execução (`LAMPIAO_VERSAO`); compilado fora do Actions, vale 1.

Na sua máquina, com o Android SDK (e o NDK, que o Gradle instala) e o JDK 17:

```fish
cd android
./gradlew :app:assembleRelease
```

Sem o SDK, o Gradle só enxerga o `nucleo` e os testes dele rodam assim:

```fish
./gradlew :nucleo:test
```

Os testes completos precisam dos arquivos de exemplo, que não ficam no repositório: veja o passo "Dados dos testes" do workflow. Sem `LAMPIAO_TESTE_DADOS`, os testes que dependem deles passam sem conferir nada.

## Assinatura

Sem chave configurada, o APK sai assinado com uma chave de depuração descartável, diferente a cada compilação: instala, mas a versão seguinte não instala por cima (é preciso desinstalar, e isso apaga o conteúdo baixado). Para atualizar sem perder nada, gere uma chave uma vez e guarde uma cópia fora do computador:

```fish
keytool -genkeypair -keystore lampiao.jks -alias lampiao -keyalg RSA -keysize 4096 -validity 36500
```

No repositório, em Settings, Secrets and variables, Actions, crie `LAMPIAO_CHAVE` com o arquivo em base64 (`base64 -w0 lampiao.jks`) e `LAMPIAO_CHAVE_SENHA` com a senha. Perder a chave impede atualizar o app já instalado. Para publicar a primeira versão logo depois de criar a chave, rode o workflow `android` na `main` pela aba Actions ("Run workflow").
