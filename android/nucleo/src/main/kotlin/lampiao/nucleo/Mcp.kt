package lampiao.nucleo

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

/**
 * "IA de fora": servidor MCP (HTTP na rede local) para uma IA de outro aparelho, como o Claude Desktop num
 * computador da mesma rede, consultar a biblioteca e os locais do mapa deste celular. Só leitura.
 * Mesmo protocolo do lampiao-mcp do PC (JSON-RPC), no transporte HTTP do MCP: POST /mcp, resposta JSON.
 * Cada pedido precisa do cabeçalho "Authorization: Bearer <código>"; o código aparece na tela do app.
 */
class Mcp(private val acervo: Acervo) {
    interface Acervo {
        /** Livros baixados, id → Zim. */
        fun livros(): Map<String, Zim>
        /** GeoJSON dos locais (farmácias, hospitais, material de construção) ou null. */
        fun locais(): JSONObject?
    }

    class ErroRpc(val codigo: Int, msg: String) : Exception(msg)

    companion object {
        val VERSOES = listOf("2025-06-18", "2025-03-26", "2024-11-05")
        const val CORPO_MAXIMO = 64 * 1024
        private const val TEXTO_MAXIMO = 2000
        private val TIPOS_LOCAIS = mapOf("farmacia" to "farmácia", "hospital" to "hospital", "construcao" to "material de construção")
    }

    private fun texto(nome: String, a: JSONObject, obrigatorio: Boolean = true): String? {
        val v = a.opt(nome)
        if (v == null || v == JSONObject.NULL) {
            if (obrigatorio) throw IllegalArgumentException("'$nome' é obrigatório.") else return null
        }
        if (v !is String || (obrigatorio && v.isBlank())) throw IllegalArgumentException("'$nome' precisa ser um texto não vazio.")
        if (v.length > TEXTO_MAXIMO) throw IllegalArgumentException("'$nome' passa de $TEXTO_MAXIMO caracteres.")
        return v.trim()
    }

    fun ferramentas(): JSONArray {
        fun obj(vararg props: Pair<String, JSONObject>, obrigatorios: List<String>) = JSONObject().put("type", "object")
            .put("properties", JSONObject().apply { for ((k, v) in props) put(k, v) })
            .put("required", JSONArray(obrigatorios))
        fun str(desc: String) = JSONObject().put("type", "string").put("description", desc)
        return JSONArray()
            .put(JSONObject().put("name", "buscar_na_biblioteca")
                .put("description", "Busca artigos nos livros offline deste celular (Wikipédia em português, Wikipédia médica, " +
                    "Wikilivros, iFixit, conforme o que foi baixado). Procura pelo título: use o nome do assunto " +
                    "(ex.: 'queimadura', 'purificação de água'). Devolve o começo de cada artigo achado e títulos parecidos; " +
                    "use ler_artigo para o texto inteiro e cite o artigo na resposta.")
                .put("inputSchema", obj("pergunta" to str("Pergunta ou nome do assunto."), obrigatorios = listOf("pergunta"))))
            .put(JSONObject().put("name", "ler_artigo")
                .put("description", "Texto de um artigo da biblioteca, pelo livro e caminho que buscar_na_biblioteca devolveu.")
                .put("inputSchema", obj("livro" to str("Id do livro."), "caminho" to str("Caminho do artigo no livro."),
                    obrigatorios = listOf("livro", "caminho"))))
            .put(JSONObject().put("name", "locais_do_mapa")
                .put("description", "Farmácias, hospitais e lojas de material de construção das cidades baixadas no mapa deste " +
                    "celular (dados do OpenStreetMap), com endereço, telefone, horário e coordenadas.")
                .put("inputSchema", obj(
                    "tipo" to str("Opcional: farmacia, hospital ou construcao.").put("enum", JSONArray(TIPOS_LOCAIS.keys.toList())),
                    "busca" to str("Opcional: parte do nome ou do endereço."),
                    obrigatorios = emptyList())))
    }

    private fun buscar(a: JSONObject): String {
        val pergunta = texto("pergunta", a)!!
        val livros = acervo.livros()
        if (livros.isEmpty()) return "Nenhum livro baixado neste celular."
        val achados = Consulta.buscar(pergunta, livros, maximo = 5, letras = 1200)
        val sb = StringBuilder()
        for ((i, t) in achados.withIndex()) sb.append("[${i + 1}] ${t.titulo} (livro: ${t.livro}, caminho: ${t.caminho})\n${t.texto}\n\n")
        // Títulos que começam com as palavras da pergunta, para a IA escolher e ler.
        val parecidos = LinkedHashSet<String>()
        val alvo = Consulta.palavras(pergunta).joinToString(" ")
        if (alvo.isNotEmpty()) for ((id, z) in livros) {
            for (e in runCatching { z.sugerir(alvo, 5) }.getOrDefault(emptyList())) {
                if (achados.none { it.livro == id && it.caminho == z.caminhoDe(e) }) parecidos += "- ${e.titulo} (livro: $id, caminho: ${z.caminhoDe(e)})"
            }
        }
        if (parecidos.isNotEmpty()) sb.append("Outros títulos:\n").append(parecidos.take(10).joinToString("\n"))
        return sb.toString().trim().ifEmpty { "Nada encontrado com esse título. Tente o nome do assunto com outras palavras." }
    }

