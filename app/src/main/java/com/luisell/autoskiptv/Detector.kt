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
}
