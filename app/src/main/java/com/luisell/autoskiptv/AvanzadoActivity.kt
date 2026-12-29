package com.luisell.autoskiptv

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.TextView

class AvanzadoActivity : Activity() {

    private val manejador = Handler(Looper.getMainLooper())
    private lateinit var registro: TextView
    private lateinit var tituloRegistro: TextView
    private lateinit var pillDiag: TextView

    private val refrescar = object : Runnable {
        override fun run() {
            mostrarRegistro()
            manejador.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_avanzado)
        Ui.ajustarVertical(this)

        registro = findViewById(R.id.registro)
        tituloRegistro = findViewById(R.id.tituloRegistro)
        pillDiag = findViewById(R.id.pillDiag)

        val optDiag = findViewById<android.view.View>(R.id.optDiag)
        optDiag.setOnClickListener {
            val nuevo = !Ajustes.diagnostico(this)
            Ajustes.ponerDiagnostico(this, nuevo)
            if (nuevo) Registro.borrarElementos()
            Ui.pastilla(pillDiag, nuevo)
            mostrarRegistro()
        }
        findViewById<Button>(R.id.btnAccesibilidad).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
        }
        findViewById<Button>(R.id.btnReiniciar).setOnClickListener {
            Ajustes.reiniciar(this)
            Ajustes.reiniciarPausas(this)
            Registro.anotar(this, "Contadores reiniciados")
        }

        findViewById<TextView>(R.id.ayuda).text =
            getString(R.string.desarrollador) + "\n" +
                "Android ${Build.VERSION.RELEASE}\n\n" +
                "Si AutoSkip TV no aparece en Accesibilidad, actívalo desde la laptop con ADB:\n" +
                "adb shell settings put secure enabled_accessibility_services " +
                "com.luisell.autoskiptv/com.luisell.autoskiptv.SaltadorService\n" +
                "adb shell settings put secure accessibility_enabled 1"

        Ui.pastilla(pillDiag, Ajustes.diagnostico(this), animar = false)
        Ui.animarFoco(optDiag, findViewById(R.id.btnAccesibilidad), findViewById(R.id.btnReiniciar),
            findViewById(R.id.scrollRegistro))
        Ui.entrada(findViewById(R.id.columna1), findViewById(R.id.columna2))
        optDiag.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        manejador.post(refrescar)
    }

    override fun onPause() {
        manejador.removeCallbacks(refrescar)
        super.onPause()
    }

    private fun mostrarRegistro() {
        val diag = Ajustes.diagnostico(this)
        tituloRegistro.text = if (diag) "Actividad y texto leído" else "Actividad"
        val hace = (System.currentTimeMillis() - Registro.ultimaRevision) / 1000
        val vivo = if (Registro.ultimaRevision == 0L) "Revisión: esperando a que abras YouTube"
            else "Última revisión de YouTube: hace $hace s"
        registro.text = vivo + "\n\n" + if (diag)
            Registro.textoEventos() + "\n\n--- Texto leído en YouTube ---\n" + Registro.textoElementos()
        else Registro.textoEventos()
    }
}
