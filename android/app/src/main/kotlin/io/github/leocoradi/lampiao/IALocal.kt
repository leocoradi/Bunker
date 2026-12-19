package io.github.leocoradi.lampiao

import android.content.Context
import lampiao.nucleo.Consulta
import lampiao.nucleo.IA
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * IA no celular: o modelo GGUF baixado na instalação, rodando com o llama.cpp (cpp/lampiao_ia.cpp).
 * Uma pergunta por vez. Antes de responder, procura na biblioteca artigos com o assunto da pergunta e
 * entrega os trechos ao modelo, que responde com base neles e a tela mostra as fontes.
 */
object IALocal {
    private const val CONTEXTO = 4096
    private const val MAX_RESPOSTA = 768

    private val SISTEMA = """
        Você é a IA do Lampião, um acervo offline para emergências. Responda em português do Brasil, de forma curta e prática.
        Quando houver trechos da biblioteca, baseie a resposta neles. Se não souber, diga que não sabe; não invente.
        Em saúde, diga quando é preciso procurar atendimento.
    """.trimIndent()

    /** Chamado pelo llama.cpp a cada pedaço de texto; devolver false para. */
    fun interface Saida { fun pedaco(b: ByteArray): Boolean }

    @JvmStatic private external fun iniciar(pastaLibs: String)
    @JvmStatic private external fun carregar(caminho: String, nCtx: Int, threads: Int): Long
    @JvmStatic private external fun liberar(h: Long)
    @JvmStatic private external fun responder(h: Long, papeis: Array<String>, textos: Array<String>, maxTokens: Int, saida: Saida): String?

    private var iniciado = false
    private var modelo = 0L
    private var arquivo: File? = null
    val parar = AtomicBoolean(false)

    private fun garantir(c: Context, f: File) {
        if (!iniciado) {
            System.loadLibrary("lampiao_ia")
            iniciar(c.applicationInfo.nativeLibraryDir)
            iniciado = true
        }
        if (modelo != 0L && arquivo == f) return
        if (modelo != 0L) { liberar(modelo); modelo = 0L }
        // Núcleos grandes costumam ser 4 de 8; mais threads que isso deixam o celular mais lento, não mais rápido.
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        modelo = carregar(f.absolutePath, CONTEXTO, threads)
        if (modelo == 0L) throw IllegalStateException("Não consegui abrir o modelo. Baixe de novo pela instalação.")
        arquivo = f
    }

    /** Modelo baixado, se houver. */
    fun arquivoDoModelo(): File? = runCatching { Lampiao.base() }.getOrNull()?.let { base ->
        IA.MODELOS.values.map { File(File(base, "ia"), it.arquivo) }.firstOrNull { it.isFile }
    }

    /**
     * Responde a última pergunta de [mensagens] ([{papel: "usuario"|"ia", texto}]).
     * [parcial] recebe primeiro {fontes: [...]} e depois {texto: "..."} a cada pedaço.
     */
    @Synchronized
    fun perguntar(c: Context, mensagens: JSONArray, consultar: Boolean, parcial: (JSONObject) -> Unit): JSONObject {
        val f = arquivoDoModelo() ?: throw IllegalStateException("Nenhum modelo baixado. Escolha um na instalação.")
        if (mensagens.length() == 0) throw IllegalArgumentException("Faltou a pergunta.")
        // Só as últimas 6 mensagens, cada uma com até 2.000 letras: cabe no contexto e não trava o celular.
        val ultimas = (maxOf(0, mensagens.length() - 6) until mensagens.length()).map { mensagens.getJSONObject(it) }
        val pergunta = ultimas.last().optString("texto").take(2000)
        if (pergunta.isBlank()) throw IllegalArgumentException("Faltou a pergunta.")

        val trechos = if (consultar) Consulta.buscar(pergunta, Lampiao.livrosAbertos()) else emptyList()
        parcial(JSONObject().put("fontes", JSONArray(trechos.map { JSONObject().put("livro", it.livro).put("titulo", it.titulo).put("caminho", it.caminho) })))

        val papeis = mutableListOf("system")
        val textos = mutableListOf(SISTEMA)
        for (m in ultimas.dropLast(1)) {
            papeis += if (m.optString("papel") == "ia") "assistant" else "user"
            textos += m.optString("texto").take(2000)
        }
        papeis += "user"
        textos += if (trechos.isEmpty()) pergunta else buildString {
            append("Trechos da biblioteca:\n\n")
            for ((i, t) in trechos.withIndex()) append("[${i + 1}] ${t.titulo}\n${t.texto}\n\n")
            append("Pergunta: ").append(pergunta)
        }

        garantir(c, f)
        parar.set(false)
        val resposta = StringBuilder()
        val erro = responder(modelo, papeis.toTypedArray(), textos.toTypedArray(), MAX_RESPOSTA) { b ->
            val p = String(b, Charsets.UTF_8)
            resposta.append(p)
            parcial(JSONObject().put("texto", p))
            !parar.get()
        }
        if (erro != null) throw IllegalStateException(erro)
        return JSONObject().put("texto", resposta.toString())
    }

    /** Solta a memória do modelo (ao trocar ou apagar o modelo). */
    @Synchronized
    fun fechar() {
        if (modelo != 0L) { liberar(modelo); modelo = 0L; arquivo = null }
    }
}
