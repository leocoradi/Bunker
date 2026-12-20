package lampiao.nucleo

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Downloads do app: com tempo limite, novas tentativas, retomada do ponto em que parou e conferência SHA-256. */
object Rede {
    const val AGENTE = "Lampiao-app/1 (+https://github.com/leocoradi/Bunker)"
    private const val CONECTAR_MS = 20_000
    private const val LER_MS = 60_000

    class Cancelado : IOException("cancelado")
    class Falha(msg: String) : IOException(msg)

    /** Lê o corpo inteiro (páginas pequenas: listas, somas, JSON). Limite de [maximo] bytes. */
    fun texto(url: String, maximo: Int = 8 * 1024 * 1024, cabecalhos: Map<String, String> = emptyMap()): String =
        tentar { abrir(url, cabecalhos).use { c -> String(c.corpo.lerAte(maximo), Charsets.UTF_8) } }

    /** Tamanho do arquivo (cabeçalho Content-Length de um HEAD), ou null se o servidor não disser. */
    fun tamanho(url: String): Long? = tentar {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "HEAD"
            configurar(c)
            if (c.responseCode !in 200..299) throw Falha("$url respondeu ${c.responseCode}")
            c.contentLengthLong.takeIf { it > 0 }
        } finally {
            c.disconnect()
        }
    }

    /** Pedaço [pos, pos + n) do arquivo remoto (pedido com Range; o servidor precisa responder 206). */
    fun pedaco(url: String, pos: Long, n: Int): ByteArray = tentar {
        abrir(url, mapOf("Range" to "bytes=$pos-${pos + n - 1}")).use { c ->
            if (c.codigo != 206) throw Falha("$url não aceitou pedido por partes (respondeu ${c.codigo})")
            val b = c.corpo.lerAte(n)
            if (b.size != n) throw Falha("$url mandou ${b.size} de $n bytes")
            b
        }
    }

    fun origemHttp(url: String) = Pmtiles.Origem { pos, n -> pedaco(url, pos, n) }

    /**
     * Baixa [url] para [destino]. Com [sha256], pula o que já está baixado e conferido, retoma um download
     * interrompido (arquivo .parcial) e só entrega o arquivo depois de conferir a soma.
     * [progresso] recebe (bytes feitos, total ou -1); [cancelado] é consultado a cada pedaço.
     */
    fun baixar(
        url: String,
        destino: File,
        sha256: String?,
        cancelado: () -> Boolean = { false },
        progresso: (Long, Long) -> Unit = { _, _ -> },
        conferindo: () -> Unit = {},
    ) {
        if (sha256 != null && destino.exists() && soma(destino, cancelado) == sha256) return
        val parcial = File(destino.path + ".parcial")
        if (sha256 == null) parcial.delete()
        tentar(vezes = 5) {
            val ja = if (parcial.exists()) parcial.length() else 0L
            val c = abrir(url, if (ja > 0) mapOf("Range" to "bytes=$ja-") else emptyMap())
            c.use {
                val continua = ja > 0 && c.codigo == 206
                if (c.codigo == 416 && ja > 0) return@tentar // já veio inteiro: confere abaixo
                if (c.codigo !in 200..299) throw Falha("$url respondeu ${c.codigo}")
                val inicio = if (continua) ja else 0L
                val total = c.conexao.contentLengthLong.let { if (it > 0) it + inicio else -1L }
                FileOutputStream(parcial, continua).use { saida ->
                    val buf = ByteArray(256 * 1024)
                    var feito = inicio
                    var avisado = 0L
                    while (true) {
                        if (cancelado()) throw Cancelado()
                        val n = c.corpo.read(buf)
                        if (n < 0) break
                        saida.write(buf, 0, n)
                        feito += n
                        if (feito - avisado >= 1 shl 20) { progresso(feito, total); avisado = feito }
                    }
                    saida.fd.sync()
                    progresso(feito, total)
                    if (total > 0 && feito != total) throw Falha("download incompleto: $feito de $total bytes")
                }
            }
        }
        if (sha256 != null) {
            conferindo()
            val s = soma(parcial, cancelado)
            if (s != sha256) {
                parcial.delete()
                throw Falha("o arquivo baixado não confere (SHA-256). Tente de novo.")
            }
        }
        destino.delete()
        if (!parcial.renameTo(destino)) throw Falha("não consegui trocar ${destino.name}")
    }

    fun soma(f: File, cancelado: () -> Boolean = { false }): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { e ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                if (cancelado()) throw Cancelado()
                val n = e.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // ---------- conexão ----------

    class Resposta(val conexao: HttpURLConnection) : AutoCloseable {
        val codigo = conexao.responseCode
        val corpo: InputStream get() = if (codigo >= 400) (conexao.errorStream ?: java.io.ByteArrayInputStream(ByteArray(0))) else conexao.inputStream
        override fun close() = conexao.disconnect()
    }

    private fun configurar(c: HttpURLConnection) {
        c.connectTimeout = CONECTAR_MS
        c.readTimeout = LER_MS
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", AGENTE)
    }

    private fun abrir(url: String, cabecalhos: Map<String, String>): Resposta {
        var atual = url
        // HttpURLConnection não segue redirecionamento de http para https: segue aqui, até 5 vezes.
        repeat(6) {
            if (!atual.startsWith("https://") && !atual.startsWith("http://")) throw Falha("endereço inválido: $atual")
            val c = URL(atual).openConnection() as HttpURLConnection
            configurar(c)
            cabecalhos.forEach(c::setRequestProperty)
            val r = Resposta(c)
            if (r.codigo in 301..308 && r.codigo != 304) {
                val para = c.getHeaderField("Location")
                r.close()
                if (para == null) throw Falha("$atual redirecionou sem destino")
                atual = URL(URL(atual), para).toString()
                return@repeat
            }
            if (r.codigo >= 400 && r.codigo != 416) {
                r.close()
                throw Falha("$atual respondeu ${r.codigo}")
            }
            return r
        }
        throw Falha("redirecionamentos demais a partir de $url")
    }

    /** Erro em frase para a tela. */
    fun explicar(x: Exception): String = when (x) {
        is java.net.UnknownHostException -> {
            val servidor = Regex("\"([^\"]+)\"").find(x.message ?: "")?.groupValues?.get(1) ?: x.message
            "Sem internet: o celular não achou o servidor $servidor. Confira a conexão e tente de novo."
        }
        is java.net.SocketTimeoutException -> "A conexão parou de responder. Tente de novo."
        else -> x.message ?: x::class.java.simpleName
    }

    /** Repete [bloco] em falha de rede, esperando 2, 4, 8... segundos. Cancelamento não repete. */
    fun <T> tentar(vezes: Int = 3, bloco: () -> T): T {
        var espera = 2000L
        var ultimo: IOException? = null
        repeat(vezes) {
            try {
                return bloco()
            } catch (e: Cancelado) {
                throw e
            } catch (e: IOException) {
                ultimo = e
                if (it < vezes - 1) {
                    Thread.sleep(espera)
                    espera *= 2
                }
            }
        }
        throw ultimo!!
    }
}

/** Lê até [maximo] bytes (sem readNBytes, que só existe no Android 13+). */
internal fun InputStream.lerAte(maximo: Int): ByteArray {
    val saida = java.io.ByteArrayOutputStream(minOf(maximo, 64 * 1024))
    val buf = ByteArray(64 * 1024)
    while (saida.size() < maximo) {
        val n = read(buf, 0, minOf(buf.size, maximo - saida.size()))
        if (n < 0) break
        saida.write(buf, 0, n)
    }
    return saida.toByteArray()
}
