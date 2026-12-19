package lampiao.nucleo

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConsultaTest {
    private val pasta = System.getenv("LAMPIAO_TESTE_DADOS")?.takeIf { it.isNotEmpty() }?.let(::File)

    @Test
    fun palavrasSemAsVazias() {
        assertEquals(listOf("tratar", "queimadura", "segundo", "grau"), Consulta.palavras("Como tratar uma queimadura de segundo grau?"))
    }

    @Test
    fun textoDeHtml() {
        val html = "<html><head><title>x</title></head><body><nav>menu</nav><h1>Água</h1>" +
            "<p>A &aacute;gua &amp; o sal: ferva a água por um minuto inteiro antes de beber, para matar germes.</p>" +
            "<table><tr><td>tabela que não entra no texto de jeito nenhum mesmo</td></tr></table>" +
            "<p>Segunda frase longa o bastante para entrar no texto corrido. Terceira frase que fica de fora.</p></body></html>"
        val t = Consulta.texto(html, 120)
        assertTrue(t.startsWith("A &aacute;gua & o sal: ferva"), t)
        assertTrue("tabela" !in t && "menu" !in t, t)
        assertTrue(t.length <= 121 && t.endsWith("."), t)
    }

    @Test
    fun achaArtigoPeloTitulo() {
        val dir = pasta ?: return
        Zim(File(dir, "nons-wikipedia_en_climate_change_mini_2024-06.zim")).use { z ->
            val r = Consulta.buscar("What are the effects of climate change on oceans?", mapOf("clima" to z))
            assertTrue(r.isNotEmpty(), "nada achado")
            assertTrue(r.any { it.titulo.equals("Climate change", true) || it.titulo.startsWith("Effects of climate change", true) }, r.joinToString { it.titulo })
            assertTrue(r.all { it.texto.length > 80 })
        }
    }
}
