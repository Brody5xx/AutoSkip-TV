package com.luisell.autoskiptv

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.util.concurrent.Executors
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * El "robot" de la app. Usa dos métodos:
 *  1) Leer los botones de la pantalla (sirve en YouTube del celular).
 *  2) Tomar una "foto" de la esquina de abajo, leer el texto "Saltar"
 *     y presionarlo (para YouTube de TV, que no deja leer sus botones).
 */
/** Una línea de texto leída en la foto y dónde está. */
data class Linea(
    val text: String,
    val caja: Rect?,
    // Qué tan oscuras son las letras de "Saltar" contra el fondo (alto = activo, bajo = gris/apagado)
    val contraste: Int? = null
)

class SaltadorService : AccessibilityService() {

    private val paquetesYoutube = setOf(
        "com.google.android.youtube.tv",
        "com.google.android.youtube",
        "com.google.android.apps.youtube.kids"
    )

    private val manejador = Handler(Looper.getMainLooper())
    // Las fotos se preparan en un hilo aparte para no trabar la TV
    private val hiloFotos = Executors.newSingleThreadExecutor()
    private var duracionUltimaLectura = 0L
    private val lector by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    private var ultimoEventoYoutube = 0L
    private var leyendo = false
        set(v) { field = v; if (v) inicioLectura = SystemClock.uptimeMillis() }
    private var inicioLectura = 0L

    // Estado del anuncio actual
    private var intentosEsteAnuncio = 0
    private var metodoUsado = ""
    private var ultimoIntento = 0L
    private var ultimoAnuncioVisto = 0L

    // Para ir más rápido: dónde estaba el botón la última vez y cuándo termina la cuenta regresiva
    private var zonaBoton: Rect? = null
    private var fallosZona = 0
    private var usandoZona = false
    private var anchoPantalla = 0
    private var altoPantalla = 0
    private var momentoListo = 0L
    private var restanteVisto: Int? = null
    private var inicioApagado = 0L
    private var ultimaPruebaApagado = 0L
    private var vioApagado = false

    companion object {
        // Diferencia mínima entre letras y fondo para considerar "Saltar" activo
        const val UMBRAL_ACTIVO = 150
    }
    private var ultimaPausa = 0L
    private var ciclo = 0

