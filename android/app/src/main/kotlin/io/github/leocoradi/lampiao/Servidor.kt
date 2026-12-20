package io.github.leocoradi.lampiao

import android.content.res.AssetManager
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import lampiao.nucleo.IA
import lampiao.nucleo.Kiwix
import lampiao.nucleo.Rede
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Responde, de dentro do app, tudo o que o WebView pede. Nada vai para a rede:
 *   https://app.lampiao/      telas (assets/www), /api/... (estado, catálogo, livros), mapas baixados (com Range)
 *   https://livros.lampiao/   conteúdo dos livros .zim, numa origem separada que não alcança o app
 * Qualquer outro endereço recebe 404: o WebView nunca sai para a internet.
 */
class Servidor(private val assets: AssetManager) {
    companion object {
        const val APP = "app.lampiao"
        const val LIVROS = "livros.lampiao"
        const val INICIO = "https://$APP/"

        private val CSP_APP = "default-src 'self'; img-src 'self' data: blob:; style-src 'self'; script-src 'self'; " +
            "worker-src 'self' blob:; connect-src 'self'; frame-src https://$LIVROS; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"
        // Os livros trazem HTML, CSS e às vezes scripts próprios: tudo da mesma origem, nada de fora.
        private val CSP_LIVROS = "default-src 'self' data: 'unsafe-inline'; script-src 'self' 'unsafe-inline'; frame-ancestors https://$APP; form-action 'none'"

        private val TIPOS = mapOf(
            "html" to "text/html", "js" to "text/javascript", "mjs" to "text/javascript", "css" to "text/css",
            "json" to "application/json", "svg" to "image/svg+xml", "png" to "image/png", "woff2" to "font/woff2",
            "pbf" to "application/x-protobuf", "pmtiles" to "application/octet-stream", "txt" to "text/plain",
        )
    }

    private fun resposta(status: Int, tipo: String, corpo: InputStream, extras: Map<String, String> = emptyMap(), csp: String? = CSP_APP): WebResourceResponse {
        val cab = HashMap<String, String>()
        cab["Cache-Control"] = "no-store"
        cab["X-Content-Type-Options"] = "nosniff"
        cab["Referrer-Policy"] = "no-referrer"
        if (csp != null) cab["Content-Security-Policy"] = csp
        cab.putAll(extras)
        val texto = tipo.startsWith("text/") || tipo == "application/json" || tipo == "image/svg+xml"
        val frase = when (status) { 200 -> "OK"; 206 -> "Partial Content"; 404 -> "Not Found"; 416 -> "Range Not Satisfiable"; else -> "Erro" }
        return WebResourceResponse(tipo, if (texto) "utf-8" else null, status, frase, cab, corpo)
    }

    private fun json(status: Int, dados: Any) = resposta(status, "application/json", ByteArrayInputStream(dados.toString().toByteArray()))
    private fun erro(status: Int, msg: String) = json(status, JSONObject().put("erro", msg))
    private fun vazio(status: Int = 404) = resposta(status, "text/plain", ByteArrayInputStream(ByteArray(0)))

    fun responder(pedido: WebResourceRequest): WebResourceResponse {
        val url = pedido.url
        if (url.scheme != "https") return vazio()
        return try {
            when (url.host) {
                APP -> app(url, pedido)
                LIVROS -> livro(url)
                else -> vazio()
            }.also { android.util.Log.d("Lampiao", "${pedido.method} ${url.host}${url.path} ${it.statusCode}") }
        } catch (e: Exception) {
            android.util.Log.w("Lampiao", "pedido ${url.path}", e)
            if (url.host == APP && url.path?.startsWith("/api/") == true) erro(500, e.message ?: "Erro no app.") else vazio(500)
        }
    }

    // ---------- origem do app ----------

    private fun app(url: Uri, pedido: WebResourceRequest): WebResourceResponse {
        val caminho = url.path ?: "/"
        if (pedido.method != "GET") return vazio(405)
        if (caminho.startsWith("/api/")) return api(caminho.removePrefix("/api/"), url)
        if (caminho.startsWith("/mapas/arquivos/")) {
            val nome = caminho.removePrefix("/mapas/arquivos/")
            // Bibliotecas, fontes e ícones do mapa vêm no app; áreas, locais e recortes, do que foi baixado.
            if (!nome.contains('/')) {
                if (!Regex("[a-z0-9][a-z0-9-]*\\.(pmtiles|json)").matches(nome)) return vazio()
                return arquivo(File(File(Lampiao.base(), "mapas"), nome), pedido.requestHeaders["Range"] ?: pedido.requestHeaders["range"])
            }
        }
        var rel = caminho.trimStart('/')
        if (rel.isEmpty() || rel.endsWith("/")) rel += "index.html"
        if (rel.split('/').any { it == ".." || it.isEmpty() }) return vazio()
        return try {
            val e = assets.open("www/" + URLDecoder.decode(rel, "UTF-8"))
            resposta(200, TIPOS[rel.substringAfterLast('.')] ?: "application/octet-stream", e)
        } catch (_: IOException) {
            vazio()
        }
    }

