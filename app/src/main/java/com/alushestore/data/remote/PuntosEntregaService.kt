package com.alushestore.data.remote

import android.content.Context
import com.alushestore.BuildConfig
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Un punto de entrega de alushe.store, tal como está en `puntos_entrega` */
data class PuntoEntrega(
    val id: String,
    val nombre: String,
    /** Hora fija del punto, como la escriben en la web: "4:30 pm" */
    val hora: String? = null,
    @SerializedName("maps_url") val mapsUrl: String? = null,
    /** Foto de referencia del lugar */
    @SerializedName("ref_img") val refImg: String? = null,
    @SerializedName("croquis_img") val croquisImg: String? = null,
    val orden: Int = 0,
    val activo: Boolean = true
) {
    /** La hora del punto en minutos desde medianoche, o null si no se entiende */
    val minutosDelDia: Int? get() = hora?.let { leerHora(it) }

    companion object {
        /** "4:30 pm" → 990. Acepta "4 pm", "16:30" y espacios o puntos de más. */
        fun leerHora(texto: String): Int? {
            val t = texto.lowercase().replace(".", "").replace(" ", "")
            val m = Regex("""^(\d{1,2})(?::(\d{2}))?(am|pm)?$""").matchEntire(t) ?: return null
            var h = m.groupValues[1].toInt()
            val min = m.groupValues[2].ifEmpty { "0" }.toInt()
            when (m.groupValues[3]) {
                "pm" -> if (h < 12) h += 12
                "am" -> if (h == 12) h = 0
            }
            if (h !in 0..23 || min !in 0..59) return null
            return h * 60 + min
        }
    }
}

/**
 * Lee los puntos de entrega del sitio. La lectura es pública (no hace falta
 * emparejar), y la última lista buena se guarda en el teléfono para que la
 * agenda funcione sin internet.
 */
class PuntosEntregaService(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("alushe_puntos", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val tipo = object : TypeToken<List<PuntoEntrega>>() {}.type

    fun guardados(): List<PuntoEntrega> =
        prefs.getString(KEY, null)?.let { runCatching { gson.fromJson<List<PuntoEntrega>>(it, tipo) }.getOrNull() }
            .orEmpty()
            .filter { it.activo }
            .sortedBy { it.orden }

    /** Trae la lista fresca; si falla la red, devuelve la guardada */
    suspend fun actualizar(): List<PuntoEntrega> = withContext(Dispatchers.IO) {
        val base = BuildConfig.SUPABASE_URL
        val key = BuildConfig.SUPABASE_KEY
        if (base.isBlank() || key.isBlank()) return@withContext guardados()
        try {
            val conn = (URL("$base/rest/v1/puntos_entrega?select=*&order=orden.asc").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("apikey", key)
                setRequestProperty("Authorization", "Bearer $key")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode !in 200..299) return@withContext guardados()
                val cuerpo = conn.inputStream.bufferedReader().use { it.readText() }
                gson.fromJson<List<PuntoEntrega>>(cuerpo, tipo) // valida antes de guardar
                prefs.edit().putString(KEY, cuerpo).apply()
            } finally {
                conn.disconnect()
            }
            guardados()
        } catch (_: Exception) {
            guardados()
        }
    }

    private companion object {
        const val KEY = "puntos_json"
    }
}
