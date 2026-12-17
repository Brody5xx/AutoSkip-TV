package com.luisell.autoskiptv

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Notas para la pantalla de la app: lo que pasó y lo que se vio en YouTube. */
object Registro {
    @Volatile var servicioActivo = false
    @Volatile var ultimaRevision = 0L

    private val eventos = ArrayDeque<String>()
    private val elementos = LinkedHashMap<String, String>()
    private val hora = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    @Synchronized fun anotar(c: Context, texto: String) {
        if (!texto.startsWith("Vi el botón") && !texto.startsWith("Encontré")) ultimoUnico = ""
        eventos.addFirst("${hora.format(Date())}  $texto")
        while (eventos.size > 30) eventos.removeLast()
    }

    private var ultimoUnico = ""

    /** Anota algo solo si no es igual a lo último anotado (para no llenar la lista). */
    @Synchronized fun anotarUnaVez(c: Context, texto: String) {
        if (texto == ultimoUnico) return
        ultimoUnico = texto
        anotar(c, texto)
    }

    /** Modo diagnóstico: guarda los textos y nombres de botones que se ven en YouTube. */
    @Synchronized fun verElemento(id: String, texto: String, clic: Boolean, foco: Boolean) {
        val corto = id.substringAfter(":id/")
        val clave = "$corto|$texto"
        if (elementos.containsKey(clave)) return
        val marcas = buildString {
            if (clic) append(" [clic]")
            if (foco) append(" [foco]")
        }
        val linea = (if (corto.isNotBlank()) "$corto: " else "") + "\"${texto.take(60)}\"$marcas"
        elementos[clave] = linea
        while (elementos.size > 150) elementos.remove(elementos.keys.first())
    }

    @Synchronized fun textoEventos(): String =
        if (eventos.isEmpty()) "Todavía no ha pasado nada." else eventos.joinToString("\n")

    @Synchronized fun textoElementos(): String =
        if (elementos.isEmpty()) "Abre YouTube con el diagnóstico encendido y vuelve aquí."
        else elementos.values.reversed().joinToString("\n")

    @Synchronized fun borrarElementos() = elementos.clear()
}
