package lampiao.nucleo

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class McpTest {
    private val pasta = System.getenv("LAMPIAO_TESTE_DADOS")?.takeIf { it.isNotEmpty() }?.let(::File)

    private val locais = JSONObject("""{"type":"FeatureCollection","features":[
        {"type":"Feature","geometry":{"type":"Point","coordinates":[-46.6,-23.5]},"properties":{"nome":"Farmácia Central","tipo":"farmacia","endereco":"Rua A, 10","telefone":"","horario":"24/7"}},
        {"type":"Feature","geometry":{"type":"Point","coordinates":[-46.7,-23.6]},"properties":{"nome":"Hospital Municipal","tipo":"hospital","endereco":"Av. B","telefone":"","horario":""}}]}""")

    private fun mcp(livros: Map<String, Zim> = emptyMap()) = Mcp(object : Mcp.Acervo {
        override fun livros() = livros
        override fun locais() = locais
    })

    private fun chamar(m: Mcp, nome: String, args: String): JSONObject =
        m.mensagem("""{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"$nome","arguments":$args}}""")!!.getJSONObject("result")

    @Test
    fun protocolo() {
        val m = mcp()
        val ini = m.mensagem("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26"}}""")!!
        assertEquals("2025-03-26", ini.getJSONObject("result").getString("protocolVersion"))
        assertNull(m.mensagem("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
        assertEquals(3, m.mensagem("""{"jsonrpc":"2.0","id":"a","method":"tools/list"}""")!!.getJSONObject("result").getJSONArray("tools").length())
        assertEquals(-32601, m.mensagem("""{"jsonrpc":"2.0","id":2,"method":"x"}""")!!.getJSONObject("error").getInt("code"))
        assertEquals(-32700, m.mensagem("{")!!.getJSONObject("error").getInt("code"))
        assertEquals(-32602, m.mensagem("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"nada"}}""")!!.getJSONObject("error").getInt("code"))
    }

    @Test
    fun locaisFiltra() {
        val r = chamar(mcp(), "locais_do_mapa", """{"tipo":"farmacia"}""")
        val t = r.getJSONArray("content").getJSONObject(0).getString("text")
        assertFalse(r.getBoolean("isError"))
        assertTrue("Farmácia Central" in t && "Hospital" !in t && "-23.5,-46.6" in t, t)
        assertTrue(chamar(mcp(), "locais_do_mapa", """{"tipo":"bar"}""").getBoolean("isError"))
        assertTrue("Nenhum" in chamar(mcp(), "locais_do_mapa", """{"busca":"padaria"}""").getJSONArray("content").getJSONObject(0).getString("text"))
    }

    @Test
    fun bibliotecaBuscaELe() {
        val dir = pasta ?: return
        Zim(File(dir, "nons-wikipedia_en_climate_change_mini_2024-06.zim")).use { z ->
            val m = mcp(mapOf("clima" to z))
            val t = chamar(m, "buscar_na_biblioteca", """{"pergunta":"climate change"}""").getJSONArray("content").getJSONObject(0).getString("text")
            val caminho = Regex("livro: clima, caminho: ([^)]+)\\)").find(t)?.groupValues?.get(1)
            assertTrue(caminho != null, t)
            val l = chamar(m, "ler_artigo", """{"livro":"clima","caminho":${JSONObject.quote(caminho)}}""")
            assertFalse(l.getBoolean("isError"), l.toString())
            assertTrue(chamar(m, "ler_artigo", """{"livro":"outro","caminho":"x"}""").getBoolean("isError"))
        }
    }

    @Test
    fun httpExigeCodigo() {
        val porta = ServerSocket(0).use { it.localPort }
        mcp().servir(porta, "segredo123").use {
            fun post(codigo: String?, corpo: String, caminho: String = "/mcp"): Pair<Int, String> {
                val c = URI("http://127.0.0.1:$porta$caminho").toURL().openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                if (codigo != null) c.setRequestProperty("Authorization", "Bearer $codigo")
                c.outputStream.use { o -> o.write(corpo.toByteArray()) }
                val st = c.responseCode
                val txt = (if (st < 400) c.inputStream else c.errorStream)?.readBytes()?.decodeToString() ?: ""
                return st to txt
            }
            val lista = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""
            assertEquals(401, post(null, lista).first)
            assertEquals(401, post("errado", lista).first)
            assertEquals(404, post("segredo123", lista, "/outro").first)
            val (st, txt) = post("segredo123", lista)
            assertEquals(200, st)
            assertTrue("buscar_na_biblioteca" in txt)
            assertEquals(202, post("segredo123", """{"jsonrpc":"2.0","method":"notifications/initialized"}""").first)
            assertEquals(413, post("segredo123", "x".repeat(Mcp.CORPO_MAXIMO + 1)).first)
        }
    }
}
