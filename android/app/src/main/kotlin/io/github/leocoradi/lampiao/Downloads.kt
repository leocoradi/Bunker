package io.github.leocoradi.lampiao

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import lampiao.nucleo.Escolhas
import lampiao.nucleo.Instalador
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/**
 * Serviço em primeiro plano que baixa o que foi escolhido na instalação. Segue com a tela apagada e mostra
 * o andamento na notificação. Um só por vez; "parar" cancela e o que já baixou fica para a próxima.
 */
class Downloads : Service() {
    companion object {
        private const val CANAL = "downloads"
        private const val NOTIFICACAO = 1
        private const val PARAR = "parar"

        @Volatile var rodando = false
            private set
        @Volatile private var atual: Instalador? = null

        fun comecar(c: Context) {
            c.startForegroundService(Intent(c, Downloads::class.java))
        }

        fun parar() {
            atual?.cancelar?.set(true)
        }
    }

    private var trava: PowerManager.WakeLock? = null
    private var ultimaNotificacao = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Lampiao.iniciar(this)
        if (intent?.action == PARAR) { parar(); return START_NOT_STICKY }
        entrarEmPrimeiroPlano(notificacao("Preparando os downloads", null, 0, 0))
        synchronized(Companion) {
            if (rodando) return START_NOT_STICKY
            rodando = true
        }
        trava = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lampiao:downloads").apply { acquire(6 * 60 * 60 * 1000L) }
        thread(name = "lampiao-downloads") { trabalhar() }
        return START_NOT_STICKY
    }

    private fun trabalhar() {
        var fim: JSONObject? = null
        try {
            val bruto = Lampiao.escolhas ?: throw IllegalStateException("Nada escolhido.")
            val escolhas = Escolhas.ler(bruto, Lampiao.regioes)
            val base = Lampiao.base()
            Lampiao.fecharLivros()
            IALocal.parar.set(true)
            IALocal.fechar()
            val inst = Instalador(base, Lampiao.regioes, ::mudou)
            atual = inst
            fim = inst.rodar(escolhas)
        } catch (e: Exception) {
            android.util.Log.w("Lampiao", "downloads", e)
            fim = JSONObject().put("situacao", "erro").put("erro", e.message ?: "Erro nos downloads.")
                .put("passos", Lampiao.tarefa?.optJSONArray("passos") ?: org.json.JSONArray())
            Lampiao.tarefa = fim
        } finally {
            atual = null
            rodando = false
            runCatching { trava?.takeIf { it.isHeld }?.release() }
            Lampiao.fecharLivros()
            avisoFinal(fim)
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
    }

    private fun mudou(estado: JSONObject) {
        Lampiao.tarefa = estado
        // A notificação muda no máximo uma vez por segundo (o sistema descarta o excesso).
        val agora = System.currentTimeMillis()
        if (agora - ultimaNotificacao < 1000) return
        ultimaNotificacao = agora
        val passos = estado.optJSONArray("passos") ?: return
        val i = (0 until passos.length()).firstOrNull { passos.getJSONObject(it).optString("estado") == "rodando" } ?: return
        val p = passos.getJSONObject(i)
        val titulo = "${p.optString("nome")} (${i + 1} de ${passos.length()})"
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICACAO, notificacao(titulo, p.optString("detalhe").ifEmpty { null }, p.optLong("feito"), p.optLong("total")))
    }

    private fun avisoFinal(fim: JSONObject?) {
        val texto = when (fim?.optString("situacao")) {
            "pronto" -> "Tudo baixado. O Lampião funciona sem internet."
            "cancelado" -> "Downloads parados. O que já baixou fica guardado."
            else -> "Algum download falhou. Abra o app para tentar de novo."
        }
        val n = Notification.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_notificacao)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(texto)
            .setContentIntent(abrirApp())
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICACAO + 1, n)
    }

    private fun abrirApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, Principal::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notificacao(titulo: String, texto: String?, feito: Long, total: Long): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CANAL) == null) {
            manager.createNotificationChannel(NotificationChannel(CANAL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        }
        val parar = PendingIntent.getService(
            this, 1, Intent(this, Downloads::class.java).setAction(PARAR), PendingIntent.FLAG_IMMUTABLE,
        )
        val b = Notification.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_notificacao)
            .setContentTitle(titulo)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(abrirApp())
            .addAction(Notification.Action.Builder(null, "Parar", parar).build())
        if (texto != null) b.setContentText(texto)
        // Progresso em %: total pode passar de Int (arquivos de vários GB).
        if (total > 0) b.setProgress(1000, (1000 * feito / total).toInt(), false) else b.setProgress(0, 0, true)
        return b.build()
    }

    private fun entrarEmPrimeiroPlano(n: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(NOTIFICACAO, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(NOTIFICACAO, n)
    }

    /** Android 15: serviço dataSync tem limite de 6 h por dia. Para com calma; o usuário retoma depois. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        parar()
    }

    override fun onDestroy() {
        parar()
        super.onDestroy()
    }
}

/** Apaga o conteúdo de um armazenamento que deixou de ser usado (troca de memória do celular para cartão ou o contrário). */
internal fun apagarConteudo(pasta: File) {
    File(pasta, "conteudo").deleteRecursively()
}