    // Revisión que nunca se apaga mientras el servicio está encendido.
    // Cada vez decide cuánto esperar: rápido en anuncios, normal en YouTube, lento fuera de YouTube.
    private val revisionPeriodica = object : Runnable {
        override fun run() {
            val espera = try { revisar() } catch (e: Exception) {
                Registro.anotarUnaVez(this@SaltadorService, "Error al revisar: ${e.javaClass.simpleName}")
                1000L
            }
            manejador.removeCallbacks(this)
            manejador.postDelayed(this, espera)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Registro.servicioActivo = true
        Registro.anotar(this, "Servicio encendido (Android ${Build.VERSION.RELEASE})")
        manejador.post(revisionPeriodica)
    }

    override fun onDestroy() {
        manejador.removeCallbacksAndMessages(null)
        hiloFotos.shutdownNow()
        Registro.servicioActivo = false
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Si YouTube avisa algo, revisar enseguida (la revisión normal sigue igual)
        if (event?.packageName?.toString() in paquetesYoutube && !leyendo) {
            manejador.removeCallbacks(revisionPeriodica)
            manejador.post(revisionPeriodica)
        }
    }

    private fun paquetesActivos(): Set<String> =
        if (Ajustes.kids(this)) paquetesYoutube else paquetesYoutube - "com.google.android.apps.youtube.kids"

    private fun youtubeEnPantalla(): Boolean {
        val vigilar = paquetesActivos()
        val activa = rootInActiveWindow?.packageName?.toString()
        if (activa != null) return activa in vigilar
        return try {
            windows.any { w -> w.isActive && w.root?.packageName?.toString() in vigilar }
        } catch (_: Exception) { false }
    }

    /** Revisa la pantalla y devuelve cuántos milisegundos esperar para la próxima vez. */
    private fun revisar(): Long {
        val ahora = SystemClock.uptimeMillis()
        // Seguro: si una foto se quedó trabada más de 4 segundos, seguir adelante
        if (leyendo && ahora - inicioLectura > 4000) {
            leyendo = false
            Registro.anotarUnaVez(this, "Una foto se trabó, siguiendo")
        }
        if (!Ajustes.encendido(this)) return 3000L
        // Pantalla apagada o en reposo: no hacer nada
        if (getSystemService(PowerManager::class.java)?.isInteractive == false) return 5000L
        if (!youtubeEnPantalla()) return 2500L
        Registro.ultimaRevision = System.currentTimeMillis()
        val hayAnuncio = ahora - ultimoAnuncioVisto < 20_000
        // Sin anuncio: 1 vez por segundo (suave para la caja). Con anuncio: más rápido.
        var siguiente = if (hayAnuncio) 400L else 1000L
        // Si la caja está tardando en leer, darle más descanso
        if (duracionUltimaLectura > 600) siguiente += duracionUltimaLectura
        // Si sabemos cuándo termina "Saltar en 5", revisar justo en ese momento
        val falta = momentoListo - ahora
        if (falta in 1..siguiente) siguiente = maxOf(falta + 40, 340L)

        // Método 1: botones que se pueden leer (YouTube del celular)
        val raiz = rootInActiveWindow
        if (raiz != null) {
            val boton = buscarNodo(raiz, 0)
            if (boton != null && boton.isEnabled) {
                clicNodo(boton)
                return 1500L
            }
        }

        // Método 2: leer la pantalla como una foto (YouTube de TV)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || leyendo) return siguiente
        ciclo++
        // Cada ~5 segundos, si no hay anuncio, mirar el centro por si sale "¿Sigues viendo?"
        val buscarPausa = Ajustes.sigueViendo(this) && ciclo % 10 == 0 &&
            ahora - ultimoAnuncioVisto > 20_000 && ahora - ultimaPausa > 30_000
        if (buscarPausa) tomarFoto(0.12f, 0.15f, 0.88f, 0.92f) { lineas, _, _ -> revisarPausa(lineas) }
        // Franja de abajo, desde un cuarto de la pantalla: en algunos anuncios (con código QR
        // a la derecha) el botón "Saltar" sale más hacia el centro
        else {
            val z = zonaBoton
            if (z != null && anchoPantalla > 0) {
                // Mirar solo alrededor del botón: la lectura es mucho más rápida
                val margenX = z.height() * 3
                val margenY = z.height()
                usandoZona = true
                tomarFoto(
                    ((z.left - margenX).toFloat() / anchoPantalla).coerceIn(0f, 1f),
                    ((z.top - margenY).toFloat() / altoPantalla).coerceIn(0f, 1f),
                    ((z.right + margenX).toFloat() / anchoPantalla).coerceIn(0f, 1f),
                    ((z.bottom + margenY).toFloat() / altoPantalla).coerceIn(0f, 1f)
                ) { lineas, x0, y0 -> revisarAnuncio(lineas, x0, y0) }
            } else {
                usandoZona = false
                tomarFoto(0.25f, 0.76f, 1f, 1f) { lineas, x0, y0 -> revisarAnuncio(lineas, x0, y0) }
            }
        }
        return siguiente
    }

    private fun revisarPausa(lineas: List<Linea>) {
        if (!Detector.esPreguntaSigues(lineas.map { it.text })) return
        if (Build.VERSION.SDK_INT < 33) return
        ultimaPausa = SystemClock.uptimeMillis()
        performGlobalAction(GLOBAL_ACTION_DPAD_CENTER)
        Ajustes.sumarPausa(this)
        Registro.anotar(this, "Respondí \"¿Sigues viendo?\"")
        Aviso.mostrar(this, "Video reanudado")
    }

    // ---------- Método 2: foto + lectura de texto ----------

    private fun tomarFoto(
        fx0: Float, fy0: Float, fx1: Float, fy1: Float,
        alLeer: (List<Linea>, Int, Int) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        leyendo = true
        try {
            val inicio = SystemClock.uptimeMillis()
            takeScreenshot(Display.DEFAULT_DISPLAY, hiloFotos, object : TakeScreenshotCallback {
                override fun onSuccess(r: ScreenshotResult) {
                    try {
                        val hw = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)
                        r.hardwareBuffer.close()
                        if (hw == null) { leyendo = false; return }
                        anchoPantalla = hw.width; altoPantalla = hw.height
                        val x0 = (hw.width * fx0).toInt()
                        val y0 = (hw.height * fy0).toInt()
                        val x1 = maxOf((hw.width * fx1).toInt(), x0 + 8)
                        val y1 = maxOf((hw.height * fy1).toInt(), y0 + 8)
                        val parteHw = Bitmap.createBitmap(hw, x0, y0, x1 - x0, y1 - y0)
                        val copia = parteHw.copy(Bitmap.Config.ARGB_8888, false)
                        parteHw.recycle(); hw.recycle()
                        // Tamaño ideal para leer: agrandar si es pequeño, achicar si es enorme (TV 4K)
                        val escala = when {
                            copia.width < 700 -> 2f
                            copia.width > 1400 -> 1280f / copia.width
                            else -> 1f
                        }
                        val parte = if (escala != 1f)
                            Bitmap.createScaledBitmap(copia, (copia.width * escala).toInt(),
                                (copia.height * escala).toInt(), true).also { copia.recycle() }
                        else copia
                        lector.process(InputImage.fromBitmap(parte, 0))
                            .addOnSuccessListener { res ->
                                val lineas = res.textBlocks.flatMap { it.lines }
                                if (Ajustes.diagnostico(this@SaltadorService)) {
                                    lineas.forEach { Registro.verElemento("foto", it.text, false, false) }
                                }
                                fun real(b: Rect) = Rect((b.left / escala).toInt(), (b.top / escala).toInt(),
                                    (b.right / escala).toInt(), (b.bottom / escala).toInt())
                                alLeer(lineas.map { l ->
                                    var contraste: Int? = null
                                    if (Detector.estadoSaltar(l.text) == Detector.Estado.LISTO) {
                                        // Medir solo la palabra "Saltar" (no el círculo con el número)
                                        val palabra = l.elements.firstOrNull { Detector.esPalabraSaltar(it.text) }
                                        (palabra?.boundingBox ?: l.boundingBox)?.let { contraste = contrasteTexto(parte, it) }
                                    }
                                    Linea(l.text, l.boundingBox?.let { real(it) }, contraste)
                                }, x0, y0)
                            }
                            .addOnCompleteListener {
                                parte.recycle()
                                duracionUltimaLectura = SystemClock.uptimeMillis() - inicio
                                leyendo = false
                            }
                    } catch (e: Throwable) {
                        leyendo = false
                        Registro.anotarUnaVez(this@SaltadorService, "Error con la foto: ${e.javaClass.simpleName}")
                    }
                }

                override fun onFailure(codigo: Int) {
                    leyendo = false
                    // Código 3 = se pidió muy seguido: no es un problema
                    if (codigo != 3) Registro.anotarUnaVez(this@SaltadorService, "No se pudo tomar la foto (código $codigo)")
                }
            })
        } catch (e: Exception) {
            leyendo = false
            Registro.anotarUnaVez(this, "Este equipo no deja tomar fotos de la pantalla")
        }
    }

