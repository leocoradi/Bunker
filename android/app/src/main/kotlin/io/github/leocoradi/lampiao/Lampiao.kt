package io.github.leocoradi.lampiao

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import lampiao.nucleo.IA
import lampiao.nucleo.Kiwix
import lampiao.nucleo.Regioes
import lampiao.nucleo.Zim
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Estado do app guardado no aparelho: onde fica o conteúdo, o que foi escolhido, o andamento dos downloads
 * e os livros abertos. Um só por processo (as telas e o serviço de downloads usam o mesmo).
 */
object Lampiao {
    private lateinit var app: Context
    private val trava = Any()

    fun iniciar(c: Context) {
        if (!::app.isInitialized) app = c.applicationContext
    }

    val regioes: Regioes by lazy { Regioes(app.assets.open("www/instalar/regioes.json").bufferedReader().readText()) }

    // ---------- armazenamento ----------

    class Volume(val id: Int, val nome: String, val pasta: File)

    /** Memória do celular e cartões de memória montados (pastas do app: sem pedir permissão, somem ao desinstalar). */
    fun volumes(): List<Volume> = app.getExternalFilesDirs(null).withIndex().mapNotNull { (i, d) ->
        if (d == null || Environment.getExternalStorageState(d) != Environment.MEDIA_MOUNTED) null
        else Volume(i, if (i == 0) "Memória do celular" else if (i == 1) "Cartão de memória" else "Cartão de memória $i", d)
    }

    private val config get() = File(app.filesDir, "estado").apply { mkdirs() }
    fun pastaEstado(): File = config

    var volumeEscolhido: Int
        get() = File(config, "armazenamento").takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 0
        set(v) = gravar(File(config, "armazenamento"), v.toString())

    /** Pasta do conteúdo (biblioteca/, mapas/, ia/) no volume escolhido. */
    fun base(): File {
        val v = volumes().firstOrNull { it.id == volumeEscolhido } ?: volumes().firstOrNull()
            ?: throw IllegalStateException("Nenhum armazenamento disponível.")
        return File(v.pasta, "conteudo").apply { mkdirs() }
    }

    fun gravar(f: File, texto: String) {
        val p = File(f.path + ".parcial")
        p.writeText(texto)
        if (!p.renameTo(f)) { f.delete(); p.renameTo(f) }
    }

    // ---------- preferências (tela Configurações) ----------