    /** Arquivo do disco, inteiro ou o pedaço do cabeçalho Range (o leitor de .pmtiles lê aos pedaços). */
    private fun arquivo(f: File, range: String?): WebResourceResponse {
        if (!f.isFile) return vazio()
        val tipo = TIPOS[f.extension] ?: "application/octet-stream"
        val total = f.length()
        val m = range?.let { Regex("bytes=(\\d*)-(\\d*)").matchEntire(it.trim()) }
        if (m == null) return resposta(200, tipo, FileInputStream(f), mapOf("Accept-Ranges" to "bytes", "Content-Length" to total.toString()))
        val (a, b) = m.destructured
        val inicio: Long
        val fim: Long
        if (a.isEmpty()) { // bytes=-N: os N últimos
            val n = b.toLongOrNull() ?: return vazio(416)
            inicio = maxOf(0, total - n); fim = total - 1
        } else {
            inicio = a.toLong(); fim = minOf(b.toLongOrNull() ?: (total - 1), total - 1)
        }
        if (inicio > fim || inicio >= total) return resposta(416, tipo, ByteArrayInputStream(ByteArray(0)), mapOf("Content-Range" to "bytes */$total"))
        val n = fim - inicio + 1
        // O WebView aplica o Range sozinho: pula `inicio` bytes do fluxo entregue (InputStreamReader::Seek no
        // Chromium). Por isso o fluxo começa no byte 0 do arquivo e termina no fim do pedaço; posicionado em
        // `inicio`, o pulo ia além do pedaço e o fetch falhava ("Failed to fetch", mapa cinza no celular).
        return resposta(206, tipo, Limitado(FileInputStream(f), fim + 1), mapOf(
            "Accept-Ranges" to "bytes", "Content-Range" to "bytes $inicio-$fim/$total", "Content-Length" to n.toString()))
    }

