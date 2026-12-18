package com.alushestore.audio

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Genera los sonidos de la app como audio PCM, sin archivos externos.
 *
 * Son los mismos que se escucharon en la vista previa: notas cortas con un
 * ataque rápido y caída exponencial (estilo "suave").
 */
object Sintetizador {

    const val FRECUENCIA = 44_100

    private val SUAVE = listOf(1.0 to 1.0, 4.0 to 0.08)

    private enum class Onda { SENO, TRIANGULO }

    /** Una nota: frecuencia, cuándo empieza y cuánto dura (segundos) */
    private data class Nota(val f: Double, val inicio: Double, val dur: Double)

    fun muestras(sonido: Sonido): FloatArray = when (sonido) {
        // Cobrar usa una grabación real (res/raw); esto sólo es por si faltara
        Sonido.VENTA -> notas(listOf(Nota(784.0, 0.0, 0.18), Nota(1047.0, 0.09, 0.35)))
        Sonido.ESCANEO -> notas(listOf(Nota(1568.0, 0.0, 0.09)))
        Sonido.AGREGAR -> notas(listOf(Nota(1175.0, 0.0, 0.06)))
        Sonido.LISTO -> notas(listOf(Nota(659.0, 0.0, 0.15), Nota(831.0, 0.08, 0.15), Nota(988.0, 0.16, 0.30)))
        Sonido.ERROR -> notas(listOf(Nota(220.0, 0.0, 0.16), Nota(196.0, 0.13, 0.22)), Onda.TRIANGULO, pico = 0.35, parciales = listOf(1.0 to 1.0))
        Sonido.QUITAR -> notas(listOf(Nota(659.0, 0.0, 0.12), Nota(494.0, 0.08, 0.22)))
        Sonido.META -> notas(listOf(Nota(523.0, 0.0, 0.14), Nota(659.0, 0.10, 0.14), Nota(784.0, 0.20, 0.14), Nota(1047.0, 0.30, 0.50)))
    }

    private fun lienzo(segundos: Double) = FloatArray((segundos * FRECUENCIA).toInt() + 1)

    private fun notas(
        lista: List<Nota>,
        onda: Onda = Onda.SENO,
        pico: Double = 0.3,
        parciales: List<Pair<Double, Double>> = SUAVE
    ): FloatArray {
        val buf = lienzo(lista.maxOf { it.inicio + it.dur } + 0.05)
        lista.forEach { agregarNota(buf, it, onda, pico, parciales) }
        return normalizar(buf)
    }

    /** Envolvente: ataque de 6 ms y caída exponencial hasta casi cero */
    private fun envolvente(t: Double, dur: Double, pico: Double): Double {
        val ataque = 0.006
        val piso = 0.0001
        return when {
            t < 0 || t > dur -> 0.0
            t < ataque -> piso * (pico / piso).pow(t / ataque)
            else -> pico * (piso / pico).pow((t - ataque) / (dur - ataque))
        }
    }

    private fun agregarNota(buf: FloatArray, n: Nota, onda: Onda, pico: Double, parciales: List<Pair<Double, Double>>) {
        val desde = (n.inicio * FRECUENCIA).toInt()
        val cuantas = (n.dur * FRECUENCIA).toInt()
        for (i in 0 until cuantas) {
            val idx = desde + i
            if (idx >= buf.size) break
            val t = i.toDouble() / FRECUENCIA
            var v = 0.0
            for ((mult, amp) in parciales) {
                val fase = 2 * PI * n.f * mult * t
                v += amp * when (onda) {
                    Onda.SENO -> sin(fase)
                    Onda.TRIANGULO -> (2 / PI) * kotlin.math.asin(sin(fase))
                }
            }
            buf[idx] += (v * envolvente(t, n.dur, pico)).toFloat()
        }
    }

    /** Deja el pico en 0.8 para que suene claro sin distorsionar */
    private fun normalizar(buf: FloatArray): FloatArray {
        var m = 0f
        buf.forEach { m = max(m, abs(it)) }
        if (m > 0f) {
            val k = 0.8f / m
            for (i in buf.indices) buf[i] *= k
        }
        return buf
    }

    /** PCM 16 bits mono dentro de un WAV */
    fun wav(muestras: FloatArray): ByteArray {
        val datos = ByteBuffer.allocate(muestras.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        muestras.forEach { datos.putShort((it.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()) }
        val pcm = datos.array()
        val cab = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(FRECUENCIA); putInt(FRECUENCIA * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(pcm.size)
        }
        return ByteArrayOutputStream().apply { write(cab.array()); write(pcm) }.toByteArray()
    }
}
