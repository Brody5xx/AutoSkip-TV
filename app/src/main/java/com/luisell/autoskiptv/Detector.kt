package com.luisell.autoskiptv

import java.util.Locale

/** Decide si un texto de la pantalla es el botón "Omitir anuncio". */
object Detector {

    // "Omitir" / "Saltar" en varios idiomas
    private val palabrasOmitir = listOf(
        "skip", "omitir", "saltar", "pular", "passer", "ignorer", "überspringen",
        "salta", "ignora", "overslaan", "pomiń", "пропустить", "atla", "lewati",
        "bỏ qua", "跳过", "跳過", "スキップ", "건너뛰기", "تخطي", "छोड़ें"
    )

    // "Anuncio" en varios idiomas
    private val palabrasAnuncio = listOf(
        "ad", "ads", "anuncio", "anuncios", "publicidad", "anúncio", "anúncios",
        "annonce", "annonces", "werbung", "annuncio", "annunci", "advertentie",
        "reklama", "реклам", "reklam", "iklan", "quảng cáo", "广告", "廣告",
        "広告", "광고", "إعلان", "विज्ञापन"
    )

    fun esBotonOmitir(texto: String, id: String): Boolean {
        val idMin = id.lowercase(Locale.ROOT)
        // Nombre interno del botón en YouTube (si la app lo muestra)
        if (idMin.contains("skip_ad") || idMin.contains("skip_button") || idMin.contains("ad_skip")) return true

        // Quitar la cuenta regresiva y símbolos: "Saltar 5", "Skip ▶|" -> "saltar", "skip"
        val t = texto.lowercase(Locale.ROOT)
            .replace(Regex("[0-9▶|►⏭›»>:()\\[\\]]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty() || t.length > 40) return false
        val tieneOmitir = palabrasOmitir.any { t.contains(it) }
        if (!tieneOmitir) return false
        // "Skip" solo, o "Skip ad", "Omitir anuncios", etc.
        if (palabrasOmitir.any { t == it }) return true
        val palabras = t.split(Regex("[\\s>›»]+"))
        return palabrasAnuncio.any { a ->
            if (a.length <= 3) palabras.contains(a) else t.contains(a)
        }
    }

    enum class Estado { LISTO, CUENTA_REGRESIVA, NADA }

    // Palabras de "en X segundos": "Saltar en 5", "Skip in 5", "Pular em 5"
    private val palabrasEspera = setOf("en", "in", "em", "dans", "za", "через", "sau", "dalam")

    /** Para el texto leído en la foto: ¿el botón "Saltar" ya se puede presionar? */
    fun estadoSaltar(texto: String): Estado {
        val t = texto.lowercase(Locale.ROOT)
            .replace(Regex("[0-9▶|►⏭›»>:+()\\[\\]]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty() || t.length > 30) return Estado.NADA
        val palabras = t.split(" ")
        val tieneSaltar = palabrasOmitir.any { o -> palabras.contains(o) || (o.length > 3 && t.startsWith(o)) }
        if (!tieneSaltar) return Estado.NADA
        if (palabras.any { it in palabrasEspera }) return Estado.CUENTA_REGRESIVA
        // Solo "Saltar" o "Saltar anuncio(s)": nada más (para no confundir con otros textos)
        val resto = palabras.filter { p -> palabrasOmitir.none { it == p } && palabrasAnuncio.none { it == p } }
        return if (resto.isEmpty()) Estado.LISTO else Estado.NADA
    }

    // Mensaje de YouTube cuando pausa el video por no usar el control
    private val frasesPausa = listOf(
        "seguir viendo", "sigues viendo", "seguir mirando", "sigues mirando", "continuar viendo",
        "continue watching", "still watching", "keep watching",
        "continuar assistindo", "continuer à regarder", "weiter ansehen", "continuare a guardare"
    )
    private val respuestasSi = setOf("sí", "si", "yes", "sim", "oui", "ja", "sì")

    /** ¿Está en pantalla el mensaje "¿Sigues viendo?" con su botón "Sí"? */
    fun esPreguntaSigues(lineas: List<String>): Boolean {
        val todo = lineas.joinToString(" ").lowercase(Locale.getDefault())
        val pregunta = frasesPausa.any { todo.contains(it) }
        val boton = lineas.any { it.trim().lowercase(Locale.getDefault()).trimEnd('.', '!') in respuestasSi }
        return pregunta && boton
    }

    /** De "Saltar en 5" saca el 5 (segundos que faltan). */
    fun segundosCuenta(texto: String): Int? =
        Regex("(\\d{1,2})").find(texto)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..30 }

    /** ¿Esta palabra sola es "Saltar" / "Skip" / "Omitir"...? */
    fun esPalabraSaltar(palabra: String): Boolean {
        val w = palabra.lowercase(Locale.ROOT).trim().trim('.', ',', '!', '▶', '|')
        return palabrasOmitir.any { it == w }
    }
}