    /** Os primeiros [resta] bytes de [e]; pulo e bytes disponíveis também param no limite. */
    internal class Limitado(e: InputStream, private var resta: Long) : FilterInputStream(e) {
        override fun read(): Int = if (resta <= 0) -1 else super.read().also { if (it >= 0) resta-- }
        override fun skip(n: Long): Long = super.skip(minOf(n, resta)).also { if (it > 0) resta -= it }
        override fun available(): Int = minOf(super.available().toLong(), resta).toInt()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (resta <= 0) return -1
            val n = super.read(b, off, minOf(len.toLong(), resta).toInt())
            if (n > 0) resta -= n
            return n
        }
    }

    // ---------- API (só leitura; as ações vão pelo canal de mensagens) ----------

    private fun api(nome: String, url: Uri): WebResourceResponse = when (nome) {
        "estado" -> json(200, Lampiao.estado())
        "fora" -> json(200, IAFora.estado())
        "catalogo" -> json(200, catalogo())
        "cidades" -> cidades(url.getQueryParameter("q").orEmpty(), url.getQueryParameter("pais").orEmpty())
        "livros" -> json(200, JSONObject().put("livros", Lampiao.livros()))
        "sugerir" -> sugerir(url.getQueryParameter("q").orEmpty(), url.getQueryParameter("livro"))
        "ilustracao" -> url.getQueryParameter("livro")?.let { Lampiao.zim(it) }?.ilustracao()
            ?.let { resposta(200, "image/png", ByteArrayInputStream(it)) } ?: vazio()
        else -> erro(404, "Não encontrado.")
    }

    private fun sugerir(q: String, so: String?): WebResourceResponse {
        val texto = q.trim().take(200)
        if (texto.length < 2) return json(200, JSONObject().put("resultados", JSONArray()))
        val saida = JSONArray()
        val livros = Lampiao.livros()
        for (i in 0 until livros.length()) {
            val l = livros.getJSONObject(i)
            val id = l.getString("id")
            if (so != null && so != id) continue
            val z = Lampiao.zim(id) ?: continue
            for (e in z.sugerir(texto, if (so != null) 20 else 8)) {
                saida.put(JSONObject().put("livro", id).put("livroTitulo", l.getString("titulo")).put("titulo", e.titulo).put("caminho", z.caminhoDe(e)))
            }
        }
        return json(200, JSONObject().put("resultados", saida))
    }

    // Catálogo: consulta o Kiwix e o Hugging Face (com internet), guardado por 6 horas.
    private var catalogoCache: JSONObject? = null
    private var catalogoQuando = 0L

    @Synchronized
    private fun catalogo(): JSONObject {
        catalogoCache?.let { if (System.currentTimeMillis() - catalogoQuando < 6 * 3600_000) return it }
        val pool = Executors.newFixedThreadPool(6)
        try {
            val livros = Kiwix.CATALOGO.map { l -> l to pool.submit<Kiwix.Versao?> { Kiwix.versao(l.id) } }
            val modelos = IA.MODELOS.values.map { m -> m to pool.submit<IA.Arquivo> { IA.arquivo(m) } }
            var internet = false
            val ls = JSONArray(livros.map { (l, f) ->
                val o = JSONObject().put("id", l.id).put("grupo", l.grupo).put("nome", l.nome).put("descricao", l.descricao)
                try {
                    val v = f.get(40, TimeUnit.SECONDS)
                    internet = true
                    o.put("disponivel", v != null).put("tamanho", v?.tamanho ?: JSONObject.NULL).put("arquivo", v?.arquivo ?: JSONObject.NULL)
                } catch (_: Exception) {
                    o.put("disponivel", JSONObject.NULL).put("tamanho", JSONObject.NULL)
                }
            })
            val ms = JSONArray(modelos.map { (m, f) ->
                val o = JSONObject().put("chave", m.chave).put("nome", m.nome).put("gb", m.gb).put("ramGb", m.ramGb).put("descricao", m.descricao)
                runCatching { f.get(40, TimeUnit.SECONDS) }.getOrNull()?.let { internet = true; o.put("tamanho", it.tamanho) }
                o
            })
            val r = JSONObject().put("internet", internet).put("livros", ls).put("modelos", ms)
            if (internet) { catalogoCache = r; catalogoQuando = System.currentTimeMillis() }
            return r
        } finally {
            pool.shutdownNow()
        }
    }

    // Busca de cidades no Nominatim (OpenStreetMap): no máximo 1 por segundo, como pede a política de uso.
    private var ultimaBusca = 0L

    private fun cidades(q: String, pais: String): WebResourceResponse {
        val texto = q.trim().replace(Regex("\\s+"), " ").take(100)
        if (texto.length < 2) return erro(400, "Digite pelo menos 2 letras.")
        if (pais.isNotEmpty() && !Regex("[A-Z]{2}").matches(pais)) return erro(400, "País inválido.")
        synchronized(this) {
            val espera = 1000 - (System.currentTimeMillis() - ultimaBusca)
            if (espera > 0) Thread.sleep(espera)
            ultimaBusca = System.currentTimeMillis()
        }
        val parametros = "q=" + URLEncoder.encode(texto, "UTF-8") + "&format=jsonv2&limit=8&featureType=settlement&accept-language=pt-BR,pt" +
            (if (pais.isNotEmpty()) "&countrycodes=" + pais.lowercase() else "")
        val lista = try {
            JSONArray(Rede.texto("https://nominatim.openstreetmap.org/search?$parametros", 1024 * 1024))
        } catch (_: IOException) {
            return erro(502, "A busca de cidades não respondeu. O celular está com internet?")
        }
        val saida = JSONArray()
        for (i in 0 until lista.length()) {
            val x = lista.optJSONObject(i) ?: continue
            val bb = x.optJSONArray("boundingbox") ?: continue
            val (s, n, o, l) = (0..3).map { bb.optString(it).toDoubleOrNull() ?: Double.NaN }
            if (listOf(s, n, o, l).any { it.isNaN() }) continue
            val nome = x.optString("name").ifEmpty { x.optString("display_name").substringBefore(',') }.take(60)
            fun r(v: Double) = Math.round(v * 1e4) / 1e4
            saida.put(JSONObject().put("nome", nome).put("detalhe", x.optString("display_name").take(200))
                .put("caixa", JSONArray(listOf(r(o), r(s), r(l), r(n))))
                .put("grande", l - o > lampiao.nucleo.Escolhas.CIDADE_GRAUS || n - s > lampiao.nucleo.Escolhas.CIDADE_GRAUS))
        }
        return json(200, JSONObject().put("cidades", saida))
    }

    // ---------- origem dos livros ----------

    private fun livro(url: Uri): WebResourceResponse {
        val partes = (url.encodedPath ?: "/").trimStart('/').split('/', limit = 2)
        val id = URLDecoder.decode(partes[0], "UTF-8")
        val z = Lampiao.zim(id) ?: return resposta(404, "text/plain", ByteArrayInputStream(ByteArray(0)), csp = CSP_LIVROS)
        // Cada pedaço do caminho vem escapado; "+" é sinal de mais, não espaço.
        val caminho = (partes.getOrNull(1) ?: "").split('/').joinToString("/") { Uri.decode(it) }
        val e = (if (caminho.isEmpty()) z.paginaInicial() else z.item(caminho))
            ?: return resposta(404, "text/html", ByteArrayInputStream("<!doctype html><meta charset=utf-8><p>Artigo não encontrado neste livro.".toByteArray()), csp = CSP_LIVROS)
        val tipo = (e.mime ?: "application/octet-stream").substringBefore(';').trim()
        return resposta(200, tipo, ByteArrayInputStream(z.conteudo(e)), csp = CSP_LIVROS,
            extras = mapOf("Cache-Control" to "max-age=3600"))
    }
}
