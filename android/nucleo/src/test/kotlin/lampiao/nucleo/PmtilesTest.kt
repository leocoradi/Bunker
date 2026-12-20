package lampiao.nucleo

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PmtilesTest {
    private val pasta = System.getenv("LAMPIAO_TESTE_DADOS")?.takeIf { it.isNotEmpty() }?.let(::File)

    @Test
    fun idsDeTileIdaEVolta() {
        // Valores da especificação do PMTiles.
        assertEquals(0L, Pmtiles.id(0, 0, 0))
        assertEquals(1L, Pmtiles.id(1, 0, 0))
        assertEquals(2L, Pmtiles.id(1, 0, 1))
        assertEquals(3L, Pmtiles.id(1, 1, 1))
        assertEquals(4L, Pmtiles.id(1, 1, 0))
        assertEquals(5L, Pmtiles.id(2, 0, 0))
        for (z in 0..12) {
            val n = 1L shl z
            for ((x, y) in listOf(0L to 0L, n - 1 to 0L, 0L to n - 1, n - 1 to n - 1, n / 2 to n / 3)) {
                assertEquals(Triple(z, x, y), Pmtiles.zxy(Pmtiles.id(z, x, y)))
            }
        }
    }

    @Test
    fun diretorioIdaEVolta() {
        val e = listOf(Pmtiles.Entrada(0, 0, 10, 1), Pmtiles.Entrada(5, 10, 20, 3), Pmtiles.Entrada(9, 0, 10, 1), Pmtiles.Entrada(1000, 30, 7, 0))
        assertEquals(e, Pmtiles.lerDiretorio(Pmtiles.escreverDiretorio(e)))
    }

    /** Recorte grande (o arquivo inteiro): a raiz não cabe em 16 KB e o recorte precisa de diretórios folha. */
    @Test
    fun recorteGrandeComFolhas() {
        val dir = pasta ?: return
        val fonte = File(dir, "teste.pmtiles")
        if (!fonte.exists()) return
        val o = Pmtiles.origemArquivo(fonte)
        val h0 = Pmtiles.cabecalho(o.ler(0, Pmtiles.TAM_CABECALHO))
        if (h0.zoomMax < 13) return
        val destino = File(dir, "recorte-grande.pmtiles")
        Pmtiles.recortar(o, doubleArrayOf(-54.0, -26.0, -40.0, -14.0), 13, destino, File(dir, "recorte-grande.temp"))
        val h = Pmtiles.cabecalho(Pmtiles.origemArquivo(destino).ler(0, Pmtiles.TAM_CABECALHO))
        assertTrue(h.folhasTam > 0, "esperava diretórios folha")
        assertEquals(h0.enderecados, h.enderecados)
        assertEquals(h0.conteudos, h.conteudos)
        val r = Pmtiles.origemArquivo(destino)
        for ((z, x, y) in listOf(Triple(13, 2948L, 4610L), Triple(10, 370L, 575L), Triple(0, 0L, 0L))) {
            assertContentEquals(Pmtiles.tile(o, z, x, y), Pmtiles.tile(r, z, x, y), "tile $z/$x/$y")
        }
        verificar(destino)
    }

    private fun verificar(f: File) {
        System.getenv("PMTILES")?.takeIf { it.isNotEmpty() }?.let { programa ->
            val p = ProcessBuilder(programa, "verify", f.path).redirectErrorStream(true).start()
            val saida = p.inputStream.bufferedReader().readText()
            assertTrue(p.waitFor(120, TimeUnit.SECONDS) && p.exitValue() == 0, "pmtiles verify: $saida")
        }
    }

    /** Recorta teste.pmtiles (teste/preparar-mapa.py) e confere tile a tile; o go-pmtiles verify confere o arquivo. */
    @Test
    fun recorteIgualAOrigem() {
        val dir = pasta ?: return
        val fonte = File(dir, "teste.pmtiles")
        if (!fonte.exists()) return
        val destino = File(dir, "recorte.pmtiles")
        val caixa = doubleArrayOf(-47.5, -24.0, -45.5, -22.5)
        val o = Pmtiles.origemArquivo(fonte)
        val zoom = minOf(12, Pmtiles.cabecalho(o.ler(0, Pmtiles.TAM_CABECALHO)).zoomMax)
        Pmtiles.recortar(o, caixa, zoom, destino, File(dir, "recorte.temp"))
        val r = Pmtiles.origemArquivo(destino)
        val h = Pmtiles.cabecalho(r.ler(0, Pmtiles.TAM_CABECALHO))
        assertEquals(zoom, h.zoomMax)
        var conferidos = 0
        for (id in Pmtiles.idsDaCaixa(caixa[0], caixa[1], caixa[2], caixa[3], 0, zoom)) {
            val (z, x, y) = Pmtiles.zxy(id)
            val esperado = Pmtiles.tile(o, z, x, y)
            val obtido = Pmtiles.tile(r, z, x, y)
            if (esperado == null) assertNull(obtido) else assertContentEquals(esperado, obtido, "tile $z/$x/$y")
            conferidos++
        }
        assertEquals(h.enderecados, conferidos.toLong(), "tiles endereçados no recorte")
        // O tamanho medido antes de baixar é o dos dados do arquivo final.
        assertEquals(h.dadosTam, Pmtiles.planejar(o, caixa, zoom).bytes, "tamanho previsto")
        // Fora da caixa e acima do zoom pedido: nada.
        assertNull(Pmtiles.tile(r, zoom, (1L shl zoom) / 3, (1L shl zoom) / 2))
        assertNull(Pmtiles.tile(r, zoom + 1, 0, 0))
        verificar(destino)
    }

    /**
     * Com LAMPIAO_PROTOMAPS (um build diário do Protomaps) e LAMPIAO_RECORTE_REAL (pasta de saída): recorta a Bósnia
     * como o app faz (país em zoom 10, região em 13), confere o tamanho previsto e o arquivo. O Actions usa estes
     * arquivos para abrir a página de mapas no emulador.
     */
    @Test
    fun recorteDoMapaMundiReal() {
        val url = System.getenv("LAMPIAO_PROTOMAPS")?.takeIf { it.isNotEmpty() } ?: return
        val saida = File(System.getenv("LAMPIAO_RECORTE_REAL")).apply { mkdirs() }
        val o = Rede.origemHttp(url)
        val recortes = listOf(
            Triple("pais-ba.pmtiles", doubleArrayOf(15.71, 42.55, 19.62, 45.29), 10),
            Triple("regiao-ba-herzegovina-neretva.pmtiles", doubleArrayOf(17.38, 42.57, 18.4, 43.87), 13),
        )
        for ((nome, caixa, zoom) in recortes) {
            val destino = File(saida, nome)
            val previsto = Pmtiles.planejar(o, caixa, zoom).bytes
            Pmtiles.recortar(o, caixa, zoom, destino, File(saida, "$nome.temp"))
            assertEquals(previsto, Pmtiles.cabecalho(Pmtiles.origemArquivo(destino).ler(0, Pmtiles.TAM_CABECALHO)).dadosTam, nome)
            // O tile do centro em zoom 8 tem de ser igual ao da origem.
            val z = 8
            val x = ((caixa[0] + caixa[2]) / 2 + 180) / 360 * (1 shl z)
            val lat = Math.toRadians((caixa[1] + caixa[3]) / 2)
            val y = (1 - Math.log(Math.tan(lat) + 1 / Math.cos(lat)) / Math.PI) / 2 * (1 shl z)
            assertContentEquals(Pmtiles.tile(o, z, x.toLong(), y.toLong()), Pmtiles.tile(Pmtiles.origemArquivo(destino), z, x.toLong(), y.toLong()), nome)
            verificar(destino)
        }
        File(saida, "areas.json").writeText(
            """[{"nome":"Bósnia e Herzegovina","arquivo":"pais-ba.pmtiles"},{"nome":"Herzegovina-Neretva","arquivo":"regiao-ba-herzegovina-neretva.pmtiles"}]""")
    }
}
