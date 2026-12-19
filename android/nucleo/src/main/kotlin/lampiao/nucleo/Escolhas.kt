package lampiao.nucleo

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/**
 * O que a pessoa escolheu na tela de instalação, conferido aqui antes de virar download:
 * a página é código do próprio app, mas o JSON chega como texto e é tratado como entrada.
 */
class Escolhas(
    val biblioteca: List<String>,
    val mapas: Mapas?,
    val ia: String,          // "celular", "fora" ou "nenhuma"
    val modelo: String?,     // chave de IA.MODELOS quando ia == "celular"
) {
    class Cidade(val nome: String, val caixa: DoubleArray)
    class Mapas(val pais: String, val regiao: String?, val cidades: List<Cidade>, val locais: Boolean)

    class Invalida(msg: String) : IllegalArgumentException(msg)

    fun json(): JSONObject = JSONObject()
        .put("biblioteca", JSONArray(biblioteca))
        .put("mapas", mapas?.let { m ->
            JSONObject().put("pais", m.pais).put("regiao", m.regiao ?: JSONObject.NULL).put("locais", m.locais)
                .put("cidades", JSONArray(m.cidades.map { c -> JSONObject().put("nome", c.nome).put("caixa", JSONArray(c.caixa.toList())) }))
        } ?: JSONObject.NULL)
        .put("ia", ia)
        .put("modelo", modelo ?: JSONObject.NULL)

    companion object {
        const val CIDADES_MAX = 6
        const val CIDADE_GRAUS = 2.0   // lado máximo da caixa de uma cidade (zoom 15 e consulta do Overpass)
        const val NOME_MAX = 60

        fun nomeLimpo(t: Any?): String {
            if (t !is String) throw Invalida("nome de área inválido")
            val n = t.replace(Regex("[|\"\\\\\\p{Cntrl}]"), " ").trim().replace(Regex("\\s+"), " ").take(NOME_MAX)
            if (n.isEmpty()) throw Invalida("nome de área vazio")
            return n
        }

        fun caixaCidade(a: JSONArray?): DoubleArray {
            if (a == null || a.length() != 4) throw Invalida("caixa de cidade inválida")
            val c = DoubleArray(4) { val v = a.optDouble(it); if (v.isNaN() || v.isInfinite()) throw Invalida("caixa de cidade inválida"); v }
            val (o, s, l, n) = c.toList()
            if (!(o >= -180 && o < l && l <= 180 && s >= -85 && s < n && n <= 85)) throw Invalida("caixa de cidade fora do mapa")
            if (l - o > CIDADE_GRAUS || n - s > CIDADE_GRAUS) throw Invalida("cidade grande demais: escolha uma área de até 2 graus de lado")
            return c
        }

        /** Confere e normaliza. [regioes]: o regioes.json do app, por código de país. */
        fun ler(bruto: JSONObject, regioes: Regioes): Escolhas {
            val livros = bruto.optJSONArray("biblioteca") ?: JSONArray()
            val ids = (0 until livros.length()).map { livros.opt(it) }
            if (ids.any { it !is String || it !in Kiwix.POR_ID }) throw Invalida("livro desconhecido na biblioteca")
            val unicos = ids.map { it as String }.distinct()
            if (unicos.count { Kiwix.POR_ID.getValue(it).grupo == "wikipedia" } > 1) throw Invalida("escolha uma Wikipédia só")

            val mapas = bruto.optJSONObject("mapas")?.let { m ->
                val pais = regioes.pais(m.optString("pais")) ?: throw Invalida("país desconhecido")
                val regiao = if (m.isNull("regiao")) null else m.optString("regiao").also {
                    if (pais.regioes.none { r -> r.nome == it }) throw Invalida("estado ou região desconhecido")
                }
                val cs = m.optJSONArray("cidades") ?: JSONArray()
                if (cs.length() > CIDADES_MAX) throw Invalida("no máximo $CIDADES_MAX cidades")
                val cidades = (0 until cs.length()).map { i ->
                    val c = cs.optJSONObject(i) ?: throw Invalida("cidade inválida")
                    Cidade(nomeLimpo(c.opt("nome")), caixaCidade(c.optJSONArray("caixa")))
                }
                Mapas(pais.codigo, regiao, cidades, m.optBoolean("locais", true))
            }

            val ia = bruto.optString("ia")
            if (ia !in setOf("celular", "fora", "nenhuma")) throw Invalida("escolha de IA inválida")
            val modelo = if (ia == "celular") bruto.optString("modelo").also { if (it !in IA.MODELOS) throw Invalida("modelo de IA desconhecido") } else null
            return Escolhas(unicos, mapas, ia, modelo)
        }
    }
}

/** Países e estados com a caixa de cada um (assets/www/instalar/regioes.json, gerado por android/gerar-regioes.py). */
class Regioes(json: String) {
    class Regiao(val nome: String, val caixa: DoubleArray)
    class Pais(val codigo: String, val nome: String, val caixa: DoubleArray, val regioes: List<Regiao>)

    private val paises: Map<String, Pais>

    init {
        val a = JSONArray(json)
        fun caixa(j: JSONArray) = DoubleArray(4) { j.getDouble(it) }
        paises = (0 until a.length()).map { i ->
            val p = a.getJSONObject(i)
            val r = p.getJSONArray("r")
            Pais(p.getString("c"), p.getString("n"), caixa(p.getJSONArray("b")),
                (0 until r.length()).map { j -> r.getJSONObject(j).let { Regiao(it.getString("n"), caixa(it.getJSONArray("b"))) } })
        }.associateBy { it.codigo }
    }

    fun pais(codigo: String) = paises[codigo]
}

/** Recortes do mapa para as escolhas: país em zoom 10, estado em 13, cidades em 15 (como o mapas.conf do PC). */
object Areas {
    class Recorte(val arquivo: String, val nome: String, val caixa: DoubleArray, val zoom: Int)

    fun slug(t: String): String {
        val s = Normalizer.normalize(t, Normalizer.Form.NFKD).replace(Regex("\\p{M}"), "").lowercase()
            .replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40)
        return s.ifEmpty { "area" }
    }

    fun recortes(m: Escolhas.Mapas, regioes: Regioes): List<Recorte> {
        val pais = regioes.pais(m.pais) ?: throw Escolhas.Invalida("país desconhecido")
        val lista = mutableListOf(Recorte("pais-${pais.codigo.lowercase()}.pmtiles", Escolhas.nomeLimpo(pais.nome), pais.caixa, 10))
        m.regiao?.let { nome ->
            val r = pais.regioes.first { it.nome == nome }
            lista += Recorte("regiao-${pais.codigo.lowercase()}-${slug(r.nome)}.pmtiles", Escolhas.nomeLimpo(r.nome), r.caixa, 13)
        }
        val usados = HashSet<String>()
        for (c in m.cidades) {
            var arq = "cidade-${slug(c.nome)}"
            var n = 2
            while (!usados.add(arq)) arq = "cidade-${slug(c.nome)}-${n++}"
            lista += Recorte("$arq.pmtiles", c.nome, c.caixa, 15)
        }
        return lista
    }
}
