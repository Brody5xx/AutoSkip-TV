package com.luisell.autoskiptv

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Mensajito animado que aparece un momento en la esquina de la TV. */
object Aviso {

    fun mostrar(s: AccessibilityService, texto: String) {
        if (!Ajustes.aviso(s)) return
        val wm = s.getSystemService(WindowManager::class.java) ?: return
        val d = s.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val caja = LinearLayout(s).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(22), dp(10))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xF2FF3D57.toInt(), 0xF28A2BE2.toInt())
            ).apply { cornerRadius = dp(40).toFloat() }
            elevation = dp(8).toFloat()
        }
        val icono = ImageView(s).apply { setImageResource(R.drawable.logo) }
        caja.addView(icono, LinearLayout.LayoutParams(dp(34), dp(34)))
        val etiqueta = TextView(s).apply {
            text = texto
            setTextColor(Color.WHITE)
            textSize = 17f
            paint.isFakeBoldText = true
        }
        caja.addView(etiqueta, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(36); y = dp(32)
        }
        try { wm.addView(caja, lp) } catch (_: Exception) { return }

        // Entra deslizándose y creciendo, se queda un momento y se va
        caja.alpha = 0f
        caja.translationX = dp(120).toFloat()
        caja.scaleX = 0.85f; caja.scaleY = 0.85f
        icono.rotation = -90f
        caja.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
            .setDuration(420).setInterpolator(OvershootInterpolator(1.6f)).start()
        icono.animate().rotation(0f).setDuration(600).setInterpolator(OvershootInterpolator(2f)).start()
        caja.postDelayed({
            caja.animate().alpha(0f).translationX(dp(60).toFloat()).scaleX(0.9f).scaleY(0.9f)
                .setDuration(300).setInterpolator(AccelerateInterpolator())
                .withEndAction { try { wm.removeView(caja) } catch (_: Exception) {} }
                .start()
        }, 2000)
    }
}
