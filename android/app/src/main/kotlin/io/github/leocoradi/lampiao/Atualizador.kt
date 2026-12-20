package io.github.leocoradi.lampiao

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import lampiao.nucleo.Atualizacao
import lampiao.nucleo.Rede
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Atualização do app pelos lançamentos do GitHub: procura (sozinho uma vez por dia, ou quando a pessoa pede),
 * baixa conferindo o SHA-256 e entrega ao instalador do Android. Na primeira vez o Android pede confirmação
 * (e a permissão de instalar apps); do Android 12 em diante, as seguintes podem ir sem perguntar.
 */
object Atualizador {
    private const val DIA_MS = 24 * 3600_000L
    private val ocupado = AtomicBoolean(false)

    /** situacao: "nada", "procurando", "em-dia", "disponivel", "baixando", "instalando", "erro". */
    @Volatile var estado: JSONObject = JSONObject().put("situacao", "nada")
        private set
    @Volatile private var lancamento: Atualizacao.Lancamento? = null

    fun versao(c: Context): Pair<Long, String> {
        val p = c.packageManager.getPackageInfo(c.packageName, 0)
        @Suppress("DEPRECATION")
        val codigo = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
        return codigo to (p.versionName ?: "")
    }

    /** Na abertura do app: procura se a pessoa deixou e se faz mais de um dia. */
    fun talvezProcurar(c: Context) {
        if (!Lampiao.atualizarSozinho || System.currentTimeMillis() - Lampiao.ultimaProcura < DIA_MS) return
        Thread({ runCatching { procurar(c) } }, "lampiao-atualizacao").start()
    }

    fun procurar(c: Context): JSONObject {
        if (!ocupado.compareAndSet(false, true)) return estado
        try {
            estado = JSONObject().put("situacao", "procurando")
            val l = try {
                Atualizacao.buscar()
            } catch (e: Rede.Falha) {
                // 404: ainda não há lançamento publicado (ou o repositório não é público).
                if (e.message?.endsWith("404") == true) null else throw e
            }
            Lampiao.ultimaProcura = System.currentTimeMillis()
            lancamento = l
            estado = if (l != null && l.codigo > versao(c).first) {
                JSONObject().put("situacao", "disponivel").put("nome", l.nome).put("notas", l.notas).put("tamanho", l.tamanho)
            } else {
                JSONObject().put("situacao", "em-dia")
            }
        } catch (e: Exception) {
            estado = JSONObject().put("situacao", "erro").put("erro", Rede.explicar(e))
        } finally {
            ocupado.set(false)
        }
        return estado
    }

    /** Baixa e entrega ao instalador do Android. Devolve o estado (ou "permissao" se falta liberar a instalação). */
    fun instalar(c: Context): JSONObject {
        val l = lancamento ?: throw IllegalStateException("Procure a atualização antes.")
        if (Build.VERSION.SDK_INT >= 26 && !c.packageManager.canRequestPackageInstalls()) {
            c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return JSONObject().put("situacao", "permissao")
        }
        if (!ocupado.compareAndSet(false, true)) return estado
        try {
            val pasta = File(c.cacheDir, "atualizacao").apply { mkdirs() }
            val apk = File(pasta, Atualizacao.ARQUIVO)
            pasta.listFiles()?.forEach { if (it.name != apk.name && it.name != apk.name + ".parcial") it.delete() }
            estado = JSONObject().put("situacao", "baixando").put("feito", 0).put("total", l.tamanho)
            Rede.baixar(l.url, apk, l.sha256, progresso = { f, t -> estado = JSONObject().put("situacao", "baixando").put("feito", f).put("total", t) })
            estado = JSONObject().put("situacao", "instalando")
            val instalador = c.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(c.packageName)
                setSize(apk.length())
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = instalador.createSession(params)
            instalador.openSession(id).use { s ->
                s.openWrite("lampiao.apk", 0, apk.length()).use { saida ->
                    apk.inputStream().use { it.copyTo(saida, 1 shl 20) }
                    s.fsync(saida)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pi = PendingIntent.getBroadcast(c, id, Intent(c, ResultadoInstalacao::class.java).setPackage(c.packageName), flags)
                s.commit(pi.intentSender)
            }
        } catch (e: Exception) {
            estado = JSONObject().put("situacao", "erro").put("erro", Rede.explicar(e))
        } finally {
            ocupado.set(false)
        }
        return estado
    }

    internal fun falhou(mensagem: String) {
        estado = JSONObject().put("situacao", "erro").put("erro", mensagem)
    }
}

/** Resposta do instalador do Android: pede a confirmação da pessoa quando ele precisa, ou guarda o erro. */
class ResultadoInstalacao : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmar = (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else i.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                c.startActivity(confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // o app é reiniciado na versão nova
            else -> Atualizador.falhou(when (status) {
                PackageInstaller.STATUS_FAILURE_ABORTED -> "Instalação cancelada."
                PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                    "O Android recusou: a versão nova tem outra assinatura. Desinstale e instale de novo."
                PackageInstaller.STATUS_FAILURE_STORAGE -> "Falta espaço para instalar a versão nova."
                else -> i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "A instalação falhou."
            })
        }
    }
}
