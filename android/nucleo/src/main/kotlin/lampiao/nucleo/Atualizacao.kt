package lampiao.nucleo

import org.json.JSONObject

/**
 * Versões novas do app, publicadas pelo Actions como lançamento do GitHub (etiqueta app-v<versionCode>,
 * arquivo lampiao.apk). O SHA-256 vem do campo "digest" que o GitHub calcula para cada arquivo do lançamento;
 * sem ele, a versão é ignorada. O Android ainda recusa a instalação se a assinatura não for a do app instalado.
 */
object Atualizacao {
    const val ENDERECO = "https://api.github.com/repos/leocoradi/Bunker/releases/latest"
    const val ARQUIVO = "lampiao.apk"
    private const val DOWNLOADS = "https://github.com/leocoradi/Bunker/releases/download/"

    class Lancamento(val codigo: Long, val nome: String, val url: String, val sha256: String, val tamanho: Long, val notas: String)

    /** Lê a resposta da API de lançamentos; null se não for uma versão do app conferível. */
    fun ler(json: String): Lancamento? {
        val r = JSONObject(json)
        val codigo = Regex("app-v(\\d{1,9})").matchEntire(r.optString("tag_name"))?.groupValues?.get(1)?.toLong() ?: return null
        val arquivos = r.optJSONArray("assets") ?: return null
        val a = (0 until arquivos.length()).mapNotNull { arquivos.optJSONObject(it) }.firstOrNull { it.optString("name") == ARQUIVO } ?: return null
        val sha = a.optString("digest").removePrefix("sha256:").lowercase()
        val url = a.optString("browser_download_url")
        if (!Regex("[0-9a-f]{64}").matches(sha) || !url.startsWith(DOWNLOADS)) return null
        return Lancamento(codigo, r.optString("name").ifBlank { "versão $codigo" }.take(80), url, sha, a.optLong("size"), r.optString("body").take(2000))
    }

    /** O último lançamento; null se não há nenhum publicado (a API responde 404) ou se ele não dá para conferir. */
    fun buscar(): Lancamento? = try {
        ler(Rede.texto(ENDERECO, 1 shl 20, mapOf("Accept" to "application/vnd.github+json")))
    } catch (e: Rede.Falha) {
        if (e.message?.endsWith("respondeu 404") == true) null else throw e
    }

    /** Situação para a tela: "sem-versao" (nada publicado que o app consiga conferir), "disponivel" ou "em-dia". */
    fun comparar(l: Lancamento?, instalado: Long): String = when {
        l == null -> "sem-versao"
        l.codigo > instalado -> "disponivel"
        else -> "em-dia"
    }
}
