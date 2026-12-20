package lampiao.nucleo

import com.github.luben.zstd.ZstdInputStream
import org.tukaani.xz.XZInputStream
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/**
 * Leitor de arquivos .zim (formato do Kiwix, https://wiki.openzim.org/wiki/ZIM_file_format), só leitura.
 *
 * Escrito aqui em vez de usar o libkiwix (GPL) para o app não mudar a licença do projeto. Faz o que o app precisa:
 * achar um item pelo caminho, seguir redirecionamentos, ler o conteúdo, a página inicial, os metadados e
 * sugerir títulos por prefixo. Não faz a busca no texto inteiro (índice Xapian).
 *
 * Seguro para várias threads: as leituras são posicionais e o cache de clusters é sincronizado.
 */
class Zim(arquivo: File) : Closeable {
    class Invalido(msg: String) : IOException(msg)

    /** Um item do arquivo: [ns] é o espaço de nomes ('C' no esquema novo; 'A', 'I', '-' no antigo). */
    class Entrada(
        val indice: Int,
        val ns: Char,
        val caminho: String,
        val titulo: String,
        val mime: String?,
        internal val redireciona: Int,
        internal val cluster: Int,
        internal val blob: Int,
        internal val chave: ByteArray,
        internal val chaveTitulo: ByteArray,
    ) {
        val redirecao get() = redireciona >= 0
    }

    private val canal: FileChannel = FileChannel.open(arquivo.toPath(), StandardOpenOption.READ)
    val tamanho: Long = canal.size()
    val versaoMaior: Int
    val versaoMenor: Int
    val total: Int
    private val clusters: Int
    private val posUrls: Long
    private val posTitulos: Long
    private val posClusters: Long
    private val posPaginaInicial: Int
    private val posChecksum: Long
    private val mimes: List<String>

    /** Esquema novo (desde 2021): todo o conteúdo no espaço 'C' e os caminhos sem o espaço de nomes. */
    val esquemaNovo: Boolean

    init {
        try {
            if (tamanho < 80) throw Invalido("arquivo menor que o cabeçalho")
            val h = ler(0, 80)
            if (h.int != 72173914) throw Invalido("não é um arquivo ZIM")
            versaoMaior = h.short.toInt() and 0xFFFF
            versaoMenor = h.short.toInt() and 0xFFFF
            h.position(24)
            total = h.int
            clusters = h.int
            posUrls = h.long
            posTitulos = h.long
            posClusters = h.long
            val posMimes = h.long
            posPaginaInicial = h.int
            h.int // layoutPage, sem uso
            posChecksum = h.long
            if (versaoMaior !in 5..6) throw Invalido("versão $versaoMaior do formato ZIM não suportada")
            if (total < 0 || clusters < 0) throw Invalido("contagens inválidas")
            fun dentro(pos: Long, n: Long) = pos >= 80 && n >= 0 && pos <= tamanho - n
            if (!dentro(posUrls, 8L * total) || !dentro(posClusters, 8L * clusters) || !dentro(posMimes, 1)) {
                throw Invalido("ponteiros fora do arquivo")
            }
            if (posChecksum !in 80..tamanho) throw Invalido("posição do checksum inválida")
            esquemaNovo = versaoMaior >= 6 && versaoMenor >= 1
            // Lista de tipos MIME: textos terminados em zero, até um texto vazio.
            val lista = mutableListOf<String>()
            val bytes = ler(posMimes, minOf(64 * 1024L, tamanho - posMimes).toInt()).let { b -> ByteArray(b.remaining()).also { b.get(it) } }
            var i = 0
            while (true) {
                val fim = bytes.indexOfZero(i)
                if (fim < 0) throw Invalido("lista de tipos MIME sem fim")
                if (fim == i) break
                lista += String(bytes, i, fim - i, Charsets.UTF_8)
                i = fim + 1
            }
            mimes = lista
        } catch (e: Exception) {
            canal.close()
            throw e
        }
    }

    override fun close() = canal.close()

    // ---------- leitura de baixo nível ----------

    private fun ler(pos: Long, n: Int): ByteBuffer {
        if (pos < 0 || n < 0 || pos > tamanho - n) throw Invalido("leitura fora do arquivo ($pos+$n)")
        val b = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
        var p = pos
        while (b.hasRemaining()) {
            val lidos = canal.read(b, p)
            if (lidos < 0) throw Invalido("fim do arquivo antes da hora")
            p += lidos
        }
        return b.flip() as ByteBuffer
    }

