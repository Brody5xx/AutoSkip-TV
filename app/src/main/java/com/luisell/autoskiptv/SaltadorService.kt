package com.luisell.autoskiptv

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
class SaltadorService : AccessibilityService() {

    private val paquetesYoutube = setOf(
        "com.google.android.youtube.tv",
        "com.google.android.youtube",
        "com.google.android.apps.youtube.kids"
    )

    private val manejador = Handler(Looper.getMainLooper())
    private val lector by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    private var ultimoEventoYoutube = 0L
    private var revisando = false
    private var leyendo = false

    // Estado del anuncio actual
    private var intentosEsteAnuncio = 0
    private var metodoUsado = ""
    private var ultimoIntento = 0L
    private var ultimoAnuncioVisto = 0L

    private val revisionPeriodica = object : Runnable {
        override fun run() {
            if (SystemClock.uptimeMillis() - ultimoEventoYoutube < 180_000) {
                revisar()
                // Más rápido cuando hay un anuncio en pantalla; normal (1 vez por segundo) si no
                val hayAnuncio = SystemClock.uptimeMillis() - ultimoAnuncioVisto < 20_000
                manejador.postDelayed(this, if (hayAnuncio) 400L else 1000L)
            } else {
                revisando = false
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Registro.servicioActivo = true
        Registro.anotar(this, "Servicio encendido (Android ${Build.VERSION.RELEASE})")
    }

    override fun onDestroy() {
        manejador.removeCallbacksAndMessages(null)
        Registro.servicioActivo = false
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.packageName?.toString() !in paquetesYoutube) return
        ultimoEventoYoutube = SystemClock.uptimeMillis()
        if (!revisando) {
            revisando = true
            manejador.post(revisionPeriodica)
        }
    }

    private fun youtubeEnPantalla(): Boolean {
        val activa = rootInActiveWindow?.packageName?.toString()
        if (activa != null) return activa in paquetesYoutube
        return try {
            windows.any { w -> w.isActive && w.root?.packageName?.toString() in paquetesYoutube }
        } catch (_: Exception) { false }
    }

    private fun revisar() {
        if (!Ajustes.encendido(this) || !youtubeEnPantalla()) return

        // Método 1: botones que se pueden leer (YouTube del celular)
        val raiz = rootInActiveWindow
        if (raiz != null) {
            val boton = buscarNodo(raiz, 0)
            if (boton != null && boton.isEnabled) {
                if (clicNodo(boton)) {
                    metodoUsado = "botón"
                    intentosEsteAnuncio = 1
                    ultimoIntento = SystemClock.uptimeMillis()
                }
                return
            }
        }

        // Método 2: leer la pantalla como una foto (YouTube de TV)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !leyendo) fotoDeLaEsquina()
    }

    // ---------- Método 2: foto + lectura de texto ----------

    private fun fotoDeLaEsquina() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        leyendo = true
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(r: ScreenshotResult) {
                    try {
                        val hw = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)
                        r.hardwareBuffer.close()
                        if (hw == null) { leyendo = false; return }
                        // Solo la esquina de abajo a la derecha, donde sale "Saltar"
                        val x0 = (hw.width * 0.55f).toInt()
                        val y0 = (hw.height * 0.78f).toInt()
                        val esquinaHw = Bitmap.createBitmap(hw, x0, y0, hw.width - x0, hw.height - y0)
                        val esquina = esquinaHw.copy(Bitmap.Config.ARGB_8888, false)
                        esquinaHw.recycle(); hw.recycle()
                        leerTexto(esquina, x0, y0)
                    } catch (e: Exception) {
                        leyendo = false
                        Registro.anotarUnaVez(this@SaltadorService, "Error con la foto: ${e.javaClass.simpleName}")
                    }
                }

                override fun onFailure(codigo: Int) {
                    leyendo = false
                    Registro.anotarUnaVez(this@SaltadorService, "No se pudo tomar la foto (código $codigo)")
                }
            })
        } catch (e: Exception) {
            leyendo = false
            Registro.anotarUnaVez(this, "Este equipo no deja tomar fotos de la pantalla")
        }
    }

    private fun leerTexto(esquina: Bitmap, x0: Int, y0: Int) {
        lector.process(InputImage.fromBitmap(esquina, 0))
            .addOnSuccessListener { resultado ->
                val lineas = resultado.textBlocks.flatMap { it.lines }
                if (Ajustes.diagnostico(this)) {
                    lineas.forEach { Registro.verElemento("foto", it.text, clic = false, foco = false) }
                }
                var listo: Rect? = null
                var cuenta = false
                for (l in lineas) {
                    when (Detector.estadoSaltar(l.text)) {
                        Detector.Estado.LISTO -> l.boundingBox?.let { listo = Rect(it).apply { offset(x0, y0) } }
                        Detector.Estado.CUENTA_REGRESIVA -> cuenta = true
                        Detector.Estado.NADA -> {}
                    }
                }
                decidir(listo, cuenta)
            }
            .addOnCompleteListener {
                esquina.recycle()
                leyendo = false
            }
    }

    /** Decide qué hacer según lo que se leyó en la foto. */
    private fun decidir(boton: Rect?, cuentaRegresiva: Boolean) {
        val ahora = SystemClock.uptimeMillis()
        if (boton != null || cuentaRegresiva) ultimoAnuncioVisto = ahora

        if (boton == null) {
            // Ya no está el botón: si lo habíamos presionado, se saltó el anuncio
            if (intentosEsteAnuncio > 0 && !cuentaRegresiva) {
                Ajustes.sumarSalto(this)
                Ajustes.guardarMetodo(this, metodoUsado)
                Registro.anotar(this, "Anuncio saltado (método: $metodoUsado)")
            } else if (cuentaRegresiva) {
                Registro.anotarUnaVez(this, "Vi \"Saltar en...\", esperando")
            }
            intentosEsteAnuncio = 0
            return
        }

        // El botón sigue ahí: esperar un poco entre intentos
        if (ahora - ultimoIntento < 900) return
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
                return true
            }
            n = n.parent
            pasos++
        }
        return false
    }
}
