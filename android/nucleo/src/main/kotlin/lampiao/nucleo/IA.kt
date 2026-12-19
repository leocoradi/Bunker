package lampiao.nucleo

import org.json.JSONArray

/**
 * Modelos de IA que rodam no próprio celular (llama.cpp, formato GGUF, quantização Q4_K_M).
 * Qwen3.5 (Apache 2.0): bom em português e pequeno. Tamanhos e memória de referência:
 * página do modelo no Hugging Face (2B: 1,28 GB) e guias de uso no Android.
 */
object IA {
    class Modelo(val chave: String, val nome: String, val repo: String, val arquivo: String, val gb: Double, val ramGb: Int, val descricao: String)

    val MODELOS = linkedMapOf(
        "leve" to Modelo("leve", "Leve", "unsloth/Qwen3.5-0.8B-GGUF", "Qwen3.5-0.8B-Q4_K_M.gguf", 0.5, 4,
            "Respostas curtas e rápidas. Para celular com 4 GB de memória."),
        "equilibrada" to Modelo("equilibrada", "Equilibrada", "unsloth/Qwen3.5-2B-GGUF", "Qwen3.5-2B-Q4_K_M.gguf", 1.3, 6,
            "Boa para perguntas do dia a dia. Para celular com 6 GB ou mais."),
        "melhor" to Modelo("melhor", "Melhor", "unsloth/Qwen3.5-4B-GGUF", "Qwen3.5-4B-Q4_K_M.gguf", 2.7, 8,
            "Responde melhor e mais devagar. Para celular com 8 GB ou mais."),
    )

    class Arquivo(val url: String, val tamanho: Long, val sha256: String)

    /** Endereço, tamanho e SHA-256 do arquivo do modelo, pela lista de arquivos do repositório no Hugging Face. */
    fun arquivo(m: Modelo): Arquivo {
        val lista = JSONArray(Rede.texto("https://huggingface.co/api/models/${m.repo}/tree/main"))
        for (i in 0 until lista.length()) {
            val f = lista.getJSONObject(i)
            if (f.optString("path") != m.arquivo) continue
            val lfs = f.optJSONObject("lfs") ?: break
            val sha = lfs.optString("oid")
            if (!Regex("[0-9a-f]{64}").matches(sha)) break
            return Arquivo("https://huggingface.co/${m.repo}/resolve/main/${m.arquivo}", lfs.optLong("size"), sha)
        }
        throw Rede.Falha("o Hugging Face não lista ${m.arquivo} com SHA-256 em ${m.repo}")
    }
}