    private fun ler(a: JSONObject): String {
        val livro = texto("livro", a)!!
        val caminho = texto("caminho", a)!!
        val z = acervo.livros()[livro] ?: throw IllegalArgumentException("Livro não encontrado: $livro.")
        val e = z.item(caminho) ?: throw IllegalArgumentException("Artigo não encontrado: $caminho.")
        val r = z.resolver(e)
        if (r.mime?.startsWith("text/html") != true) throw IllegalArgumentException("Esse caminho não é um artigo de texto.")
        return "${r.titulo}\n\n" + Consulta.texto(String(z.conteudo(r), Charsets.UTF_8), 20000)
    }

    private fun locais(a: JSONObject): String {
        val tipo = texto("tipo", a, obrigatorio = false)
        if (tipo != null && tipo !in TIPOS_LOCAIS) throw IllegalArgumentException("'tipo' precisa ser farmacia, hospital ou construcao.")
        val busca = texto("busca", a, obrigatorio = false)?.lowercase()
        val fs = acervo.locais()?.optJSONArray("features") ?: return "Nenhum local baixado (escolha cidades no mapa, na instalação)."
        val linhas = mutableListOf<String>()
        for (i in 0 until fs.length()) {
            val f = fs.getJSONObject(i)
            val p = f.getJSONObject("properties")
            if (tipo != null && p.optString("tipo") != tipo) continue
            val c = f.getJSONObject("geometry").getJSONArray("coordinates")
            val linha = listOf(p.optString("nome"), TIPOS_LOCAIS[p.optString("tipo")] ?: "", p.optString("endereco"),
                p.optString("telefone"), p.optString("horario"), "${c.getDouble(1)},${c.getDouble(0)}").filter { it.isNotEmpty() }.joinToString(" | ")
            if (busca != null && busca !in linha.lowercase()) continue
            linhas += linha
        }
        if (linhas.isEmpty()) return "Nenhum local encontrado com esses filtros."
        val mostrar = linhas.take(200)
        return "nome | tipo | endereço | telefone | horário | lat,lon\n" + mostrar.joinToString("\n") +
            (if (linhas.size > mostrar.size) "\n(${linhas.size - mostrar.size} a mais; use 'busca' para filtrar)" else "")
    }

    fun tratar(metodo: String, params: JSONObject): JSONObject = when (metodo) {
        "initialize" -> JSONObject()
            .put("protocolVersion", params.optString("protocolVersion").takeIf { it in VERSOES } ?: VERSOES[0])
            .put("capabilities", JSONObject().put("tools", JSONObject()))
            .put("serverInfo", JSONObject().put("name", "lampiao-celular").put("version", "1.0.0"))
        "ping" -> JSONObject()
        "tools/list" -> JSONObject().put("tools", ferramentas())
        "tools/call" -> {
            val a = params.opt("arguments").let { if (it == null || it == JSONObject.NULL) JSONObject() else it as? JSONObject ?: throw ErroRpc(-32602, "'arguments' precisa ser um objeto.") }
            val (texto, erro) = try {
                when (params.optString("name")) {
                    "buscar_na_biblioteca" -> buscar(a)
                    "ler_artigo" -> ler(a)
                    "locais_do_mapa" -> locais(a)
                    else -> throw ErroRpc(-32602, "Ferramenta desconhecida: ${params.optString("name")}")
                } to false
            } catch (e: IllegalArgumentException) {
                (e.message ?: "Argumento inválido.") to true
            } catch (e: java.io.IOException) {
                "Erro ao ler o livro: ${e.message}" to true
            }
            JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", texto))).put("isError", erro)
        }
        else -> throw ErroRpc(-32601, "Método desconhecido: $metodo")
    }

