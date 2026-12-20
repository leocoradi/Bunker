package lampiao.nucleo

/**
 * Catálogo de livros (.zim) que a instalação oferece e a resolução da versão mais recente de cada um
 * no servidor do Kiwix, como o lampiao-baixar do PC: lista a pasta, pega o arquivo de data mais nova,
 * o tamanho (HEAD) e o SHA-256 publicado ao lado (<arquivo>.sha256).
 * Se o servidor oficial não responder (já aconteceu de o celular não achar o endereço), usa um espelho oficial
 * do Kiwix (https://ftp.fau.de/kiwix/mirrors.html). O espelho não publica SHA-256: aí a conferência é o MD5
 * que o próprio .zim guarda (Zim.confere).
 */
object Kiwix {
    val SERVIDORES = listOf("https://download.kiwix.org/zim", "https://ftp.fau.de/kiwix/zim")

    /** [grupo] "wikipedia": escolha única entre as Wikipédias gerais. */
    class Livro(val id: String, val grupo: String, val nome: String, val descricao: String)

    val CATALOGO = listOf(
        Livro("wikipedia_pt_all_nopic", "wikipedia", "Wikipédia completa, sem imagens",
            "Todos os artigos em português, só o texto. A escolha da maioria."),
        Livro("wikipedia_pt_all_maxi", "wikipedia", "Wikipédia completa, com imagens",
            "Todos os artigos com as imagens. Ocupa várias vezes mais espaço."),
        Livro("wikipedia_pt_top_mini", "wikipedia", "Wikipédia resumida",
            "Só a introdução dos artigos mais lidos. Para pouco espaço livre."),
        Livro("wikipedia_pt_medicine_maxi", "", "Medicina",
            "Artigos de saúde e medicina da Wikipédia, com imagens."),
        Livro("wikibooks_pt_all_maxi", "", "Wikilivros",
            "Livros didáticos e manuais abertos, em português."),
        Livro("ifixit_en_all", "", "iFixit",
            "Guias de conserto passo a passo, com fotos. Em inglês."),
    )
    val POR_ID = CATALOGO.associateBy { it.id }

    /** [oficial]: veio do servidor do Kiwix, que publica o SHA-256; falso quando veio do espelho. */
    class Versao(val arquivo: String, val url: String, val tamanho: Long?, val oficial: Boolean)

    /** Arquivo mais recente de [id] numa listagem de pasta (nomes terminam em _AAAA-MM.zim). */
    fun maisRecente(id: String, listagem: String): String? =
        Regex("href=\"(${Regex.escape(id)}_\\d{4}-\\d{2}\\.zim)\"").findAll(listagem).map { it.groupValues[1] }.maxOrNull()

    fun versao(id: String): Versao? {
        require(id in POR_ID) { "livro fora do catálogo: $id" }
        var erro: java.io.IOException? = null
        for ((i, servidor) in SERVIDORES.withIndex()) {
            val pasta = "$servidor/${id.substringBefore('_')}/"
            try {
                val arquivo = maisRecente(id, Rede.texto(pasta)) ?: return null
                return Versao(arquivo, pasta + arquivo, Rede.tamanho(pasta + arquivo), oficial = i == 0)
            } catch (e: Rede.Cancelado) {
                throw e
            } catch (e: java.io.IOException) {
                if (erro == null) erro = e
            }
        }
        throw erro!!
    }

    fun sha256(v: Versao): String {
        val s = Rede.texto(v.url + ".sha256", 4096).trim().substringBefore(' ').lowercase()
        if (!Regex("[0-9a-f]{64}").matches(s)) throw Rede.Falha("o Kiwix não deu o SHA-256 de ${v.arquivo}")
        return s
    }

    /** Ids do catálogo que já têm um arquivo na pasta (qualquer data). */
    fun baixados(nomes: Collection<String>): Set<String> = CATALOGO.map { it.id }.filter { id ->
        nomes.any { Regex("${Regex.escape(id)}_\\d{4}-\\d{2}\\.zim").matches(it) }
    }.toSet()
}