    /**
     * Diferencia entre las letras y el fondo del botón (0 a 255).
     * "Saltar" activo tiene letras casi negras sobre blanco (diferencia grande);
     * apagado tiene letras grises (diferencia pequeña).
     */
    private fun contrasteTexto(bmp: Bitmap, caja: Rect): Int? {
        val r = Rect(caja)
        if (!r.intersect(0, 0, bmp.width, bmp.height) || r.width() < 4 || r.height() < 4) return null
        val px = IntArray(r.width() * r.height())
        bmp.getPixels(px, 0, r.width(), r.left, r.top, r.width(), r.height())
        val hist = IntArray(256)
        for (c in px) {
            val lum = (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
            hist[lum]++
        }
        fun percentil(p: Double): Int {
            val meta = (px.size * p).toInt()
            var acum = 0
            for (i in 0..255) { acum += hist[i]; if (acum > meta) return i }
            return 255
        }
        return percentil(0.95) - percentil(0.04)
    }

    private fun revisarAnuncio(lineas: List<Linea>, x0: Int, y0: Int) {
        var listo: Rect? = null
        var cuenta = false
        var encontrado: Rect? = null
        for (l in lineas) {
            when (Detector.estadoSaltar(l.text)) {
                Detector.Estado.LISTO -> l.caja?.let {
                    val caja = Rect(it).apply { offset(x0, y0) }
                    encontrado = caja
                    val c = l.contraste
                    val numero = numeroJunto(l, lineas)
                    val ahoraA = SystemClock.uptimeMillis()
                    val apagado = c != null && c < UMBRAL_ACTIVO
                    if (apagado) vioApagado = true
                    if (apagado && inicioApagado == 0L) inicioApagado = ahoraA
                    // Seguro por si la medición de color se equivoca: si lleva más de 6 s "apagado",
                    // probar a presionar de vez en cuando (solo cuenta si de verdad se salta)
                    val probarIgual = apagado && ahoraA - inicioApagado > 6000 && ahoraA - ultimaPruebaApagado > 3000
                    if (probarIgual) ultimaPruebaApagado = ahoraA
                    if (apagado && !probarIgual) {
                        // Letras grises: el botón todavía está apagado. Esperar a que se active.
                        cuenta = true
                        Registro.anotarUnaVez(this, "\"Saltar\" apagado (letras grises), esperando")
                        numero?.let { n -> if (n in 1..30) momentoListo = SystemClock.uptimeMillis() + n * 1000L - 150 }
                    } else {
                        listo = caja
                        restanteVisto = numero
                    }
                    if (Ajustes.diagnostico(this)) Registro.verElemento("botón", "${l.text} (contraste ${c ?: "?"})", false, false)
                }
                Detector.Estado.CUENTA_REGRESIVA -> {
                    cuenta = true
                    l.caja?.let { encontrado = Rect(it).apply { offset(x0, y0) } }
                    // "Saltar en 5": anotar el momento exacto en que se podrá saltar
                    Detector.segundosCuenta(l.text)?.let { seg ->
                        momentoListo = SystemClock.uptimeMillis() + seg * 1000L - 150
                    }
                }
                Detector.Estado.NADA -> {}
            }
        }
        if (!vioApagado) inicioApagado = 0L
        vioApagado = false
        // Recordar dónde está el botón; si deja de verse 3 veces, volver a mirar toda la franja
        if (encontrado != null) {
            zonaBoton = encontrado; fallosZona = 0
        } else if (usandoZona && ++fallosZona >= 3) {
            zonaBoton = null; fallosZona = 0
        }
        decidir(listo, cuenta)
    }

    /** El número del círculo al lado de "Saltar" (segundos que le quedan al anuncio). */
    private fun numeroJunto(boton: Linea, todas: List<Linea>): Int? {
        Regex("(\\d{1,3})").find(boton.text)?.let { return it.groupValues[1].toIntOrNull() }
        val b = boton.caja ?: return null
        return todas.firstOrNull { o ->
            val c = o.caja ?: return@firstOrNull false
            o !== boton && Regex("^\\s*\\d{1,3}\\+?\\s*$").matches(o.text) &&
                c.left >= b.left && c.left - b.right < b.height() * 5 &&
                c.top < b.bottom && c.bottom > b.top
        }?.let { Regex("(\\d{1,3})").find(it.text)?.groupValues?.get(1)?.toIntOrNull() }
    }

    /** Decide qué hacer según lo que se leyó en la foto. */
    private fun decidir(boton: Rect?, cuentaRegresiva: Boolean) {
        val ahora = SystemClock.uptimeMillis()
        if (boton != null || cuentaRegresiva) ultimoAnuncioVisto = ahora

        if (boton == null) {
            // Ya no está el botón: si lo habíamos presionado, se saltó el anuncio
            // (si ya sale "Saltar en..." del anuncio siguiente, el anterior también se saltó)
            if (intentosEsteAnuncio > 0) {
                // Solo cuenta si desapareció enseguida después de presionar
                // y al anuncio todavía le quedaba tiempo (si no, terminó solo)
                val rapido = ahora - ultimoIntento < 2200
                val quedaba = restanteVisto?.let { it > 2 } ?: true
                if (rapido && quedaba) {
                    Ajustes.sumarSalto(this)
                    Ajustes.guardarMetodo(this, metodoUsado)
                    Registro.anotar(this, "Anuncio saltado (método: $metodoUsado)")
                    Aviso.mostrar(this, "Anuncio saltado")
                } else {
                    Registro.anotar(this, "El anuncio terminó solo (no lo conté)")
                }
            } else if (cuentaRegresiva) {
                Registro.anotarUnaVez(this, "Vi \"Saltar en...\", esperando")
            }
            intentosEsteAnuncio = 0
            return
        }

        // El botón sigue ahí: esperar un poco entre intentos
        if (ahora - ultimoIntento < 700) return
        ultimoIntento = ahora

        val metodos = ordenMetodos()
        if (intentosEsteAnuncio >= metodos.size) {
            Registro.anotarUnaVez(this, "Vi \"Saltar\" pero no lo pude presionar")
            return
        }
        val metodo = metodos[intentosEsteAnuncio]
        intentosEsteAnuncio++
        metodoUsado = metodo
        Registro.anotar(this, "Vi \"Saltar\", probando: $metodo")
        when (metodo) {
            "toque" -> tocar(boton)
            "OK del control" -> if (Build.VERSION.SDK_INT >= 33) performGlobalAction(GLOBAL_ACTION_DPAD_CENTER)
        }
    }

    /** Primero el método que funcionó la última vez. */
    private fun ordenMetodos(): List<String> {
        val todos = mutableListOf<String>()
        // En TV (sin pantalla táctil) el OK del control va primero: en tu caja es el que funciona
        val esTv = !packageManager.hasSystemFeature("android.hardware.touchscreen")
        if (Build.VERSION.SDK_INT >= 33 && esTv) todos.add("OK del control")
        todos.add("toque")
        if (Build.VERSION.SDK_INT >= 33 && !esTv) todos.add("OK del control")
        val bueno = Ajustes.metodo(this)
        if (bueno in todos) { todos.remove(bueno); todos.add(0, bueno) }
        return todos
    }

    private fun tocar(r: Rect) {
        val camino = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val gesto = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(camino, 0, 60))
            .build()
        dispatchGesture(gesto, null, null)
    }

