package lampiao.nucleo

/**
 * Acha na biblioteca os artigos que respondem uma pergunta, para a IA no celular responder com base neles.
 * Busca por título: os grupos de palavras da pergunta (do maior para o menor) que são exatamente o título
 * de um artigo. "como tratar uma queimadura de segundo grau" acha "Queimadura".
 * shortcut: só título, sem busca no texto; para perguntas sem o nome do assunto, um índice de texto no aparelho.
 */
object Consulta {
    class Trecho(val livro: String, val titulo: String, val caminho: String, val texto: String)

    private val VAZIAS = setOf(
        "a", "o", "as", "os", "um", "uma", "uns", "umas", "de", "do", "da", "dos", "das", "em", "no", "na", "nos", "nas",
        "e", "ou", "que", "como", "qual", "quais", "quando", "onde", "porque", "por", "para", "pra", "com", "sem", "se",
        "eu", "meu", "minha", "é", "ser", "fazer", "faço", "posso", "devo", "tem", "ter", "isso", "isto", "mais", "muito",
        "the", "of", "and", "to", "in", "is", "what", "how", "why", "does", "do", "a", "an", "causes", "cause",
    )

    /** Palavras com sentido da pergunta, na ordem. */
    fun palavras(pergunta: String): List<String> =
        Regex("[\\p{L}\\p{N}-]+").findAll(pergunta).map { it.value }.filter { it.lowercase() !in VAZIAS && it.length > 1 }.toList()

    /** Até [maximo] artigos de [livros] (id → Zim) cujo título é um grupo de palavras da pergunta. */
    fun buscar(pergunta: String, livros: Map<String, Zim>, maximo: Int = 3, letras: Int = 1500): List<Trecho> {
        val ps = palavras(pergunta).take(20)
        val achados = mutableListOf<Trecho>()
        val usados = BooleanArray(ps.size)
        for (n in minOf(4, ps.size) downTo 1) {
            for (i in 0..ps.size - n) {
                if (achados.size >= maximo) return achados
                if ((i until i + n).any { usados[it] }) continue
                val alvo = ps.subList(i, i + n).joinToString(" ")
                if (n == 1 && alvo.length < 4) continue
                val t = livros.firstNotNullOfOrNull { (id, z) -> artigo(id, z, alvo, letras) } ?: continue
                if (achados.any { it.livro == t.livro && it.caminho == t.caminho }) continue
                achados += t
                for (k in i until i + n) usados[k] = true
            }
        }
        return achados
    }

    private fun artigo(id: String, z: Zim, alvo: String, letras: Int): Trecho? {
        val e = runCatching { z.sugerir(alvo, 8) }.getOrNull()?.firstOrNull { it.titulo.equals(alvo, ignoreCase = true) } ?: return null
        val r = runCatching { z.resolver(e) }.getOrNull() ?: return null
        if (r.mime?.startsWith("text/html") != true) return null
        val texto = runCatching { texto(String(z.conteudo(r), Charsets.UTF_8), letras) }.getOrNull()?.takeIf { it.length > 80 } ?: return null
        return Trecho(id, r.titulo.ifEmpty { e.titulo }, z.caminhoDe(r), texto)
    }

    private val ENTIDADES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")

    /** Texto corrido de uma página HTML, sem menus, tabelas e notas, cortado em [letras] (no fim de uma frase). */
    fun texto(html: String, letras: Int): String {
        var s = html.substringAfter("<body", html)
        s = s.replace(Regex("(?is)<(script|style|table|sup|figure|nav|header|footer)\\b.*?</\\1>"), " ")
        s = s.replace(Regex("(?i)<(br|/p|/li|/h[1-6]|/div)\\b[^>]*>"), "\n")
        s = s.replace(Regex("<[^>]*>"), " ")
        s = s.replace(Regex("&(#x?[0-9a-fA-F]+|[a-z]+);")) { m ->
            val c = m.groupValues[1]
            when {
                c.startsWith("#x") || c.startsWith("#X") -> c.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
                c.startsWith("#") -> c.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) }
                else -> ENTIDADES[c]
            } ?: m.value
        }
        val linhas = s.lines().map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.length > 40 }
        val junto = linhas.joinToString("\n")
        if (junto.length <= letras) return junto
        val corte = maxOf(junto.lastIndexOf(". ", letras), junto.lastIndexOf(".\n", letras)).takeIf { it > letras / 2 } ?: letras
        return junto.substring(0, corte + 1).trim()
    }
}
