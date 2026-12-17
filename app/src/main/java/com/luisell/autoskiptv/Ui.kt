package com.luisell.autoskiptv

import android.app.Activity
import android.content.res.Configuration
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView

/** Cosas de diseño que usan las dos pantallas. */
object Ui {

    /** Al seleccionar con el control remoto: crece un poco con rebote. */
    fun animarFoco(vararg vistas: View) {
        vistas.forEach { v ->
            v.setOnFocusChangeListener { vista, foco ->
                val e = if (foco) 1.04f else 1f
                vista.animate().scaleX(e).scaleY(e).setDuration(200)
                    .setInterpolator(OvershootInterpolator(2f)).start()
            }
        }
    }

    /** Las columnas entran deslizándose una después de la otra. */
    fun entrada(vararg vistas: View) {
        vistas.forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = 60f
            v.animate().alpha(1f).translationY(0f).setStartDelay(110L * i)
                .setDuration(520).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    /** Pastilla Sí / No con un pequeño salto al cambiar. */
    fun pastilla(p: TextView, activo: Boolean, animar: Boolean = true) {
        p.text = if (activo) "Sí" else "No"
        p.setBackgroundResource(if (activo) R.drawable.pastilla_si else R.drawable.pastilla_no)
        if (animar) {
            p.scaleX = 0.7f; p.scaleY = 0.7f
            p.animate().scaleX(1f).scaleY(1f).setDuration(320)
                .setInterpolator(OvershootInterpolator(3f)).start()
        }
    }

    /** En celular vertical: una columna debajo de la otra. */
    fun ajustarVertical(a: Activity) {
        if (a.resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) return
        val raiz = a.findViewById<LinearLayout>(R.id.raiz)
        raiz.orientation = LinearLayout.VERTICAL
        raiz.setPadding(36, 56, 36, 36)
        a.findViewById<View>(R.id.columna1).layoutParams =
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        a.findViewById<View>(R.id.columna2).layoutParams =
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = 36 }
    }
}