    // ---------- Método 1: botones que se pueden leer ----------

    private fun buscarNodo(nodo: AccessibilityNodeInfo, nivel: Int): AccessibilityNodeInfo? {
        if (nivel > 40) return null
        val texto = textoDe(nodo)
        val id = nodo.viewIdResourceName ?: ""
        if (Ajustes.diagnostico(this) && (texto.isNotBlank() || id.isNotBlank())) {
            Registro.verElemento(id, texto, nodo.isClickable, nodo.isFocusable)
        }
        if (Detector.esBotonOmitir(texto, id) && nodo.isVisibleToUser) return nodo
        for (i in 0 until nodo.childCount) {
            val hijo = nodo.getChild(i) ?: continue
            buscarNodo(hijo, nivel + 1)?.let { return it }
        }
        return null
    }

    private fun textoDe(n: AccessibilityNodeInfo): String {
        val t = n.text?.toString() ?: ""
        return if (t.isNotBlank()) t else n.contentDescription?.toString() ?: ""
    }

    private fun clicNodo(boton: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = boton
        var pasos = 0
        while (n != null && pasos < 6) {
            if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                Ajustes.sumarSalto(this)
                Registro.anotar(this, "Anuncio saltado: \"${textoDe(boton)}\"")
                Aviso.mostrar(this, "Anuncio saltado")
                return true
            }
            n = n.parent
            pasos++
        }
        return false
    }
}
