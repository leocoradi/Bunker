package lampiao.nucleo

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * Arquivos .pmtiles versão 3 (https://github.com/protomaps/PMTiles/blob/main/spec/v3/spec.md):
 * leitura do cabeçalho e dos diretórios e o recorte de uma área, como o `pmtiles extract`.
 *
 * O recorte lê da build mundial do Protomaps (~120 GB) só os pedaços da área, por pedidos com Range,
 * e grava um arquivo novo e completo. É o que o app faz no lugar do programa pmtiles do PC.
 */
object Pmtiles {
    class Invalido(msg: String) : IOException(msg)

    /** Lê [n] bytes a partir de [pos] da origem (arquivo local ou HTTP com Range). */
    fun interface Origem {
        fun ler(pos: Long, n: Int): ByteArray
    }

    class Cabecalho(
        val raizPos: Long, val raizTam: Long,
        val metaPos: Long, val metaTam: Long,
        val folhasPos: Long, val folhasTam: Long,
        val dadosPos: Long, val dadosTam: Long,
        val enderecados: Long, val entradas: Long, val conteudos: Long,
        val agrupado: Boolean,
        val compressaoInterna: Int, val compressaoTiles: Int, val tipoTile: Int,
        val zoomMin: Int, val zoomMax: Int,
        val oeste: Double, val sul: Double, val leste: Double, val norte: Double,
        val zoomCentro: Int, val lonCentro: Double, val latCentro: Double,
    ) {
        fun bytes(): ByteArray {
            val b = ByteBuffer.allocate(TAM_CABECALHO).order(ByteOrder.LITTLE_ENDIAN)
            b.put("PMTiles".toByteArray(Charsets.US_ASCII)).put(3)
            for (v in longArrayOf(raizPos, raizTam, metaPos, metaTam, folhasPos, folhasTam, dadosPos, dadosTam, enderecados, entradas, conteudos)) b.putLong(v)
            b.put(if (agrupado) 1 else 0).put(compressaoInterna.toByte()).put(compressaoTiles.toByte()).put(tipoTile.toByte())
            b.put(zoomMin.toByte()).put(zoomMax.toByte())
            for (v in doubleArrayOf(oeste, sul, leste, norte)) b.putInt(Math.round(v * 1e7).toInt())
            b.put(zoomCentro.toByte()).putInt(Math.round(lonCentro * 1e7).toInt()).putInt(Math.round(latCentro * 1e7).toInt())
            return b.array()
        }
    }

    /** Entrada de diretório: [corrida] tiles seguidos com o mesmo conteúdo; corrida 0 aponta um diretório folha. */
    data class Entrada(val id: Long, val pos: Long, val tam: Int, val corrida: Int)

    const val TAM_CABECALHO = 127
    private const val RAIZ_MAX = 16384 // cabeçalho + raiz cabem nos primeiros 16 KB (especificação)
    private const val NENHUMA = 1
    private const val GZIP = 2

    fun cabecalho(b: ByteArray): Cabecalho {
        if (b.size < TAM_CABECALHO || String(b, 0, 7, Charsets.US_ASCII) != "PMTiles") throw Invalido("não é um arquivo PMTiles")
        if (b[7].toInt() != 3) throw Invalido("versão ${b[7]} do PMTiles não suportada")
        val h = ByteBuffer.wrap(b, 8, TAM_CABECALHO - 8).order(ByteOrder.LITTLE_ENDIAN)
        val l = LongArray(11) { h.long }
        val agrupado = h.get().toInt() != 0
        val ci = h.get().toInt() and 0xFF
        val ct = h.get().toInt() and 0xFF
        val tt = h.get().toInt() and 0xFF
        val zmin = h.get().toInt() and 0xFF
        val zmax = h.get().toInt() and 0xFF
        val caixa = DoubleArray(4) { h.int / 1e7 }
        val zc = h.get().toInt() and 0xFF
        val lonc = h.int / 1e7
        val latc = h.int / 1e7
        return Cabecalho(l[0], l[1], l[2], l[3], l[4], l[5], l[6], l[7], l[8], l[9], l[10], agrupado, ci, ct, tt,
            zmin, zmax, caixa[0], caixa[1], caixa[2], caixa[3], zc, lonc, latc)
    }

    // ---------- ids de tile (curva de Hilbert por nível) ----------

    /** Primeiro id do nível z: (4^z - 1) / 3. */
    fun base(z: Int): Long = ((1L shl (2 * z)) - 1) / 3

    fun id(z: Int, x: Long, y: Long): Long {
        require(z in 0..26) { "zoom $z fora do suportado" }
        val n = 1L shl z
        require(x in 0 until n && y in 0 until n) { "tile $z/$x/$y fora do nível" }
        var xx = x
        var yy = y
        var d = 0L
        var s = n / 2
        while (s > 0) {
            val rx = if (xx and s > 0) 1L else 0L
            val ry = if (yy and s > 0) 1L else 0L
            d += s * s * ((3 * rx) xor ry)
            if (ry == 0L) {
                if (rx == 1L) { xx = s - 1 - xx; yy = s - 1 - yy }
                val t = xx; xx = yy; yy = t
            }
            s /= 2
        }
        return base(z) + d
    }

    /** z, x, y do id. */
    fun zxy(id: Long): Triple<Int, Long, Long> {
        var z = 0
        while (z < 27 && base(z + 1) <= id) z++
        require(z <= 26) { "id $id fora do suportado" }
        val n = 1L shl z
        var t = id - base(z)
        var x = 0L
        var y = 0L
        var s = 1L
        while (s < n) {
            val rx = 1L and (t / 2)
            val ry = 1L and (t xor rx)
            if (ry == 0L) {
                if (rx == 1L) { x = s - 1 - x; y = s - 1 - y }
                val tmp = x; x = y; y = tmp
            }
            x += s * rx
            y += s * ry
            t /= 4
            s *= 2
        }
        return Triple(z, x, y)
    }

    private fun lonParaX(lon: Double, z: Int): Long {
        val n = 1L shl z
        return floor((lon + 180) / 360 * n).toLong().coerceIn(0, n - 1)
    }

    private fun latParaY(lat: Double, z: Int): Long {
        val n = 1L shl z
        val r = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return floor((1 - ln(tan(r) + 1 / kotlin.math.cos(r)) / PI) / 2 * n).toLong().coerceIn(0, n - 1)
    }

    /** Ids de todos os tiles que tocam a caixa, de zoomMin a zoomMax, em ordem. */
    fun idsDaCaixa(oeste: Double, sul: Double, leste: Double, norte: Double, zoomMin: Int, zoomMax: Int): LongArray {
        var total = 0L
        for (z in zoomMin..zoomMax) {
            total += (lonParaX(leste, z) - lonParaX(oeste, z) + 1) * (latParaY(sul, z) - latParaY(norte, z) + 1)
        }
        if (total > 30_000_000) throw Invalido("área grande demais para esse zoom ($total tiles)")
        val ids = LongArray(total.toInt())
        var i = 0
        for (z in zoomMin..zoomMax) {
            for (x in lonParaX(oeste, z)..lonParaX(leste, z)) {
                for (y in latParaY(norte, z)..latParaY(sul, z)) ids[i++] = id(z, x, y)
            }
        }
        ids.sort()
        return ids
    }

    // ---------- diretórios ----------

    private fun lerVarint(b: ByteBuffer): Long {
        var v = 0L
        var desloc = 0
        while (true) {
            if (!b.hasRemaining()) throw Invalido("diretório truncado")
            val byte = b.get().toInt() and 0xFF
            v = v or ((byte and 0x7F).toLong() shl desloc)
            if (byte < 0x80) return v
            desloc += 7
            if (desloc > 63) throw Invalido("número grande demais no diretório")
        }
    }

    private fun escreverVarint(o: ByteArrayOutputStream, valor: Long) {
        var v = valor
        while (v >= 0x80) {
            o.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        o.write(v.toInt())
    }

    fun descomprimir(b: ByteArray, tipo: Int): ByteArray = when (tipo) {
        NENHUMA, 0 -> b
        GZIP -> GZIPInputStream(b.inputStream()).use { it.readBytes() }
        else -> throw Invalido("compressão $tipo dos diretórios não suportada")
    }

    fun comprimir(b: ByteArray, tipo: Int): ByteArray = when (tipo) {
        NENHUMA, 0 -> b
        GZIP -> ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
        else -> throw Invalido("compressão $tipo dos diretórios não suportada")
    }

    fun lerDiretorio(b: ByteArray): List<Entrada> {
        val buf = ByteBuffer.wrap(b)
        val n = lerVarint(buf)
        if (n < 0 || n > 10_000_000) throw Invalido("diretório com $n entradas")
        val ids = LongArray(n.toInt())
        var ultimo = 0L
        for (i in ids.indices) { ultimo += lerVarint(buf); ids[i] = ultimo }
        val corridas = IntArray(n.toInt()) { lerVarint(buf).toInt() }
        val tams = IntArray(n.toInt()) { lerVarint(buf).toInt() }
        val pos = LongArray(n.toInt())
        for (i in pos.indices) {
            val v = lerVarint(buf)
            pos[i] = if (v == 0L && i > 0) pos[i - 1] + tams[i - 1] else v - 1
        }
        return List(n.toInt()) { Entrada(ids[it], pos[it], tams[it], corridas[it]) }
    }

    fun escreverDiretorio(entradas: List<Entrada>): ByteArray {
        val o = ByteArrayOutputStream()
        escreverVarint(o, entradas.size.toLong())
        var ultimo = 0L
        for (e in entradas) { escreverVarint(o, e.id - ultimo); ultimo = e.id }
        for (e in entradas) escreverVarint(o, e.corrida.toLong())
        for (e in entradas) escreverVarint(o, e.tam.toLong())
        for ((i, e) in entradas.withIndex()) {
            val anterior = if (i > 0) entradas[i - 1] else null
            escreverVarint(o, if (anterior != null && e.pos == anterior.pos + anterior.tam) 0 else e.pos + 1)
        }
        return o.toByteArray()
    }

    // ---------- recorte ----------

    class Progresso(val etapa: String, val feito: Long, val total: Long)

    internal class Tile(val id: Long, val pos: Long, val tam: Int)

    /** Faixas de bytes da origem que se baixam de uma vez (tiles vizinhos com pouco espaço entre eles). */
    private class Lote(val inicio: Long, var fim: Long, var posTemp: Long = 0)

    /** Tiles da caixa na origem, achados pelos diretórios. [bytes]: soma dos conteúdos, quase o tamanho do arquivo final. */
    class Plano internal constructor(val cabecalho: Cabecalho, val zMin: Int, val zMax: Int, internal val tiles: List<Tile>) {
        internal val unicos: List<Tile> = tiles.distinctBy { it.pos }.sortedBy { it.pos }
        val bytes: Long = unicos.sumOf { it.tam.toLong() }
    }

    /** Lê só os diretórios de [origem] que tocam a caixa (oeste, sul, leste, norte) até [zoomMax]: dá o tamanho antes de baixar. */
    fun planejar(origem: Origem, caixa: DoubleArray, zoomMax: Int, paralelo: Int = 4, cancelado: () -> Boolean = { false }): Plano {
        val (oeste, sul, leste, norte) = caixa.toList()
        val h = cabecalho(origem.ler(0, TAM_CABECALHO))
        val zMax = minOf(zoomMax, h.zoomMax)
        val zMin = minOf(h.zoomMin, zMax)
        val alvo = idsDaCaixa(oeste, sul, leste, norte, zMin, zMax)

        // Diretórios: da raiz às folhas que tocam a área.
        fun algumEntre(a: Long, b: Long): Boolean { // existe id de alvo em [a, b)?
            var i = alvo.binarySearch(a)
            if (i < 0) i = -i - 1
            return i < alvo.size && alvo[i] < b
        }
        val tiles = ArrayList<Tile>()
        val pool = Executors.newFixedThreadPool(paralelo)
        try {
            var nivel = listOf(lerDiretorio(descomprimir(origem.ler(h.raizPos, h.raizTam.toInt()), h.compressaoInterna)))
            var profundidade = 0
            while (nivel.isNotEmpty()) {
                if (++profundidade > 4) throw Invalido("diretórios fundos demais")
                val folhas = ArrayList<Entrada>()
                for (dir in nivel) {
                    for ((i, e) in dir.withIndex()) {
                        val fim = if (i + 1 < dir.size) dir[i + 1].id else Long.MAX_VALUE
                        if (e.corrida == 0) {
                            if (algumEntre(e.id, fim)) folhas += e
                        } else if (algumEntre(e.id, e.id + e.corrida)) {
                            var j = alvo.binarySearch(e.id).let { if (it < 0) -it - 1 else it }
                            while (j < alvo.size && alvo[j] < e.id + e.corrida) {
                                tiles += Tile(alvo[j], e.pos, e.tam)
                                j++
                            }
                        }
                    }
                }
                if (cancelado()) throw InterruptedException()
                val pedidos: List<Future<List<Entrada>>> = folhas.map { f ->
                    pool.submit<List<Entrada>> {
                        lerDiretorio(descomprimir(origem.ler(h.folhasPos + f.pos, f.tam), h.compressaoInterna))
                    }
                }
                nivel = pedidos.map { it.get() }
            }
        } finally {
            pool.shutdownNow()
        }
        tiles.sortBy { it.id }
        return Plano(h, zMin, zMax, tiles)
    }

    /**
     * Recorta [origem] na caixa (oeste, sul, leste, norte) até [zoomMax] e grava em [destino].
     * [temp] guarda os pedaços baixados (apagado no fim). [cancelado] é consultado entre os pedidos.
     */
    fun recortar(
        origem: Origem,
        caixa: DoubleArray,
        zoomMax: Int,
        destino: File,
        temp: File,
        paralelo: Int = 4,
        cancelado: () -> Boolean = { false },
        progresso: (Progresso) -> Unit = {},
    ) {
        val (oeste, sul, leste, norte) = caixa.toList()
        progresso(Progresso("diretorios", 0, 0))
        val plano = planejar(origem, caixa, zoomMax, paralelo, cancelado)
        val h = plano.cabecalho
        val zMin = plano.zMin
        val zMax = plano.zMax
        val tiles = plano.tiles
        val pool = Executors.newFixedThreadPool(paralelo)
        try {
            // 2. Conteúdos únicos, por posição na origem, juntados em lotes (buracos de até 256 KB valem a pena baixar junto).
            val unicos = plano.unicos
            val lotes = ArrayList<Lote>()
            for (t in unicos) {
                val ultimo = lotes.lastOrNull()
                if (ultimo != null && t.pos - ultimo.fim <= 256 * 1024 && t.pos + t.tam - ultimo.inicio <= 16L * 1024 * 1024) {
                    ultimo.fim = maxOf(ultimo.fim, t.pos + t.tam)
                } else {
                    lotes += Lote(t.pos, t.pos + t.tam)
                }
            }
            var acumulado = 0L
            for (l in lotes) { l.posTemp = acumulado; acumulado += l.fim - l.inicio }
            val totalBaixar = acumulado

            // 3. Baixa os lotes em paralelo, cada um na sua posição do arquivo temporário.
            temp.delete()
            RandomAccessFile(temp, "rw").use { raf ->
                raf.setLength(totalBaixar)
                val canal = raf.channel
                var baixado = 0L
                val trava = Any()
                progresso(Progresso("tiles", 0, totalBaixar))
                val pedidos = lotes.map { l ->
                    pool.submit {
                        if (cancelado()) throw InterruptedException()
                        val dados = origem.ler(l.inicio + h.dadosPos, (l.fim - l.inicio).toInt())
                        val buf = ByteBuffer.wrap(dados)
                        var p = l.posTemp
                        while (buf.hasRemaining()) p += canal.write(buf, p)
                        synchronized(trava) {
                            baixado += dados.size
                            progresso(Progresso("tiles", baixado, totalBaixar))
                        }
                    }
                }
                pedidos.forEach { it.get() }

                // 4. Dados novos em ordem de id (arquivo "agrupado"); conteúdo repetido aponta o mesmo lugar.
                val dadosTemp = File(destino.path + ".dados")
                val novaPos = HashMap<Long, Long>(unicos.size * 2)
                val entradas = ArrayList<Entrada>()
                var tamDados = 0L
                RandomAccessFile(dadosTemp, "rw").use { saida ->
                    saida.setLength(0)
                    for (t in tiles) {
                        val p = novaPos.getOrPut(t.pos) {
                            // Lote que contém t.pos (os lotes estão em ordem de início).
                            var a = 0
                            var b = lotes.size - 1
                            while (a < b) {
                                val m = (a + b + 1) ushr 1
                                if (lotes[m].inicio <= t.pos) a = m else b = m - 1
                            }
                            val l = lotes[a]
                            val bytes = ByteBuffer.allocate(t.tam)
                            var q = l.posTemp + (t.pos - l.inicio)
                            while (bytes.hasRemaining()) {
                                val n = canal.read(bytes, q)
                                if (n < 0) throw Invalido("pedaço baixado incompleto")
                                q += n
                            }
                            saida.write(bytes.array())
                            val aqui = tamDados
                            tamDados += t.tam
                            aqui
                        }
                        val ultimo = entradas.lastOrNull()
                        if (ultimo != null && ultimo.pos == p && ultimo.id + ultimo.corrida == t.id) {
                            entradas[entradas.size - 1] = ultimo.copy(corrida = ultimo.corrida + 1)
                        } else {
                            entradas += Entrada(t.id, p, t.tam, 1)
                        }
                    }
                }

                // 5. Diretórios novos e o arquivo final: cabeçalho, raiz, metadados, folhas, dados.
                val ci = h.compressaoInterna
                val (raiz, folhas) = diretorios(entradas, ci)
                val meta = origem.ler(h.metaPos, h.metaTam.toInt())
                val raizPos = TAM_CABECALHO.toLong()
                val metaPos = raizPos + raiz.size
                val folhasPos = metaPos + meta.size
                val dadosPos = folhasPos + folhas.size
                val novo = Cabecalho(
                    raizPos, raiz.size.toLong(), metaPos, meta.size.toLong(), folhasPos, folhas.size.toLong(), dadosPos, tamDados,
                    entradas.sumOf { it.corrida.toLong() }, entradas.size.toLong(), novaPos.size.toLong(), true,
                    ci, h.compressaoTiles, h.tipoTile, zMin, zMax, oeste, sul, leste, norte,
                    ((zMin + zMax) / 2), (oeste + leste) / 2, (sul + norte) / 2,
                )
                val parcial = File(destino.path + ".parcial")
                RandomAccessFile(parcial, "rw").use { f ->
                    f.setLength(0)
                    f.write(novo.bytes())
                    f.write(raiz)
                    f.write(meta)
                    f.write(folhas)
                    RandomAccessFile(dadosTemp, "r").use { d -> d.channel.transferTo(0, d.length(), f.channel).let { n -> if (n != d.length()) copiarResto(d, f, n) } }
                    f.fd.sync()
                }
                dadosTemp.delete()
                if (!parcial.renameTo(destino)) {
                    destino.delete()
                    if (!parcial.renameTo(destino)) throw IOException("não consegui trocar ${destino.name}")
                }
            }
        } finally {
            pool.shutdownNow()
            temp.delete()
        }
    }

    private fun copiarResto(de: RandomAccessFile, para: RandomAccessFile, ja: Long) {
        var p = ja
        while (p < de.length()) p += de.channel.transferTo(p, de.length() - p, para.channel)
    }

    /** Raiz que cabe nos primeiros 16 KB; se não couber, folhas com cada vez mais entradas (como o go-pmtiles). */
    fun diretorios(entradas: List<Entrada>, compressao: Int): Pair<ByteArray, ByteArray> {
        val raiz = comprimir(escreverDiretorio(entradas), compressao)
        if (raiz.size <= RAIZ_MAX - TAM_CABECALHO) return raiz to ByteArray(0)
        var tamFolha = 4096.0
        while (true) {
            val folhas = ByteArrayOutputStream()
            val raizes = ArrayList<Entrada>()
            for (pedaco in entradas.chunked(tamFolha.toInt())) {
                val b = comprimir(escreverDiretorio(pedaco), compressao)
                raizes += Entrada(pedaco[0].id, folhas.size().toLong(), b.size, 0)
                folhas.write(b)
            }
            val r = comprimir(escreverDiretorio(raizes), compressao)
            if (r.size <= RAIZ_MAX - TAM_CABECALHO) return r to folhas.toByteArray()
            tamFolha *= 1.2
        }
    }

    /** Conteúdo de um tile (para conferir um recorte): null se o tile não existe no arquivo. */
    fun tile(origem: Origem, z: Int, x: Long, y: Long): ByteArray? {
        val h = cabecalho(origem.ler(0, TAM_CABECALHO))
        val alvo = id(z, x, y)
        var dir = lerDiretorio(descomprimir(origem.ler(h.raizPos, h.raizTam.toInt()), h.compressaoInterna))
        repeat(4) {
            var a = 0
            var b = dir.size - 1
            var achado = -1
            while (a <= b) {
                val m = (a + b) ushr 1
                if (dir[m].id <= alvo) { achado = m; a = m + 1 } else b = m - 1
            }
            if (achado < 0) return null
            val e = dir[achado]
            if (e.corrida == 0) {
                dir = lerDiretorio(descomprimir(origem.ler(h.folhasPos + e.pos, e.tam), h.compressaoInterna))
            } else {
                return if (alvo < e.id + e.corrida) origem.ler(h.dadosPos + e.pos, e.tam) else null
            }
        }
        return null
    }

    fun origemArquivo(f: File) = Origem { pos, n ->
        RandomAccessFile(f, "r").use { r ->
            val b = ByteArray(n)
            r.seek(pos)
            r.readFully(b)
            b
        }
    }
}