    /** "auto" (segue o celular), "claro" ou "escuro". */
    var tema: String
        get() = File(config, "tema").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it in TEMAS } ?: "auto"
        set(v) { require(v in TEMAS) { "tema inválido" }; gravar(File(config, "tema"), v) }
    val TEMAS = setOf("auto", "claro", "escuro")

    /** Procurar versão nova uma vez por dia, ao abrir o app (ligado se a pessoa não mudou). */
    var atualizarSozinho: Boolean
        get() = File(config, "atualizar").takeIf { it.exists() }?.readText()?.trim() != "nao"
        set(v) = gravar(File(config, "atualizar"), if (v) "sim" else "nao")

    var ultimaProcura: Long
        get() = File(config, "ultima-procura").takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() ?: 0L
        set(v) = gravar(File(config, "ultima-procura"), v.toString())

    // ---------- escolhas e downloads ----------

    var escolhas: JSONObject?
        get() = synchronized(trava) { File(config, "escolhas.json").takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() } }
        set(v) = synchronized(trava) { if (v == null) File(config, "escolhas.json").delete() else gravar(File(config, "escolhas.json"), v.toString()) }

    /** Andamento dos downloads; um download que estava rodando quando o processo morreu aparece como interrompido. */
    var tarefa: JSONObject?
        get() = synchronized(trava) {
            val t = File(config, "tarefa.json").takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() } ?: return null
            if (t.optString("situacao") == "baixando" && !Downloads.rodando) {
                t.put("situacao", "interrompido")
                val ps = t.optJSONArray("passos") ?: JSONArray()
                for (i in 0 until ps.length()) ps.getJSONObject(i).let { if (it.optString("estado") in setOf("rodando", "esperando")) it.put("estado", "interrompido") }
            }
            t
        }
        set(v) = synchronized(trava) { if (v == null) File(config, "tarefa.json").delete() else gravar(File(config, "tarefa.json"), v.toString()) }

    fun ramGb(): Int {
        val m = ActivityManager.MemoryInfo()
        (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(m)
        // O sistema reserva uma parte: 8 GB aparecem como ~7,4. Arredonda para o tamanho de venda.
        return (m.totalMem / 1024.0 / 1024 / 1024).let { gb -> listOf(2, 3, 4, 6, 8, 12, 16, 24).firstOrNull { it >= gb - 0.1 } ?: gb.roundToInt() }
    }

    // ---------- livros ----------

    private class Aberto(val zim: Zim, val modificado: Long)
    private val abertos = ConcurrentHashMap<String, Aberto>()

    /** Livros baixados: id = nome do arquivo sem .zim. */
    fun arquivosZim(): List<File> = runCatching { File(base(), "biblioteca").listFiles { f -> f.name.endsWith(".zim") }?.sortedBy { it.name } }.getOrNull() ?: emptyList()

    fun zim(id: String): Zim? {
        if (!Regex("[A-Za-z0-9_.-]+").matches(id)) return null
        val f = File(File(base(), "biblioteca"), "$id.zim")
        if (!f.isFile) return null
        abertos[id]?.let { if (it.modificado == f.lastModified()) return it.zim else { abertos.remove(id); it.zim.close() } }
        return synchronized(abertos) {
            abertos[id]?.zim ?: Zim(f).also { abertos[id] = Aberto(it, f.lastModified()) }
        }
    }

    /** Todos os livros baixados (id → Zim), na ordem do catálogo: a Wikipédia médica antes da geral. */
    fun livrosAbertos(): Map<String, Zim> {
        val ordem = listOf("wikipedia_pt_medicine") + Kiwix.CATALOGO.map { it.id }
        return arquivosZim().map { it.name.removeSuffix(".zim") }
            .sortedBy { id -> ordem.indexOfFirst { id.startsWith(it + "_") }.let { if (it < 0) Int.MAX_VALUE else it } }
            .mapNotNull { id -> runCatching { zim(id) }.getOrNull()?.let { id to it } }
            .toMap(LinkedHashMap())
    }

    /** Fecha os livros abertos (antes de apagar ou trocar arquivos). */
    fun fecharLivros() {
        for (a in abertos.values) runCatching { a.zim.close() }
        abertos.clear()
    }

    fun livros(): JSONArray {
        val a = JSONArray()
        for (f in arquivosZim()) {
            val id = f.name.removeSuffix(".zim")
            val z = runCatching { zim(id) }.getOrNull() ?: continue
            val inicial = runCatching { z.paginaInicial()?.let(z::caminhoDe) }.getOrNull()
            a.put(JSONObject()
                .put("id", id)
                .put("titulo", runCatching { z.metadado("Title") }.getOrNull()?.takeIf { it.isNotBlank() } ?: Kiwix.CATALOGO.firstOrNull { id.startsWith(it.id + "_") }?.nome ?: id)
                .put("descricao", runCatching { z.metadado("Description") }.getOrNull() ?: "")
                .put("tamanho", f.length())
                .put("inicial", inicial ?: JSONObject.NULL))
        }
        return a
    }

    fun estado(): JSONObject {
        val vs = volumes()
        val base = runCatching { base() }.getOrNull()
        val zims = arquivosZim().map { it.name }
        val modelo = escolhas?.optString("modelo")?.takeIf { it.isNotEmpty() && it != "null" }
        val temIa = IA.MODELOS.values.firstOrNull { m -> base != null && File(File(base, "ia"), m.arquivo).isFile }?.chave
        val areas = runCatching { JSONArray(File(File(base, "mapas"), "areas.json").readText()) }.getOrNull()
        return JSONObject()
            .put("armazenamentos", JSONArray(vs.map { v ->
                JSONObject().put("id", v.id).put("nome", v.nome).put("livre", v.pasta.usableSpace).put("total", v.pasta.totalSpace)
            }))
            .put("armazenamento", vs.firstOrNull { it.id == volumeEscolhido }?.id ?: vs.firstOrNull()?.id ?: 0)
            .put("ramGb", ramGb())
            .put("escolhas", escolhas ?: JSONObject.NULL)
            .put("tarefa", tarefa ?: JSONObject.NULL)
            .put("tem", JSONObject()
                .put("biblioteca", JSONArray(Kiwix.baixados(zims).toList()))
                .put("mapas", (areas?.length() ?: 0) > 0)
                .put("ia", temIa ?: JSONObject.NULL))
            .put("livros", livros())
            .put("areas", JSONArray((0 until (areas?.length() ?: 0)).map { areas!!.getJSONObject(it).optString("nome") }))
            .put("modeloEscolhido", modelo ?: JSONObject.NULL)
            .put("atualizacao", Atualizador.estado)
            .put("usado", JSONObject().apply {
                for (p in listOf("biblioteca", "mapas", "ia")) put(p, base?.let { b -> File(b, p).listFiles()?.sumOf { it.length() } } ?: 0L)
            })
    }
}
