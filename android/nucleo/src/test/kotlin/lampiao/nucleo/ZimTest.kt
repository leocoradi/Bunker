package lampiao.nucleo

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Confere o leitor de ZIM contra a biblioteca oficial (gabaritos de teste/preparar-dados.py), item por item,
 * nos arquivos de exemplo do openzim/zim-testing-suite: esquema antigo e novo, xz e zstd.
 * Sem LAMPIAO_TESTE_DADOS, não roda (os arquivos não ficam no repositório).
 */
class ZimTest {
    private val pasta = System.getenv("LAMPIAO_TESTE_DADOS")?.takeIf { it.isNotEmpty() }?.let(::File)

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test
    fun confereComABibliotecaOficial() {
        val dir = pasta ?: return
        val gabaritos = dir.listFiles { f -> f.name.endsWith(".zim.json") }!!.sorted()
        assertTrue(gabaritos.isNotEmpty(), "sem gabaritos em $dir")
        for (g in gabaritos) {
            val esperado = JSONObject(g.readText())
            Zim(File(dir, g.name.removeSuffix(".json"))).use { zim ->
                assertEquals(esperado.getBoolean("novo"), zim.esquemaNovo, g.name)
                if (!esperado.isNull("titulo")) assertEquals(esperado.getString("titulo"), zim.metadado("Title"), g.name)
                val itens = esperado.getJSONArray("itens")
                for (i in 0 until itens.length()) {
                    val it = itens.getJSONObject(i)
                    val e = zim.item(it.getString("caminho")) ?: fail("${g.name}: não achou ${it.getString("caminho")}")
                    assertEquals(it.getString("destino"), zim.caminhoDe(e), "${g.name}: destino de ${it.getString("caminho")}")
                    assertEquals(it.getString("mime"), e.mime, "${g.name}: tipo de ${it.getString("caminho")}")
                    assertEquals(it.getString("sha256"), sha256(zim.conteudo(e)), "${g.name}: conteúdo de ${it.getString("caminho")}")
                }
                if (!esperado.isNull("inicial")) {
                    val inicial = assertNotNull(zim.paginaInicial(), g.name)
                    val alvo = zim.item(esperado.getString("inicial"))
                    assertEquals(alvo?.let(zim::caminhoDe), zim.caminhoDe(inicial), "${g.name}: página inicial")
                }
            }
        }
    }

    @Test
    fun sugereTitulosPorPrefixo() {
        val dir = pasta ?: return
        Zim(File(dir, "nons-wikipedia_en_climate_change_mini_2024-06.zim")).use { zim ->
            val r = zim.sugerir("climate", 10)
            assertTrue(r.isNotEmpty(), "nenhuma sugestão para 'climate'")
            assertTrue(r.all { it.titulo.startsWith("Climate", ignoreCase = true) }, r.joinToString { it.titulo })
            assertTrue(zim.sugerir("zzzzqqq").isEmpty())
        }
    }

    @Test
    fun recusaArquivosQuebradosSemTravar() {
        val dir = pasta ?: return
        val quebrados = dir.listFiles { f -> f.name.startsWith("invalid.") }!!.sorted()
        for (f in quebrados) {
            // Pode abrir (alguns defeitos só aparecem num item), mas nunca com exceção que não seja de E/S nem laço sem fim.
            try {
                Zim(f).use { zim ->
                    for (i in 0 until zim.total) {
                        val e = zim.resolver(zim.entrada(i))
                        if (!e.redirecao && e.mime != null) zim.conteudo(e)
                    }
                    zim.sugerir("a")
                }
            } catch (_: IOException) {
            } catch (e: Exception) {
                fail("${f.name}: ${e::class.simpleName}: ${e.message}")
            }
        }
    }

    @Test
    fun confereOChecksumGuardadoNoArquivo() {
        val dir = pasta ?: return
        val bons = dir.listFiles { f -> f.name.endsWith(".zim") && !f.name.startsWith("invalid.") }!!.sorted()
        assertTrue(bons.isNotEmpty())
        for (f in bons) assertTrue(Zim.confere(f), f.name)
        val copia = File.createTempFile("alterado", ".zim")
        try {
            val b = bons.first().readBytes()
            b[b.size / 2] = (b[b.size / 2].toInt() xor 1).toByte()
            copia.writeBytes(b)
            assertTrue(!Zim.confere(copia), "um byte trocado tem de falhar")
            copia.writeBytes(b.copyOf(b.size - 1))
            assertTrue(!Zim.confere(copia), "arquivo cortado tem de falhar")
        } finally {
            copia.delete()
        }
    }
}
