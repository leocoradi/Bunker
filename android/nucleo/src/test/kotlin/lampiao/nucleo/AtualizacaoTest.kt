package lampiao.nucleo

import org.json.JSONArray
import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AtualizacaoTest {
    private val sha = "a".repeat(64)

    private fun lancamento(tag: String = "app-v42", nome: String = Atualizacao.ARQUIVO, digest: String? = "sha256:$sha",
                           url: String = "https://github.com/leocoradi/Bunker/releases/download/app-v42/lampiao.apk") =
        JSONObject().put("tag_name", tag).put("name", "Lampião 0.1.42").put("body", "Notas")
            .put("assets", JSONArray().put(JSONObject().put("name", nome).put("size", 1234).put("browser_download_url", url)
                .apply { if (digest != null) put("digest", digest) })).toString()

    @Test
    fun leUmLancamentoValido() {
        val l = Atualizacao.ler(lancamento())!!
        assertEquals(42L, l.codigo)
        assertEquals(sha, l.sha256)
        assertEquals(1234L, l.tamanho)
        assertEquals("Lampião 0.1.42", l.nome)
    }

    @Test
    fun recusaOQueNaoDaParaConferir() {
        assertNull(Atualizacao.ler(lancamento(tag = "v42")), "etiqueta de outra coisa")
        assertNull(Atualizacao.ler(lancamento(nome = "outro.apk")), "sem o lampiao.apk")
        assertNull(Atualizacao.ler(lancamento(digest = null)), "sem SHA-256")
        assertNull(Atualizacao.ler(lancamento(digest = "sha256:123")), "SHA-256 quebrado")
        assertNull(Atualizacao.ler(lancamento(url = "https://exemplo.com/lampiao.apk")), "fora dos lançamentos do projeto")
    }

    @Test
    fun semLancamentoNaoDizQueEstaEmDia() {
        assertEquals("sem-versao", Atualizacao.comparar(null, 19), "nada publicado não é o mesmo que estar na mais nova")
        val l = Atualizacao.ler(lancamento())!!
        assertEquals("disponivel", Atualizacao.comparar(l, 41))
        assertEquals("em-dia", Atualizacao.comparar(l, 42))
        assertEquals("em-dia", Atualizacao.comparar(l, 43))
    }
}