    private fun long(pos: Long) = ler(pos, 8).long
    private fun int(pos: Long) = ler(pos, 4).int

    // ---------- entradas ----------

    private fun deslocamentoDaEntrada(i: Int): Long {
        if (i !in 0 until total) throw Invalido("entrada $i fora da lista")
        return long(posUrls + 8L * i)
    }

    fun entrada(i: Int): Entrada {
        val pos = deslocamentoDaEntrada(i)
        var n = 256
        while (true) {
            val disponivel = minOf(n.toLong(), tamanho - pos).toInt()
            val b = ler(pos, disponivel)
            val mime = b.short.toInt() and 0xFFFF
            b.get() // tamanho dos parâmetros extras (não usado)
            val ns = (b.get().toInt() and 0xFF).toChar()
            b.int // revisão
            var redireciona = -1
            var cluster = -1
            var blob = -1
            if (mime == 0xFFFF) {
                redireciona = b.int
            } else if (mime == 0xFFFE || mime == 0xFFFD) {
                b.position(b.position() + 8) // link target ou apagado (formatos antigos): sem conteúdo
            } else {
                cluster = b.int
                blob = b.int
            }
            val dados = ByteArray(b.remaining()).also { b.get(it) }
            val fimUrl = dados.indexOfZero(0)
            val fimTitulo = if (fimUrl >= 0) dados.indexOfZero(fimUrl + 1) else -1
            if (fimTitulo < 0) {
                if (disponivel < n || n >= 1 shl 20) throw Invalido("entrada $i sem fim")
                n *= 4
                continue
            }
            val url = dados.copyOfRange(0, fimUrl)
            val tit = dados.copyOfRange(fimUrl + 1, fimTitulo)
            return Entrada(
                indice = i,
                ns = ns,
                caminho = String(url, Charsets.UTF_8),
                titulo = if (tit.isEmpty()) String(url, Charsets.UTF_8) else String(tit, Charsets.UTF_8),
                mime = when {
                    mime == 0xFFFF || mime >= 0xFFFD -> null
                    mime < mimes.size -> mimes[mime]
                    else -> throw Invalido("tipo MIME $mime inexistente")
                },
                redireciona = redireciona,
                cluster = cluster,
                blob = blob,
                chave = byteArrayOf(ns.code.toByte()) + url,
                chaveTitulo = byteArrayOf(ns.code.toByte()) + (if (tit.isEmpty()) url else tit),
            )
        }
    }

    /** Busca binária na lista de caminhos (ordenada por espaço de nomes e caminho, byte a byte). */
    fun achar(ns: Char, caminho: String): Entrada? {
        val alvo = byteArrayOf(ns.code.toByte()) + caminho.toByteArray(Charsets.UTF_8)
        var baixo = 0
        var alto = total - 1
        while (baixo <= alto) {
            val meio = (baixo + alto) ushr 1
            val e = entrada(meio)
            val c = compararBytes(e.chave, alvo)
            when {
                c < 0 -> baixo = meio + 1
                c > 0 -> alto = meio - 1
                else -> return e
            }
        }
        return null
    }

    /** Segue redirecionamentos (até 20, para não entrar em ciclo). */
    fun resolver(e: Entrada): Entrada {
        var atual = e
        repeat(20) {
            if (!atual.redirecao) return atual
            atual = entrada(atual.redireciona)
        }
        throw Invalido("redirecionamentos demais a partir de ${e.caminho}")
    }

    /**
     * Item pelo caminho usado nos links das páginas. Esquema novo: "Pagina" ou "imagem.png" (espaço 'C').
     * Esquema antigo: "A/Pagina", "I/imagem.png" (a primeira letra é o espaço de nomes).
     */
    fun item(caminho: String): Entrada? {
        val e = if (esquemaNovo) {
            achar('C', caminho)
        } else if (caminho.length > 2 && caminho[1] == '/') {
            achar(caminho[0], caminho.substring(2))
        } else {
            null
        }
        return e?.let(::resolver)
    }

    /** Caminho de uma entrada no formato de [item]. */
    fun caminhoDe(e: Entrada) = if (esquemaNovo) e.caminho else "${e.ns}/${e.caminho}"

    fun paginaInicial(): Entrada? {
        if (posPaginaInicial in 0 until total) return resolver(entrada(posPaginaInicial))
        return null
    }

