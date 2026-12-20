package lampiao.nucleo

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Executa as escolhas da tela de instalação, um passo depois do outro, dentro de [base]:
 *   biblioteca/  livros .zim do Kiwix
 *   mapas/       recortes .pmtiles, locais.json e areas.json (a página de mapas lê estes)
 *   ia/          o modelo GGUF da IA no celular
 * Cada passo é independente: se um falha, os outros seguem. Rodar de novo pula o que já está baixado e conferido.
 * [mudou] recebe o estado (JSON) a cada mudança, para a tela e a notificação.
 */
class Instalador(
    private val base: File,
    private val regioes: Regioes,
    private val mudou: (JSONObject) -> Unit,
    private val protomaps: String = "https://build.protomaps.com",
) {
    val cancelar = AtomicBoolean(false)
    private val estado = JSONObject()
    private val passos = JSONArray()

    val biblioteca get() = File(base, "biblioteca")
    val mapas get() = File(base, "mapas")
    val ia get() = File(base, "ia")

    private class Passo(val id: String, val nome: String, val rodar: (JSONObject) -> Unit)

    fun planejar(e: Escolhas): List<Pair<String, String>> = passosDe(e).map { it.id to it.nome }

    private fun passosDe(e: Escolhas): List<Passo> {
        val lista = mutableListOf<Passo>()
        lista += Passo("limpar", "Arrumar o espaço") { p -> limpar(e, p) }
        e.mapas?.let { m -> lista += Passo("mapas", "Mapas") { p -> mapas(m, p) } }
        for (id in e.biblioteca) lista += Passo("livro:$id", "Biblioteca: ${Kiwix.POR_ID.getValue(id).nome}") { p -> livro(id, p) }
        e.modelo?.let { k -> lista += Passo("ia", "IA no celular: modelo ${IA.MODELOS.getValue(k).nome.lowercase()}") { p -> modelo(IA.MODELOS.getValue(k), p) } }
        return lista
    }

    /** Roda tudo. Devolve o estado final. */
    fun rodar(e: Escolhas): JSONObject {
        val lista = passosDe(e)
        synchronized(estado) {
            for (p in lista) passos.put(JSONObject().put("id", p.id).put("nome", p.nome).put("estado", "esperando"))
            estado.put("situacao", "baixando").put("passos", passos).put("inicio", System.currentTimeMillis())
        }
        avisar()
        for ((i, p) in lista.withIndex()) {
            val j = passos.getJSONObject(i)
            if (cancelar.get()) { synchronized(estado) { j.put("estado", "cancelado") }; continue }
            synchronized(estado) { j.put("estado", "rodando") }
            avisar()
            try {
                p.rodar(j)
                synchronized(estado) { j.put("estado", "pronto").remove("detalhe") }
            } catch (x: Rede.Cancelado) {
                synchronized(estado) { j.put("estado", "cancelado") }
            } catch (x: InterruptedException) {
                synchronized(estado) { j.put("estado", "cancelado") }
            } catch (x: Exception) {
                synchronized(estado) { j.put("estado", "erro").put("erro", mensagem(x)) }
            }
            avisar()
        }
        synchronized(estado) {
            val algumErro = (0 until passos.length()).any { passos.getJSONObject(it).optString("estado") == "erro" }
            estado.put("situacao", if (cancelar.get()) "cancelado" else if (algumErro) "erro" else "pronto").put("fim", System.currentTimeMillis())
        }
        avisar()
        return estado
    }

    private fun mensagem(x: Exception): String = when (x) {
        is java.net.UnknownHostException -> {
            val servidor = Regex("\"([^\"]+)\"").find(x.message ?: "")?.groupValues?.get(1) ?: x.message
            "Sem internet: o celular não achou o servidor $servidor. Confira a conexão e tente de novo."
        }
        is java.net.SocketTimeoutException -> "A conexão parou de responder. Tente de novo."
        is Escolhas.Invalida -> x.message ?: "escolha inválida"
        else -> x.message ?: x::class.java.simpleName
    }

    private fun avisar() {
        val copia = synchronized(estado) { JSONObject(estado.toString()) }
        mudou(copia)
    }

    private fun progresso(p: JSONObject, feito: Long, total: Long, detalhe: String? = null) {
        synchronized(estado) {
            p.put("feito", feito).put("total", total)
            if (detalhe != null) p.put("detalhe", detalhe)
        }
        avisar()
    }

    private fun espaco(bytes: Long, pasta: File) {
        pasta.mkdirs()
        val livre = pasta.usableSpace
        val folga = 500L * 1024 * 1024
        if (livre < bytes + folga) throw Rede.Falha("Falta espaço: precisa de ${gb(bytes + folga)} e há ${gb(livre)} livres.")
    }

    // ---------- passos ----------

    /** Apaga o que não foi escolhido desta vez: livros do catálogo, recortes antigos e outros modelos. */
    private fun limpar(e: Escolhas, p: JSONObject) {
        var liberado = 0L
        fun apagar(f: File) { val t = f.length(); if (f.delete()) liberado += t }
        biblioteca.listFiles()?.forEach { f ->
            val id = Kiwix.CATALOGO.firstOrNull { f.name.matches(Regex("${Regex.escape(it.id)}_\\d{4}-\\d{2}\\.zim(\\.parcial)?")) }?.id
            if (id != null && id !in e.biblioteca) apagar(f)
        }
        if (e.mapas == null) mapas.listFiles()?.forEach { f -> if (f.name.endsWith(".pmtiles") || f.name == "areas.json" || f.name == "locais.json") apagar(f) }
        val modelo = e.modelo?.let { IA.MODELOS.getValue(it).arquivo }
        ia.listFiles()?.forEach { f -> if (f.name.endsWith(".gguf") && f.name != modelo || f.name.endsWith(".parcial") && f.name != "$modelo.parcial") apagar(f) }
        if (liberado > 0) synchronized(estado) { p.put("detalhe", "${gb(liberado)} liberados") }
    }

    private fun mapas(m: Escolhas.Mapas, p: JSONObject) {
        mapas.mkdirs()
        val recortes = Areas.recortes(m, regioes)
        progresso(p, 0, 0, "Procurando o mapa-múndi mais recente")
        val build = buildRecente() ?: throw Rede.Falha("O servidor do Protomaps não respondeu. O celular está com internet?")
        val origem = Rede.origemHttp(build)
        for ((i, r) in recortes.withIndex()) {
            if (cancelar.get()) throw Rede.Cancelado()
            val destino = File(mapas, r.arquivo)
            Pmtiles.recortar(origem, r.caixa, r.zoom, destino, File(mapas, ".recorte.temp"), cancelado = cancelar::get) { pr ->
                val etapa = if (pr.etapa == "tiles") "baixando" else "lendo o índice"
                progresso(p, pr.feito, pr.total, "${r.nome} (${i + 1} de ${recortes.size}): $etapa")
            }
        }
        // Recortes de escolhas antigas saem; areas.json lista só os de agora, na ordem do maior para o menor.
        val agora = recortes.map { it.arquivo }.toSet()
        mapas.listFiles()?.forEach { f -> if (f.name.endsWith(".pmtiles") && f.name !in agora) f.delete() }
        val areas = JSONArray(recortes.map { JSONObject().put("nome", it.nome).put("arquivo", it.arquivo) })
        gravar(File(mapas, "areas.json"), areas.toString())

        val caixas = if (m.locais) m.cidades.map { it.caixa } else emptyList()
        if (caixas.isEmpty()) {
            File(mapas, "locais.json").delete()
        } else {
            progresso(p, 0, 0, "Farmácias, hospitais e lojas de material de construção")
            val resposta = JSONObject(Rede.texto(Locais.url(caixas), 32 * 1024 * 1024))
            val locais = Locais.converter(resposta)
            if (locais.getJSONArray("features").length() > 0) gravar(File(mapas, "locais.json"), locais.toString())
        }
    }

    /** Tamanho dos recortes antes de baixar: lê só os diretórios do mapa-múndi que tocam as áreas. */
    fun medirMapas(m: Escolhas.Mapas): Long {
        val build = buildRecente() ?: throw Rede.Falha("O servidor do Protomaps não respondeu. O celular está com internet?")
        val origem = Rede.origemHttp(build)
        return Areas.recortes(m, regioes).sumOf { Pmtiles.planejar(origem, it.caixa, it.zoom, cancelado = cancelar::get).bytes }
    }

    /** Build diária do Protomaps mais recente dos últimos 10 dias. */
    private fun buildRecente(): String? {
        val hoje = LocalDate.now(ZoneOffset.UTC)
        for (d in 0L..9L) {
            val url = "$protomaps/${hoje.minusDays(d).format(DateTimeFormatter.BASIC_ISO_DATE)}.pmtiles"
            try {
                if (Rede.tamanho(url) != null) return url
            } catch (_: java.io.IOException) {
                if (d == 0L && cancelar.get()) return null
            }
        }
        return null
    }

    private fun livro(id: String, p: JSONObject) {
        biblioteca.mkdirs()
        progresso(p, 0, 0, "Procurando a versão mais recente")
        val v = Kiwix.versao(id) ?: throw Rede.Falha("O Kiwix não tem mais este livro ($id).")
        val destino = File(biblioteca, v.arquivo)
        val sha = if (v.oficial) Kiwix.sha256(v) else null
        if (sha == null && destino.exists() && Zim.confere(destino, cancelar::get)) return
        if (!destino.exists() || sha == null) espaco((v.tamanho ?: 0) - (File(destino.path + ".parcial").length()), biblioteca)
        Rede.baixar(v.url, destino, sha, cancelar::get, { f, t -> progresso(p, f, t, if (v.oficial) null else "pelo espelho do Kiwix") }) {
            progresso(p, 0, 0, "Conferindo o arquivo")
        }
        if (sha == null) {
            progresso(p, 0, 0, "Conferindo o arquivo")
            if (!Zim.confere(destino, cancelar::get)) {
                destino.delete()
                throw Rede.Falha("O arquivo baixado do espelho veio com defeito. Tente de novo.")
            }
        }
        // Versões antigas do mesmo livro saem: a nova já está conferida.
        biblioteca.listFiles()?.forEach { f ->
            if (f.name != v.arquivo && f.name.matches(Regex("${Regex.escape(id)}_\\d{4}-\\d{2}\\.zim"))) f.delete()
        }
    }

    private fun modelo(m: IA.Modelo, p: JSONObject) {
        ia.mkdirs()
        progresso(p, 0, 0, "Procurando o arquivo do modelo")
        val a = IA.arquivo(m)
        val destino = File(ia, m.arquivo)
        if (!destino.exists()) espaco(a.tamanho - File(destino.path + ".parcial").length(), ia)
        Rede.baixar(a.url, destino, a.sha256, cancelar::get, { f, t -> progresso(p, f, t, null) }) {
            progresso(p, 0, 0, "Conferindo o arquivo")
        }
    }

    private fun gravar(f: File, texto: String) {
        val parcial = File(f.path + ".parcial")
        parcial.writeText(texto)
        if (!parcial.renameTo(f)) { f.delete(); parcial.renameTo(f) }
    }

    companion object {
        fun gb(bytes: Long): String = if (bytes >= 1024L * 1024 * 1024) "%.1f GB".format(bytes / 1024.0 / 1024 / 1024).replace('.', ',')
        else "${bytes / 1024 / 1024} MB"
    }
}
