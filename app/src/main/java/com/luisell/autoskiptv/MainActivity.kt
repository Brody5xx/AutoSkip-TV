package com.luisell.autoskiptv

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView

class MainActivity : Activity() {

    private val manejador = Handler(Looper.getMainLooper())
    private var contadorMostrado = 0
    private var pulso: ObjectAnimator? = null
    private val ondas = mutableListOf<ValueAnimator>()

    private lateinit var estado: TextView
    private lateinit var punto: View
    private lateinit var contador: TextView
    private lateinit var pausas: TextView
    private lateinit var btnPermiso: Button
    private lateinit var btnEncender: Button
    private lateinit var pillAviso: TextView
    private lateinit var pillSigue: TextView
    private lateinit var pillActualizar: TextView
    private lateinit var subActualizar: TextView
    private lateinit var tituloActualizar: TextView
    private lateinit var progreso: ProgressBar

    private var buildNuevo: Long? = null
    private var descargando = false

    private val refrescar = object : Runnable {
        override fun run() {
            actualizar()
            manejador.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Ui.ajustarVertical(this)

        estado = findViewById(R.id.estado)
        punto = findViewById(R.id.punto)
        contador = findViewById(R.id.contador)
        pausas = findViewById(R.id.pausas)
        btnPermiso = findViewById(R.id.btnPermiso)
        btnEncender = findViewById(R.id.btnEncender)
        pillAviso = findViewById(R.id.pillAviso)
        pillSigue = findViewById(R.id.pillSigue)
        pillActualizar = findViewById(R.id.pillActualizar)
        subActualizar = findViewById(R.id.subActualizar)
        tituloActualizar = findViewById(R.id.tituloActualizar)
        progreso = findViewById(R.id.progreso)

        findViewById<TextView>(R.id.version).text =
            "Versión " + packageManager.getPackageInfo(packageName, 0).versionName

        btnPermiso.setOnClickListener { abrirAccesibilidad() }
        btnEncender.setOnClickListener {
            Ajustes.ponerEncendido(this, !Ajustes.encendido(this))
            actualizar()
        }
        findViewById<View>(R.id.optAviso).setOnClickListener {
            Ajustes.ponerAviso(this, !Ajustes.aviso(this))
            Ui.pastilla(pillAviso, Ajustes.aviso(this))
        }
        findViewById<View>(R.id.optSigue).setOnClickListener {
            Ajustes.ponerSigueViendo(this, !Ajustes.sigueViendo(this))
            Ui.pastilla(pillSigue, Ajustes.sigueViendo(this))
        }
        val pillKids = findViewById<TextView>(R.id.pillKids)
        Ui.pastilla(pillKids, Ajustes.kids(this), animar = false)
        findViewById<View>(R.id.optKids).setOnClickListener {
            Ajustes.ponerKids(this, !Ajustes.kids(this))
            Ui.pastilla(pillKids, Ajustes.kids(this))
        }
        findViewById<View>(R.id.optActualizar).setOnClickListener { tocarActualizar() }
        findViewById<View>(R.id.optAvanzado).setOnClickListener {
            startActivity(Intent(this, AvanzadoActivity::class.java))
        }

        Ui.animarFoco(btnPermiso, btnEncender, findViewById(R.id.optAviso), findViewById(R.id.optSigue),
            findViewById(R.id.optKids), findViewById(R.id.optActualizar), findViewById(R.id.optAvanzado))
        Ui.entrada(findViewById(R.id.columna1), findViewById(R.id.columna2))
        Ui.pastilla(pillAviso, Ajustes.aviso(this), animar = false)
        Ui.pastilla(pillSigue, Ajustes.sigueViendo(this), animar = false)

        // Punto que late cuando está vigilando
        pulso = ObjectAnimator.ofFloat(punto, View.ALPHA, 1f, 0.3f).apply {
            duration = 900
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
        }
        prepararOndas()

        contadorMostrado = Ajustes.saltos(this)
        contador.text = contadorMostrado.toString()
        buscarActualizacion()
    }

    override fun onResume() {
        super.onResume()
        manejador.post(refrescar)
        if (!servicioPermitido()) btnPermiso.requestFocus() else btnEncender.requestFocus()
    }

    override fun onPause() {
        manejador.removeCallbacks(refrescar)
        super.onPause()
    }

    /** Dos anillos que salen como ondas de radar detrás del contador. */
    private fun prepararOndas() {
        listOf(R.id.anillo1, R.id.anillo2).forEachIndexed { i, id ->
            val v = findViewById<View>(id)
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2600
                startDelay = 1300L * i
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    val f = it.animatedValue as Float
                    v.scaleX = 0.4f + f * 0.9f
                    v.scaleY = 0.4f + f * 0.9f
                    v.alpha = 1f - f
                }
                ondas.add(this)
            }
        }
    }

    private fun servicioPermitido(): Boolean {
        val nuestro = ComponentName(this, SaltadorService::class.java).flattenToString()
        val lista = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return lista.split(':').any { it.equals(nuestro, ignoreCase = true) } || Registro.servicioActivo
    }

    private fun actualizar() {
        val permitido = servicioPermitido()
        val encendido = Ajustes.encendido(this)
        val vigilando = permitido && encendido

        estado.text = when {
            !permitido -> "Falta activarlo en Accesibilidad"
            !encendido -> "En pausa"
            else -> "Vigilando YouTube"
        }
        punto.background.setTint(
            when {
                !permitido -> 0xFFFFB020.toInt()
                !encendido -> 0xFF9AA0B4.toInt()
                else -> getColor(R.color.verde)
            }
        )
        if (vigilando) {
            if (pulso?.isRunning != true) pulso?.start()
            ondas.forEach { if (!it.isStarted) it.start() }
        } else {
            pulso?.cancel(); punto.alpha = 1f
            ondas.forEach { it.cancel() }
            listOf(R.id.anillo1, R.id.anillo2).forEach { findViewById<View>(it).alpha = 0f }
        }

        btnPermiso.visibility = if (permitido) View.GONE else View.VISIBLE
        btnEncender.text = if (encendido) "Pausar" else "Encender"

        val p = Ajustes.pausasRespondidas(this)
        pausas.text = if (p > 0) "y $p veces seguí el video por ti" else ""

        val real = Ajustes.saltos(this)
        if (real != contadorMostrado) animarContador(contadorMostrado, real)
    }

    private fun animarContador(desde: Int, hasta: Int) {
        contadorMostrado = hasta
        ValueAnimator.ofInt(desde, hasta).apply {
            duration = 700
            interpolator = DecelerateInterpolator()
            addUpdateListener { contador.text = (it.animatedValue as Int).toString() }
            start()
        }
        contador.animate().scaleX(1.25f).scaleY(1.25f).setDuration(160).withEndAction {
            contador.animate().scaleX(1f).scaleY(1f).setDuration(320)
                .setInterpolator(OvershootInterpolator(3f)).start()
        }.start()
    }

    // ---------- Actualizaciones ----------

    private fun buscarActualizacion() {
        tituloActualizar.text = "Buscar actualización"
        subActualizar.text = "Revisando..."
        pillActualizar.visibility = View.GONE
        Actualizador.buscar { remoto ->
            val actual = Actualizador.buildActual(this)
            when {
                remoto == null -> subActualizar.text = "Sin conexión. Toca para intentar otra vez."
                remoto > actual -> {
                    buildNuevo = remoto
                    tituloActualizar.text = "Hay una versión nueva"
                    subActualizar.text = "Build $remoto lista. Toca para instalarla."
                    pillActualizar.visibility = View.VISIBLE
                    pillActualizar.text = "Nueva"
                    pillActualizar.setBackgroundResource(R.drawable.pastilla_si)
                    pillActualizar.animate().scaleX(1.15f).scaleY(1.15f).setDuration(400).withEndAction {
                        pillActualizar.animate().scaleX(1f).scaleY(1f).setDuration(400).start()
                    }.start()
                }
                else -> {
                    buildNuevo = null
                    subActualizar.text = "Tienes la última versión (build $actual)"
                }
            }
        }
    }

    private fun tocarActualizar() {
        if (descargando) return
        if (buildNuevo == null) { buscarActualizacion(); return }
        descargando = true
        progreso.visibility = View.VISIBLE
        progreso.progress = 0
        subActualizar.text = "Descargando..."
        Actualizador.instalar(this,
            progreso = { pct ->
                progreso.progress = pct
                subActualizar.text = "Descargando... $pct%"
                if (pct >= 100) {
                    subActualizar.text = "Abriendo el instalador..."
                    descargando = false
                }
            },
            error = { msg ->
                descargando = false
                progreso.visibility = View.GONE
                subActualizar.text = msg
            })
    }

    private fun abrirAccesibilidad() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            startActivity(Intent(this, AvanzadoActivity::class.java))
        }
    }
}
