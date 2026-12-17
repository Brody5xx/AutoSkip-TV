package com.luisell.autoskiptv

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * El "robot" de la app: mira la pantalla de YouTube y, cuando aparece
 * el botón Omitir / Skip, lo presiona solo.
 */
class SaltadorService : AccessibilityService() {

    private var ultimaRevision = 0L
    private var ultimoSalto = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        Registro.servicioActivo = true
        Registro.anotar(this, "Servicio encendido")
    }

    override fun onDestroy() {
        Registro.servicioActivo = false
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!Ajustes.encendido(this)) return
        val ahora = SystemClock.uptimeMillis()
        // No revisar más de ~4 veces por segundo: así no gasta batería ni hace lenta la TV
        if (ahora - ultimaRevision < 250) return
        ultimaRevision = ahora
        // Después de saltar uno, esperar un poco para no contarlo dos veces
        if (ahora - ultimoSalto < 1500) return

        val raices = mutableListOf<AccessibilityNodeInfo>()
        try {
            windows?.forEach { w -> w.root?.let { raices.add(it) } }
        } catch (_: Exception) {}
        if (raices.isEmpty()) rootInActiveWindow?.let { raices.add(it) }

        val diagnostico = Ajustes.diagnostico(this)
        for (raiz in raices) {
            val boton = buscar(raiz, diagnostico, 0) ?: continue
            if (presionar(boton)) {
                ultimoSalto = ahora
                Ajustes.sumarSalto(this)
                Registro.anotar(this, "Anuncio saltado: \"${textoDe(boton)}\"")
                return
            }
        }
    }

    /** Recorre todo lo que hay en pantalla buscando el botón de omitir. */
    private fun buscar(nodo: AccessibilityNodeInfo, diagnostico: Boolean, nivel: Int): AccessibilityNodeInfo? {
        if (nivel > 40) return null
        val texto = textoDe(nodo)
        val id = nodo.viewIdResourceName ?: ""

        if (diagnostico && (texto.isNotBlank() || id.isNotBlank())) {
            Registro.verElemento(id, texto, nodo.isClickable, nodo.isFocusable)
        }
        if (Detector.esBotonOmitir(texto, id) && nodo.isVisibleToUser) return nodo

        for (i in 0 until nodo.childCount) {
            val hijo = nodo.getChild(i) ?: continue
            val encontrado = buscar(hijo, diagnostico, nivel + 1)
            if (encontrado != null) return encontrado
        }
        return null
    }

    private fun textoDe(n: AccessibilityNodeInfo): String {
        val t = n.text?.toString() ?: ""
        val d = n.contentDescription?.toString() ?: ""
        return if (t.isNotBlank()) t else d
    }

    /** Intenta presionar el botón de 3 maneras distintas. */
    private fun presionar(boton: AccessibilityNodeInfo): Boolean {
        // 1) Hacer clic en el botón o en el primer "padre" que se pueda presionar
        var n: AccessibilityNodeInfo? = boton
        var pasos = 0
        while (n != null && pasos < 6) {
            if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            n = n.parent
            pasos++
        }
        // 2) Seleccionarlo con el "foco" (como el control remoto) y hacer clic
        if (boton.performAction(AccessibilityNodeInfo.ACTION_FOCUS) &&
            boton.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        // 3) Tocar en el centro del botón (en TV puede que no funcione)
        val r = Rect()
        boton.getBoundsInScreen(r)
        if (r.width() > 0 && r.height() > 0) {
            val camino = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
            val gesto = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(camino, 0, 60))
                .build()
            return dispatchGesture(gesto, null, null)
        }
        return false
    }
}
