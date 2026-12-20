package io.github.leocoradi.lampiao

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.view.WindowInsets
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.window.OnBackInvokedDispatcher
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import lampiao.nucleo.Escolhas
import lampiao.nucleo.Instalador
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/** A única tela: um WebView com as páginas de assets/www, servidas pelo [Servidor] sem sair para a rede. */
class Principal : Activity() {
    private lateinit var web: WebView
    private lateinit var servidor: Servidor

    /** Tema escolhido nas Configurações: troca o modo noturno só deste app (e o prefers-color-scheme das telas). */
    override fun attachBaseContext(base: Context) {
        Lampiao.iniciar(base)
        val noite = when (Lampiao.tema) { "claro" -> Configuration.UI_MODE_NIGHT_NO; "escuro" -> Configuration.UI_MODE_NIGHT_YES; else -> null }
        if (noite == null) return super.attachBaseContext(base)
        val c = Configuration(base.resources.configuration)
        c.uiMode = (c.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or noite
        super.attachBaseContext(base.createConfigurationContext(c))
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(salvo: Bundle?) {
        super.onCreate(salvo)
        Lampiao.iniciar(this)
        servidor = Servidor(assets)

        web = WebView(this)
        web.setBackgroundColor(getColor(R.color.superficie))
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            builtInZoomControls = true
            displayZoomControls = false
        }
        // As páginas têm tema escuro próprio (prefers-color-scheme); o escurecimento automático estragaria as cores.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(web.settings, false)
        }
        web.webViewClient = Cliente()
        // Erros de JavaScript das telas vão para o logcat (adb logcat -s Lampiao), para achar defeito sem depurador.
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                android.util.Log.i("Lampiao", "tela: ${m.messageLevel()} ${m.message()} (${m.sourceId()}:${m.lineNumber()})")
                return true
            }
        }

        // Canal das ações (começar downloads, parar...). Só a origem do app recebe o objeto; os livros, não.
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            web.loadData("<p style='font:18px sans-serif;padding:24px'>Atualize o “Android System WebView” na Play Store para usar o Lampião.</p>", "text/html", "utf-8")
            setContentView(web)
            return
        }
        WebViewCompat.addWebMessageListener(web, "lampiao", setOf("https://${Servidor.APP}")) { _, mensagem, _, principal, resposta ->
            if (principal) receber(mensagem.data ?: "", resposta)
        }

        // Tela de ponta a ponta (obrigatória no Android 15+): o conteúdo desvia das barras e do teclado.
        // O WebView não respeita padding no conteúdo: quem desvia das barras é a moldura em volta dele.
        val moldura = FrameLayout(this)
        moldura.setBackgroundColor(getColor(R.color.superficie))
        moldura.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        moldura.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val m = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                v.setPadding(m.left, m.top, m.right, m.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            // Já aplicado aqui: o WebView não recebe de novo (senão a página somaria a margem duas vezes).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) WindowInsets.CONSUMED else @Suppress("DEPRECATION") insets.consumeSystemWindowInsets()
        }
        setContentView(moldura)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        } else {
            window.setDecorFitsSystemWindows(false)
        }
        window.statusBarColor = Color.TRANSPARENT

        // Voltar: volta uma página; na primeira, sai do app.
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { voltar() }
        }

        // Recriada antes de a página carregar, o estado salvo vem vazio: aí começa do início.
        if (salvo == null || web.restoreState(salvo) == null) web.loadUrl(Servidor.INICIO)
        if (salvo == null && !Downloads.rodando) Atualizador.talvezProcurar(this)
    }

    private fun voltar() {
        if (::web.isInitialized && web.canGoBack()) web.goBack() else finish()
    }

    @Deprecated("Só até o Android 12; do 13 em diante usa OnBackInvokedCallback.")
    override fun onBackPressed() = voltar()

    override fun onSaveInstanceState(estado: Bundle) {
        super.onSaveInstanceState(estado)
        if (::web.isInitialized) runCatching { web.saveState(estado) }
    }

    override fun onDestroy() {
        if (isFinishing) IAFora.desligar()
        if (::web.isInitialized) runCatching { web.destroy() }
        super.onDestroy()
    }

    private inner class Cliente : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, pedido: WebResourceRequest): WebResourceResponse = servidor.responder(pedido)

        /** O processo que desenha a página caiu (falta de memória, por exemplo): sem isto, o Android fecha o app junto. */
        override fun onRenderProcessGone(view: WebView, detalhe: RenderProcessGoneDetail): Boolean {
            android.util.Log.w("Lampiao", "WebView caiu (travou: ${detalhe.didCrash()}); recriando a tela")
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
            recreate()
            return true
        }

        /** Links para fora (fonte de um livro, site de um mapa) abrem no navegador, nunca dentro do app. */
        override fun shouldOverrideUrlLoading(view: WebView, pedido: WebResourceRequest): Boolean {
            val u = pedido.url
            if (u.scheme == "https" && (u.host == Servidor.APP || u.host == Servidor.LIVROS)) return false
            if (pedido.isForMainFrame && u.scheme in setOf("http", "https", "mailto", "geo", "tel")) {
                try { startActivity(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE)) } catch (_: ActivityNotFoundException) {}
            }
            return true
        }
    }

    // ---------- ações vindas das telas ----------

    private fun receber(texto: String, resposta: JavaScriptReplyProxy) {
        val pedido = runCatching { JSONObject(texto) }.getOrNull() ?: return
        val id = pedido.opt("id")
        fun responder(conteudo: JSONObject) = runOnUiThread {
            runCatching { resposta.postMessage(conteudo.put("id", id).toString()) }
        }
        thread(name = "lampiao-acao") {
            try {
                val r: Any = when (pedido.optString("acao")) {
                    "comecar" -> comecar(pedido)
                    "parar" -> { Downloads.parar(); true }
                    "medir-mapas" -> medirMapas(pedido)
                    "configuracoes" -> configuracoes()
                    "tema" -> { Lampiao.tema = pedido.optString("tema"); runOnUiThread { recreate() }; true }
                    "atualizar-sozinho" -> { Lampiao.atualizarSozinho = pedido.optBoolean("ligado"); true }
                    "atualizar-procurar" -> Atualizador.procurar(this)
                    "atualizar-instalar" -> Atualizador.instalar(this)
                    "perguntar" -> {
                        if (Downloads.rodando) throw IllegalStateException("Espere os downloads terminarem para usar a IA.")
                        IALocal.perguntar(this, pedido.optJSONArray("mensagens") ?: JSONArray(), pedido.optBoolean("consultar", true)) { p ->
                            responder(JSONObject().put("parcial", p))
                        }
                    }
                    "parar-ia" -> { IALocal.parar.set(true); true }
                    "fora-ligar" -> { IAFora.ligar(); IAFora.estado() }
                    "fora-desligar" -> { IAFora.desligar(); IAFora.estado() }
                    "fora-trocar-codigo" -> { IAFora.trocarCodigo(); IAFora.estado() }
                    else -> throw IllegalArgumentException("Ação desconhecida.")
                }
                responder(JSONObject().put("resposta", r))
            } catch (e: Exception) {
                responder(JSONObject().put("erro", e.message ?: "Erro no app."))
            }
        }
    }

    /** Confere as escolhas, troca de armazenamento se pedido e liga o serviço de downloads. */
    private fun comecar(pedido: JSONObject): Boolean {
        if (Downloads.rodando) throw IllegalStateException("Já há downloads em andamento.")
        val bruto = pedido.optJSONObject("escolhas") ?: throw Escolhas.Invalida("Faltam as escolhas.")
        val escolhas = Escolhas.ler(bruto, Lampiao.regioes)
        val volumes = Lampiao.volumes()
        val novo = pedido.optInt("armazenamento", Lampiao.volumeEscolhido)
        if (volumes.none { it.id == novo }) throw Escolhas.Invalida("Esse armazenamento não está disponível.")
        val antigo = volumes.firstOrNull { it.id == Lampiao.volumeEscolhido }
        if (antigo != null && antigo.id != novo) {
            // Mudou de lugar: o conteúdo antigo sai para não ocupar espaço duas vezes.
            Lampiao.fecharLivros()
            apagarConteudo(antigo.pasta)
        }
        Lampiao.volumeEscolhido = novo
        Lampiao.escolhas = escolhas.json()
        Lampiao.tarefa = null
        pedirNotificacoes()
        Downloads.comecar(this)
        return true
    }

    private fun configuracoes(): JSONObject {
        val (codigo, nome) = Atualizador.versao(this)
        return JSONObject().put("tema", Lampiao.tema).put("atualizarSozinho", Lampiao.atualizarSozinho)
            .put("versao", nome).put("codigo", codigo).put("atualizacao", Atualizador.estado)
    }

    /** Bytes que os mapas escolhidos vão ocupar, para o resumo antes de baixar. */
    private fun medirMapas(pedido: JSONObject): Long {
        val bruto = JSONObject().put("ia", "nenhuma").put("mapas", pedido.optJSONObject("mapas") ?: throw Escolhas.Invalida("Faltam os mapas."))
        val mapas = Escolhas.ler(bruto, Lampiao.regioes).mapas!!
        return Instalador(cacheDir, Lampiao.regioes, {}).medirMapas(mapas)
    }

    private fun pedirNotificacoes() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            runOnUiThread { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }
        }
    }
}
