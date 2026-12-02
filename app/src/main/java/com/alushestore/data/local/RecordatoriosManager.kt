package com.alushestore.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Con cuánta anticipación avisa la agenda antes de cada entrega.
 * Se elige en la app; vale para todas las entregas.
 */
class RecordatoriosManager private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("alushe_recordatorios", Context.MODE_PRIVATE)

    private val _minutos = MutableStateFlow(leer())
    /** Minutos antes de la entrega en que suena cada aviso */
    val minutos: StateFlow<Set<Int>> = _minutos.asStateFlow()

    private fun leer(): Set<Int> =
        prefs.getStringSet(KEY, null)?.mapNotNull { it.toIntOrNull() }?.toSet() ?: PREDETERMINADOS

    fun guardar(minutos: Set<Int>) {
        prefs.edit().putStringSet(KEY, minutos.map { it.toString() }.toSet()).apply()
        _minutos.value = minutos
    }

    companion object {
        private const val KEY = "minutos_antes"

        /** Lo que se puede elegir, de más a menos anticipación */
        val OPCIONES = listOf(300, 120, 60, 30, 15)
        val PREDETERMINADOS = setOf(300, 30, 15)

        fun etiqueta(min: Int): String = if (min >= 60) "${min / 60} h" else "$min min"

        @Volatile
        private var INSTANCE: RecordatoriosManager? = null

        fun getInstance(context: Context): RecordatoriosManager =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: RecordatoriosManager(context).also { INSTANCE = it }
            }
    }
}
