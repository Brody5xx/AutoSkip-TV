package com.luisell.autoskiptv

import android.content.Context

/** Lo que la app guarda: encendido, modo diagnóstico y el contador. */
object Ajustes {
    private fun p(c: Context) = c.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    fun encendido(c: Context) = p(c).getBoolean("encendido", true)
    fun ponerEncendido(c: Context, v: Boolean) = p(c).edit().putBoolean("encendido", v).apply()

    fun diagnostico(c: Context) = p(c).getBoolean("diagnostico", false)
    fun ponerDiagnostico(c: Context, v: Boolean) = p(c).edit().putBoolean("diagnostico", v).apply()

    fun saltos(c: Context) = p(c).getInt("saltos", 0)
    fun sumarSalto(c: Context) = p(c).edit().putInt("saltos", saltos(c) + 1).apply()
    fun reiniciar(c: Context) = p(c).edit().putInt("saltos", 0).apply()

    fun metodo(c: Context) = p(c).getString("metodo", "") ?: ""
    fun guardarMetodo(c: Context, m: String) = p(c).edit().putString("metodo", m).apply()
}