    /** Uma mensagem JSON-RPC; devolve a resposta, ou null para notificações e respostas do cliente. */
    fun mensagem(corpo: String): JSONObject? {
        val msg = try { JSONObject(corpo) } catch (_: JSONException) { return erro(null, -32700, "JSON inválido") }
        val metodo = msg.opt("method")
        if (metodo !is String) return if (!msg.has("method")) null else erro(msg.opt("id"), -32600, "Pedido inválido")
        if (!msg.has("id")) return null
        val id = msg.get("id")
        return try {
            val params = msg.opt("params").let { if (it == null || it == JSONObject.NULL) JSONObject() else it as? JSONObject ?: throw ErroRpc(-32602, "'params' precisa ser um objeto.") }
            JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", tratar(metodo, params))
        } catch (e: ErroRpc) {
            erro(id, e.codigo, e.message ?: "")
        } catch (e: Exception) {
            erro(id, -32603, "Erro interno")
        }
    }

    private fun erro(id: Any?, codigo: Int, msg: String) = JSONObject().put("jsonrpc", "2.0").put("id", id ?: JSONObject.NULL)
        .put("error", JSONObject().put("code", codigo).put("message", msg))

    // ---------- HTTP ----------

    /**
     * Servidor HTTP mínimo na [porta]. Só atende POST /mcp com o código certo; no máximo 4 conexões ao mesmo
     * tempo, corpo de até 64 KB e 15 s de espera por pedido. Devolve um objeto que para o servidor ao fechar.
     */
    fun servir(porta: Int, codigo: String): AutoCloseable {
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(porta), 8)
        val pool = Executors.newFixedThreadPool(4)
        val vagas = Semaphore(4)
        val esperado = "Bearer $codigo".toByteArray()
        Thread({
            while (!socket.isClosed) {
                val s = try { socket.accept() } catch (_: SocketException) { break }
                if (!vagas.tryAcquire()) { runCatching { responderHttp(s, 503, "{\"erro\":\"ocupado\"}") ; s.close() }; continue }
                pool.execute { try { atender(s, esperado) } finally { vagas.release() } }
            }
        }, "lampiao-mcp").apply { isDaemon = true }.start()
        return AutoCloseable { socket.close(); pool.shutdownNow() }
    }

    private fun atender(s: Socket, esperado: ByteArray) { s.use {
        try {
            s.soTimeout = 15000
            val ent = BufferedInputStream(s.getInputStream())
            val linha = lerLinha(ent) ?: return
            val partes = linha.split(" ")
            val cab = HashMap<String, String>()
            while (true) {
                val l = lerLinha(ent) ?: return
                if (l.isEmpty()) break
                if (cab.size > 50) return responderHttp(s, 431, "")
                val i = l.indexOf(':')
                if (i > 0) cab[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
            }
            if (partes.size < 2 || partes[1].substringBefore('?') != "/mcp") return responderHttp(s, 404, "")
            // Comparação em tempo constante: o código não vaza pela demora da resposta.
            if (!MessageDigest.isEqual((cab["authorization"] ?: "").toByteArray(), esperado)) return responderHttp(s, 401, "{\"erro\":\"código errado\"}")
            if (partes[0] != "POST") return responderHttp(s, 405, "", "Allow: POST")
            val tam = cab["content-length"]?.toIntOrNull() ?: return responderHttp(s, 411, "")
            if (tam < 0 || tam > CORPO_MAXIMO) return responderHttp(s, 413, "")
            val corpo = ByteArray(tam)
            var lidos = 0
            while (lidos < tam) { val n = ent.read(corpo, lidos, tam - lidos); if (n < 0) return; lidos += n }
            val r = mensagem(String(corpo, Charsets.UTF_8))
            if (r == null) responderHttp(s, 202, "") else responderHttp(s, 200, r.toString())
        } catch (_: java.io.IOException) {
        }
    } }

    private fun lerLinha(ent: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = ent.read()
            if (c < 0) return null
            if (c == '\n'.code) break
            if (b.size() > 8192) return null
            if (c != '\r'.code) b.write(c)
        }
        return b.toString(Charsets.UTF_8.name())
    }

    private fun responderHttp(s: Socket, status: Int, corpo: String, extra: String? = null) {
        val bytes = corpo.toByteArray()
        val frase = mapOf(200 to "OK", 202 to "Accepted", 401 to "Unauthorized", 404 to "Not Found", 405 to "Method Not Allowed",
            411 to "Length Required", 413 to "Payload Too Large", 431 to "Request Header Fields Too Large", 503 to "Service Unavailable")[status] ?: "Erro"
        val cab = buildString {
            append("HTTP/1.1 $status $frase\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n")
            if (status == 401) append("WWW-Authenticate: Bearer\r\n")
            if (extra != null) append(extra).append("\r\n")
            append("\r\n")
        }
        s.getOutputStream().apply { write(cab.toByteArray()); write(bytes); flush() }
    }
}
