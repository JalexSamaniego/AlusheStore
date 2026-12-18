package com.alushestore.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.Executors

/** Las acciones que tienen sonido */
enum class Sonido { VENTA, ESCANEO, AGREGAR, LISTO, ERROR, QUITAR, META }

/**
 * Sonidos cortos que confirman lo que se acaba de hacer, con una vibración
 * ligera. El de cobrar es una grabación real de caja registradora
 * (`res/raw/cobrar_kaching.wav`); los demás se sintetizan la primera vez
 * (ver [Sintetizador]) y se guardan en el teléfono.
 *
 * - No suenan con el teléfono en silencio o en vibrar.
 * - Se apagan desde el menú ⋮ (sonidos y vibración por separado).
 * - Vienen activados de entrada.
 */
object Sonidos {

    private var pool: SoundPool? = null
    private val ids = mutableMapOf<Sonido, Int>()
    private var app: Context? = null
    private val hilo = Executors.newSingleThreadExecutor()

    private val _activos = MutableStateFlow(true)
    val activos: StateFlow<Boolean> = _activos.asStateFlow()
    private val _vibracion = MutableStateFlow(true)
    val vibracion: StateFlow<Boolean> = _vibracion.asStateFlow()

    private const val PREFS = "alushe_sonidos"
    /** Sube este número si cambia algún sonido, para que se vuelvan a generar */
    private const val VERSION = 1

    fun iniciar(context: Context) {
        if (app != null) return
        val ctx = context.applicationContext
        app = ctx
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _activos.value = prefs.getBoolean("sonidos", true)
        _vibracion.value = prefs.getBoolean("vibracion", true)

        val p = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        pool = p

        // Generar y cargar fuera del hilo principal
        hilo.execute {
            runCatching {
                // Cobrar: "Cash Register (Kaching)" de Modestas123123 en Pixabay
                // (Pixabay Content License: uso libre en apps, sin atribución),
                // recortado a 1 s y en mono.
                ids[Sonido.VENTA] = p.load(ctx, com.alushestore.R.raw.cobrar_kaching, 1)

                val dir = File(ctx.filesDir, "sonidos_v$VERSION").apply { mkdirs() }
                Sonido.values().filter { it != Sonido.VENTA }.forEach { s ->
                    val archivo = File(dir, "${s.name.lowercase()}.wav")
                    if (!archivo.exists() || archivo.length() == 0L) {
                        archivo.writeBytes(Sintetizador.wav(Sintetizador.muestras(s)))
                    }
                    ids[s] = p.load(archivo.absolutePath, 1)
                }
            }
        }
    }

    fun ponerActivos(valor: Boolean) {
        _activos.value = valor
        app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean("sonidos", valor)?.apply()
        if (valor) reproducir(Sonido.LISTO)
    }

    fun ponerVibracion(valor: Boolean) {
        _vibracion.value = valor
        app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean("vibracion", valor)?.apply()
        if (valor) vibrar(Sonido.LISTO)
    }

    /** Confirma una acción. Seguro de llamar desde cualquier hilo y sin contexto. */
    fun reproducir(sonido: Sonido) {
        val ctx = app ?: return
        val modo = (ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.ringerMode
            ?: AudioManager.RINGER_MODE_NORMAL
        if (_activos.value && modo == AudioManager.RINGER_MODE_NORMAL) {
            ids[sonido]?.let { pool?.play(it, 1f, 1f, 1, 0, 1f) }
        }
        if (_vibracion.value && modo != AudioManager.RINGER_MODE_SILENT) vibrar(sonido)
    }

    private fun vibrar(sonido: Sonido) {
        val ctx = app ?: return
        val vibrador: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrador?.hasVibrator() != true) return
        val efecto = when (sonido) {
            // El error se siente distinto: dos toques
            Sonido.ERROR -> VibrationEffect.createWaveform(longArrayOf(0, 35, 70, 35), -1)
            Sonido.AGREGAR, Sonido.ESCANEO -> VibrationEffect.createOneShot(12, 120)
            Sonido.META -> VibrationEffect.createWaveform(longArrayOf(0, 30, 50, 30, 50, 60), -1)
            else -> VibrationEffect.createOneShot(25, 160)
        }
        runCatching { vibrador.vibrate(efecto) }
    }
}
