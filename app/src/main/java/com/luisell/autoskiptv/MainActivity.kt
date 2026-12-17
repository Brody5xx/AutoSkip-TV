package com.luisell.autoskiptv

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private val manejador = Handler(Looper.getMainLooper())
    private var contadorMostrado = 0
    private var pulso: ObjectAnimator? = null

    private lateinit var estado: TextView
    private lateinit var punto: View
    private lateinit var contador: TextView
    private lateinit var registro: TextView
    private lateinit var tituloRegistro: TextView
    private lateinit var ayuda: TextView
    private lateinit var btnPermiso: Button
    private lateinit var btnEncender: Button
    private lateinit var btnDiagnostico: Button

    private val refrescar = object : Runnable {
        override fun run() {
            actualizar()
            manejador.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // En celular vertical: una columna debajo de la otra
        if (resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
            val raiz = findViewById<LinearLayout>(R.id.raiz)
            raiz.orientation = LinearLayout.VERTICAL
            raiz.setPadding(36, 48, 36, 36)
            findViewById<View>(R.id.columna1).layoutParams =
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.3f)
            findViewById<View>(R.id.columna2).layoutParams =
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = 36 }
        }

        estado = findViewById(R.id.estado)
        punto = findViewById(R.id.punto)
        contador = findViewById(R.id.contador)
        registro = findViewById(R.id.registro)
        tituloRegistro = findViewById(R.id.tituloRegistro)
        ayuda = findViewById(R.id.ayuda)
        btnPermiso = findViewById(R.id.btnPermiso)
        btnEncender = findViewById(R.id.btnEncender)
        btnDiagnostico = findViewById(R.id.btnDiagnostico)

        btnPermiso.setOnClickListener { abrirAccesibilidad() }
        btnEncender.setOnClickListener {
            Ajustes.ponerEncendido(this, !Ajustes.encendido(this))
            actualizar()
        }
        btnDiagnostico.setOnClickListener {
            val nuevo = !Ajustes.diagnostico(this)
            Ajustes.ponerDiagnostico(this, nuevo)
            if (nuevo) Registro.borrarElementos()
            actualizar()
        }
        findViewById<Button>(R.id.btnReiniciar).setOnClickListener {
            Ajustes.reiniciar(this)
            contadorMostrado = 0
            contador.text = "0"
        }

        // Animación al seleccionar un botón con el control remoto: crece un poco
        listOf<View>(btnPermiso, btnEncender, btnDiagnostico, findViewById(R.id.btnReiniciar),
            findViewById(R.id.scrollRegistro)).forEach { v ->
            v.setOnFocusChangeListener { vista, foco ->
                val escala = if (foco) 1.04f else 1f
                vista.animate().scaleX(escala).scaleY(escala).setDuration(180)
                    .setInterpolator(OvershootInterpolator(2f)).start()
            }
        }

        // Entrada animada
        listOf<View>(findViewById(R.id.columna1), findViewById(R.id.columna2)).forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = 60f
            v.animate().alpha(1f).translationY(0f).setStartDelay(120L * i)
                .setDuration(500).setInterpolator(DecelerateInterpolator()).start()
        }

        pulso = ObjectAnimator.ofFloat(punto, View.ALPHA, 1f, 0.3f).apply {
            duration = 900
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
        }

        contadorMostrado = Ajustes.saltos(this)
        contador.text = contadorMostrado.toString()
        btnPermiso.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        manejador.post(refrescar)
    }

    override fun onPause() {
        manejador.removeCallbacks(refrescar)
        super.onPause()
    }

    private fun servicioPermitido(): Boolean {
        val nuestro = ComponentName(this, SaltadorService::class.java).flattenToString()
        val lista = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return lista.split(':').any { it.equals(nuestro, ignoreCase = true) } || Registro.servicioActivo
    }

    private fun actualizar() {
        val permitido = servicioPermitido()
        val encendido = Ajustes.encendido(this)
        val diag = Ajustes.diagnostico(this)

        val (texto, color) = when {
            !permitido -> "Falta activarlo en Accesibilidad" to 0xFFFFB020.toInt()
            !encendido -> "Pausado" to 0xFF9AA0B4.toInt()
            else -> "Vigilando YouTube" to getColor(R.color.verde)
        }
        estado.text = texto
        punto.background.setTint(color)
        if (permitido && encendido) { if (pulso?.isRunning != true) pulso?.start() }
        else { pulso?.cancel(); punto.alpha = 1f }

        btnPermiso.visibility = if (permitido) View.GONE else View.VISIBLE
        btnEncender.text = if (encendido) "Pausar" else "Encender"
        btnDiagnostico.text = if (diag) "Diagnóstico: encendido" else "Diagnóstico: apagado"

        ayuda.text = if (permitido) {
            "Android ${android.os.Build.VERSION.RELEASE}. " +
                "Abre YouTube y pon un video. Cuando salga el botón Saltar, la app lo presiona sola. " +
                "Si no salta, enciende el Diagnóstico, espera un anuncio en YouTube y vuelve aquí " +
                "para ver qué botones encontró."
        } else {
            "1. Presiona \"Activar en Accesibilidad\".\n" +
                "2. Busca AutoSkip TV en la lista y enciéndelo.\n" +
                "3. Vuelve a esta app.\n\n" +
                "Si AutoSkip TV no aparece en la lista o no te deja encenderlo, se puede activar " +
                "desde la laptop con ADB:\n" +
                "adb shell settings put secure enabled_accessibility_services " +
                "com.luisell.autoskiptv/com.luisell.autoskiptv.SaltadorService\n" +
                "adb shell settings put secure accessibility_enabled 1"
        }

        tituloRegistro.text = if (diag) "Lo que se ve en YouTube" else "Actividad"
        registro.text = if (diag)
            Registro.textoEventos() + "\n\n--- Texto leído en YouTube ---\n" + Registro.textoElementos()
        else Registro.textoEventos()

        val real = Ajustes.saltos(this)
        if (real != contadorMostrado) animarContador(contadorMostrado, real)
    }

    private fun animarContador(desde: Int, hasta: Int) {
        contadorMostrado = hasta
        ValueAnimator.ofInt(desde, hasta).apply {
            duration = 600
            interpolator = DecelerateInterpolator()
            addUpdateListener { contador.text = (it.animatedValue as Int).toString() }
            start()
        }
        contador.animate().scaleX(1.2f).scaleY(1.2f).setDuration(150).withEndAction {
            contador.animate().scaleX(1f).scaleY(1f).setDuration(300)
                .setInterpolator(OvershootInterpolator(3f)).start()
        }.start()
    }

    private fun abrirAccesibilidad() {
        val intentos = listOf(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (i in intentos) {
            try {
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {}
        }
        Registro.anotar(this, "No se pudo abrir Ajustes. Usa el método de ADB.")
    }
}
