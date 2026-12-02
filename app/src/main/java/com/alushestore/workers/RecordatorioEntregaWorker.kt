package com.alushestore.workers

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.alushestore.MainActivity
import com.alushestore.R
import com.alushestore.data.local.AlusheDatabase
import com.alushestore.data.local.RecordatoriosManager
import com.alushestore.data.local.entities.EntregaEntity
import com.alushestore.ui.components.toMXN
import com.alushestore.ui.widgets.AlusheWidgetUpdater
import java.util.concurrent.TimeUnit

/** Suena antes de una entrega. Si la entrega ya se hizo, se canceló o cambió de hora, no avisa. */
class RecordatorioEntregaWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getLong(K_ID, -1)
        val fechaProgramada = inputData.getLong(K_FECHA, -1)
        val minutos = inputData.getInt(K_MIN, 0)
        val entrega = AlusheDatabase.getDatabase(applicationContext).entregaDao().porId(id) ?: return Result.success()
        if (!entrega.esPendiente || entrega.fecha != fechaProgramada) return Result.success()
        AgendaRecordatorios.notificar(applicationContext, entrega, minutos)
        return Result.success()
    }

    companion object {
        const val K_ID = "entrega_id"
        const val K_FECHA = "fecha"
        const val K_MIN = "minutos"
    }
}

/** Programa, cancela y muestra los avisos de la agenda */
object AgendaRecordatorios {

    const val CANAL = "agenda_entregas"
    const val EXTRA_ENTREGA_ID = "extra_entrega_id"

    private fun tag(id: Long) = "entrega_$id"

    /** Reemplaza los avisos de una entrega con los minutos elegidos en la app */
    fun programar(context: Context, entrega: EntregaEntity) {
        val wm = WorkManager.getInstance(context)
        wm.cancelAllWorkByTag(tag(entrega.id))
        if (!entrega.esPendiente) return
        val ahora = System.currentTimeMillis()
        RecordatoriosManager.getInstance(context).minutos.value.forEach { min ->
            val cuando = entrega.fecha - min * 60_000L
            if (cuando <= ahora) return@forEach
            val req = OneTimeWorkRequestBuilder<RecordatorioEntregaWorker>()
                .setInitialDelay(cuando - ahora, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(
                    RecordatorioEntregaWorker.K_ID to entrega.id,
                    RecordatorioEntregaWorker.K_FECHA to entrega.fecha,
                    RecordatorioEntregaWorker.K_MIN to min
                ))
                .addTag(tag(entrega.id))
                .build()
            wm.enqueueUniqueWork("${tag(entrega.id)}_$min", ExistingWorkPolicy.REPLACE, req)
        }
    }

    fun cancelar(context: Context, entregaId: Long) {
        WorkManager.getInstance(context).cancelAllWorkByTag(tag(entregaId))
        NotificationManagerCompat.from(context).cancel(entregaId.toInt())
    }

    /** Tras cambiar los minutos de aviso, vuelve a armar todos los pendientes */
    suspend fun reprogramarTodas(context: Context) {
        AlusheDatabase.getDatabase(context).entregaDao()
            .pendientesDesde(System.currentTimeMillis())
            .forEach { programar(context, it) }
    }

    fun crearCanal(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(CANAL, "Agenda de entregas", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Avisos antes de cada entrega agendada"
                enableVibration(true)
            }
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.createNotificationChannel(canal)
        }
    }

    /** Abre Maps en el punto o en el domicilio */
    fun intentMapa(entrega: EntregaEntity): Intent {
        val uri = entrega.mapsUrl?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
            ?: Uri.parse("geo:0,0?q=" + Uri.encode(entrega.lugar))
        return Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun notificar(context: Context, entrega: EntregaEntity, minutos: Int) {
        crearCanal(context)
        val cuanto = RecordatoriosManager.etiqueta(minutos)

        val abrir = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlusheWidgetUpdater.EXTRA_ACTION, AlusheWidgetUpdater.ACTION_AGENDA)
            putExtra(EXTRA_ENTREGA_ID, entrega.id)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val piAbrir = PendingIntent.getActivity(context, entrega.id.toInt(), abrir, flags)
        val piMapa = PendingIntent.getActivity(context, 50_000 + entrega.id.toInt(), intentMapa(entrega), flags)

        val para = entrega.clienteNombre.takeIf { it.isNotBlank() }?.let { " para $it" }.orEmpty()
        val texto = "${entrega.descripcion}$para, cobrar ${entrega.total.toMXN()}"

        val n = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_notification_entrega)
            .setContentTitle("Entrega en $cuanto · ${entrega.lugar}")
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setColor(0xFF25D366.toInt())
            .setAutoCancel(true)
            .setContentIntent(piAbrir)
            .addAction(0, "Cómo llegar", piMapa)
            .addAction(0, "Entregada", piAbrir)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(entrega.id.toInt(), n)
        } catch (_: SecurityException) {
            // Sin permiso de notificaciones no hay nada que hacer
        }
    }
}