    fun metadado(nome: String): String? = achar('M', nome)?.let { e ->
        if (e.redirecao) null else String(conteudo(e), Charsets.UTF_8)
    }

    fun ilustracao(): ByteArray? = (achar('M', "Illustration_48x48@1") ?: if (esquemaNovo) null else achar('-', "favicon"))
        ?.let { if (it.redirecao) null else conteudo(it) }

    // ---------- conteúdo ----------

    private class Cluster(val dados: ByteArray, val estendido: Boolean)

    // Clusters descomprimidos mais recentes: uma página puxa várias imagens do mesmo cluster.
    private val cache = object : LinkedHashMap<Int, Cluster>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Cluster>): Boolean =
            size > 8 || values.sumOf { it.dados.size.toLong() } > 48L * 1024 * 1024
    }

    private fun limitesDoCluster(c: Int): Pair<Long, Long> {
        if (c !in 0 until clusters) throw Invalido("cluster $c fora da lista")
        val inicio = long(posClusters + 8L * c)
        val fim = if (c + 1 < clusters) long(posClusters + 8L * (c + 1)) else posChecksum
        if (inicio < 80 || fim > tamanho || fim <= inicio) throw Invalido("cluster $c com limites inválidos")
        return inicio to fim
    }

    fun conteudo(e: Entrada): ByteArray {
        if (e.redirecao || e.cluster < 0) throw Invalido("${e.caminho} não tem conteúdo")
        val (inicio, fim) = limitesDoCluster(e.cluster)
        val info = ler(inicio, 1).get().toInt() and 0xFF
        val estendido = info and 0x10 != 0
        val largura = if (estendido) 8 else 4
        return when (info and 0x0F) {
            0, 1 -> {
                // Sem compressão: lê só os dois deslocamentos e o pedaço do item, direto do arquivo.
                val p = inicio + 1
                fun off(i: Int): Long = if (estendido) long(p + 8L * i) else int(p + 4L * i).toLong() and 0xFFFFFFFFL
                val n = off(0) / largura
                // n deslocamentos = n - 1 itens; o item i vai de off(i) a off(i + 1).
                if (e.blob < 0 || e.blob + 1L >= n) throw Invalido("item ${e.blob} fora do cluster")
                val a = off(e.blob)
                val b = off(e.blob + 1)
                if (a > b || p + b > fim || b - a > Int.MAX_VALUE) throw Invalido("item com limites inválidos")
                val buf = ler(p + a, (b - a).toInt())
                ByteArray(buf.remaining()).also { buf.get(it) }
            }
            4, 5 -> {
                val cl = descomprimido(e.cluster, inicio, fim, info and 0x0F, estendido)
                val d = ByteBuffer.wrap(cl.dados).order(ByteOrder.LITTLE_ENDIAN)
                fun off(i: Int): Long {
                    val pos = i.toLong() * largura
                    if (pos + largura > cl.dados.size) throw Invalido("cluster ${e.cluster} truncado")
                    return if (cl.estendido) d.getLong(pos.toInt()) else d.getInt(pos.toInt()).toLong() and 0xFFFFFFFFL
                }
                val n = off(0) / largura
                if (e.blob < 0 || e.blob + 1L >= n) throw Invalido("item ${e.blob} fora do cluster")
                val a = off(e.blob)
                val b = off(e.blob + 1)
                if (a > b || b > cl.dados.size) throw Invalido("item com limites inválidos")
                cl.dados.copyOfRange(a.toInt(), b.toInt())
            }
            else -> throw Invalido("compressão ${info and 0x0F} não suportada")
        }
    }

    private fun descomprimido(c: Int, inicio: Long, fim: Long, tipo: Int, estendido: Boolean): Cluster {
        synchronized(cache) { cache[c]?.let { return it } }
        val n = fim - inicio - 1
        if (n > 256L * 1024 * 1024) throw Invalido("cluster $c grande demais")
        val bruto = ler(inicio + 1, n.toInt()).let { b -> ByteArray(b.remaining()).also { b.get(it) } }
        val entrada = ByteArrayInputStream(bruto)
        val dados = (if (tipo == 5) ZstdInputStream(entrada) else XZInputStream(entrada)).use { it.readBytes() }
        val cl = Cluster(dados, estendido)
        synchronized(cache) { cache[c] = cl }
        return cl
    }

    // ---------- títulos ----------

    // Esquema novo: lista só dos artigos ("X/listing/titleOrdered/v1"), em ordem de título.
    private val listaV1: IntArray? by lazy {
        val e = achar('X', "listing/titleOrdered/v1") ?: return@lazy null
        if (e.redirecao) return@lazy null
        val b = ByteBuffer.wrap(conteudo(e)).order(ByteOrder.LITTLE_ENDIAN)
        IntArray(b.remaining() / 4) { b.int }
    }

    private val temListaV0 = posTitulos != -1L && posTitulos >= 80 && posTitulos <= tamanho - 4L * total

    /**
     * Títulos que começam com [prefixo], na ordem do arquivo, até [limite]. Tenta o texto como veio,
     * com a primeira letra maiúscula e todo em minúsculas, porque a ordem do ZIM diferencia maiúsculas.
     */
    fun sugerir(prefixo: String, limite: Int = 20): List<Entrada> {
        val p = prefixo.trim()
        if (p.isEmpty()) return emptyList()
        val variantes = linkedSetOf(p, p.replaceFirstChar { it.titlecase() }, p.lowercase(),
            p.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase() } })
        val vistos = HashSet<Int>()
        val saida = mutableListOf<Entrada>()
        for (v in variantes) {
            for (e in porPrefixo(v, limite)) {
                if (saida.size >= limite) break
                if (vistos.add(e.indice)) saida += e
            }
        }
        return saida
    }

    private fun porPrefixo(prefixo: String, limite: Int): List<Entrada> {
        val v1 = listaV1
        val ns = if (esquemaNovo) 'C' else 'A'
        val alvo = byteArrayOf(ns.code.toByte()) + prefixo.toByteArray(Charsets.UTF_8)
        val n: Int
        val indice: (Int) -> Int
        when {
            v1 != null -> { n = v1.size; indice = { v1[it] } }
            temListaV0 -> { n = total; indice = { int(posTitulos + 4L * it) } }
            else -> return emptyList()
        }
        var baixo = 0
        var alto = n
        while (baixo < alto) { // primeiro título >= alvo
            val meio = (baixo + alto) ushr 1
            if (compararBytes(entrada(indice(meio)).chaveTitulo, alvo) < 0) baixo = meio + 1 else alto = meio
        }
        val saida = mutableListOf<Entrada>()
        var i = baixo
        while (i < n && saida.size < limite) {
            val e = entrada(indice(i))
            if (!e.chaveTitulo.comecaCom(alvo)) break
            if (e.ns == ns) saida += e
            i++
        }
        return saida
    }

    companion object {
        /**
         * Confere o MD5 que o próprio arquivo guarda no fim (posição no byte 72 do cabeçalho), sobre tudo antes dele.
         * Usado quando o espelho não publica o SHA-256. Falso se o arquivo estiver cortado ou alterado.
         */
        fun confere(arquivo: File, cancelado: () -> Boolean = { false }): Boolean {
            java.io.RandomAccessFile(arquivo, "r").use { f ->
                if (f.length() < 80) return false
                f.seek(72)
                val pos = java.lang.Long.reverseBytes(f.readLong())
                if (pos < 80 || pos + 16 != f.length()) return false
                val md = java.security.MessageDigest.getInstance("MD5")
                val buf = ByteArray(1 shl 20)
                f.seek(0)
                var falta = pos
                while (falta > 0) {
                    if (cancelado()) throw Rede.Cancelado()
                    val n = f.read(buf, 0, minOf(buf.size.toLong(), falta).toInt())
                    if (n < 0) return false
                    md.update(buf, 0, n)
                    falta -= n
                }
                val gravado = ByteArray(16)
                f.readFully(gravado)
                return md.digest().contentEquals(gravado)
            }
        }
    }
}

internal fun ByteArray.indexOfZero(de: Int): Int {
    for (i in de until size) if (this[i] == 0.toByte()) return i
    return -1
}

internal fun compararBytes(a: ByteArray, b: ByteArray): Int {
    val n = minOf(a.size, b.size)
    for (i in 0 until n) {
        val c = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
        if (c != 0) return c
    }
    return a.size - b.size
}

internal fun ByteArray.comecaCom(p: ByteArray): Boolean {
    if (size < p.size) return false
    for (i in p.indices) if (this[i] != p[i]) return false
    return true
}
