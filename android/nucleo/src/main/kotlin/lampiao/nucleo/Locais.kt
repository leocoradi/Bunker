package lampiao.nucleo

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Locais úteis do mapa (farmácias, hospitais, material de construção) do OpenStreetMap, pelo Overpass.
 * Mesma consulta e mesmo locais.json do PC (ferramentas/lampiao-mapas e lampiao-locais.py), para a
 * página de mapas ser a mesma nos dois.
 */
object Locais {
    const val OVERPASS = "https://overpass-api.de/api/interpreter"
    private val SEM_NOME = mapOf("farmacia" to "Farmácia", "hospital" to "Hospital", "construcao" to "Material de construção")

    /** Consulta para várias caixas (oeste, sul, leste, norte). */
    fun consulta(caixas: List<DoubleArray>): String {
        val s = StringBuilder("[out:json][timeout:120];(")
        for (c in caixas) {
            val k = "(${c[1]},${c[0]},${c[3]},${c[2]})"
            s.append("nwr[amenity=pharmacy]$k;nwr[amenity=hospital]$k;nwr[healthcare=hospital]$k;")
            s.append("nwr[shop~\"^(hardware|doityourself|building_materials)$\"]$k;nwr[trade=building_supplies]$k;")
        }
        return s.append(");out center tags;").toString()
    }

    fun url(caixas: List<DoubleArray>) = OVERPASS + "?data=" + URLEncoder.encode(consulta(caixas), "UTF-8")

    private fun tipo(t: JSONObject): String? = when {
        t.optString("amenity") == "pharmacy" -> "farmacia"
        t.optString("amenity") == "hospital" || t.optString("healthcare") == "hospital" -> "hospital"
        t.optString("shop") in setOf("hardware", "doityourself", "building_materials") || t.optString("trade") == "building_supplies" -> "construcao"
        else -> null
    }

    /** Resposta do Overpass para o GeoJSON que a página de mapas lê. */
    fun converter(resposta: JSONObject): JSONObject {
        val saida = JSONArray()
        val vistos = HashSet<String>()
        val elementos = resposta.optJSONArray("elements") ?: JSONArray()
        for (i in 0 until elementos.length()) {
            val e = elementos.optJSONObject(i) ?: continue
            val tags = e.optJSONObject("tags") ?: JSONObject()
            val ponto = if (e.has("lat")) e else e.optJSONObject("center")
            val k = tipo(tags)
            if (ponto == null || k == null || !vistos.add(e.optString("type") + "/" + e.optLong("id"))) continue
            val rua = listOf(tags.optString("addr:street"), tags.optString("addr:housenumber")).filter { it.isNotEmpty() }.joinToString(", ")
            val endereco = listOf(rua, tags.optString("addr:suburb"), tags.optString("addr:city")).filter { it.isNotEmpty() }.joinToString(" - ")
            fun arred(v: Double) = Math.round(v * 1e6) / 1e6
            saida.put(JSONObject()
                .put("type", "Feature")
                .put("geometry", JSONObject().put("type", "Point")
                    .put("coordinates", JSONArray().put(arred(ponto.getDouble("lon"))).put(arred(ponto.getDouble("lat")))))
                .put("properties", JSONObject()
                    .put("nome", tags.optString("name").ifEmpty { SEM_NOME.getValue(k) + " sem nome" })
                    .put("tipo", k)
                    .put("endereco", endereco)
                    .put("telefone", tags.optString("phone").ifEmpty { tags.optString("contact:phone") })
                    .put("horario", tags.optString("opening_hours"))))
        }
        return JSONObject().put("type", "FeatureCollection").put("features", saida)
    }
}
