package com.luisell.autoskiptv

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Busca versiones nuevas en GitHub y las instala con un botón. */
object Actualizador {

    private const val API = "https://api.github.com/repos/Brody5xx/AutoSkip-TV/releases/tags/ultima-version"
    private const val APK = "https://github.com/Brody5xx/AutoSkip-TV/releases/download/ultima-version/AutoSkipTV.apk"
    private const val ACCION = "com.luisell.autoskiptv.INSTALAR"

    private val principal = Handler(Looper.getMainLooper())

    /** Número de construcción de esta app (1, 2, 3...). */
    fun buildActual(c: Context): Long {
        val info = c.packageManager.getPackageInfo(c.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }

    /** Pregunta a GitHub cuál es la última construcción. Devuelve null si no hay internet. */
    fun buscar(alTerminar: (Long?) -> Unit) {
        Thread {
            val r = try {
                val con = (URL(API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000; readTimeout = 8000
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
                val texto = con.inputStream.bufferedReader().use { it.readText() }
                con.disconnect()
                val nombre = JSONObject(texto).optString("name")
                Regex("build (\\d+)").find(nombre)?.groupValues?.get(1)?.toLong()
            } catch (_: Exception) { null }
            principal.post { alTerminar(r) }
        }.start()
    }

    /** Descarga el APK nuevo y abre la pantalla de instalación de Android. */
    fun instalar(a: Activity, progreso: (Int) -> Unit, error: (String) -> Unit) {
        // La primera vez Android pide permiso para instalar apps desde AutoSkip TV
        if (!a.packageManager.canRequestPackageInstalls()) {
            try {
                a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
            } catch (_: Exception) {}
            error("Permite \"Instalar apps desconocidas\" para AutoSkip TV y vuelve a presionar Actualizar.")
            return
        }
        val app = a.applicationContext
        registrarRespuesta(app)
        Thread {
            try {
                val instalador = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                val id = instalador.createSession(params)
                instalador.openSession(id).use { sesion ->
                    val con = (URL(APK).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10000; readTimeout = 20000; instanceFollowRedirects = true
                    }
                    val total = con.contentLengthLong
                    con.inputStream.use { entrada ->
                        sesion.openWrite("AutoSkipTV.apk", 0, if (total > 0) total else -1).use { salida ->
                            val buf = ByteArray(64 * 1024)
                            var leido = 0L
                            var ultimo = -1
                            while (true) {
                                val n = entrada.read(buf)
                                if (n < 0) break
                                salida.write(buf, 0, n)
                                leido += n
                                if (total > 0) {
                                    val pct = (leido * 100 / total).toInt()
                                    if (pct != ultimo) { ultimo = pct; principal.post { progreso(pct) } }
                                }
                            }
                            sesion.fsync(salida)
                        }
                    }
                    con.disconnect()
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val pi = PendingIntent.getBroadcast(app, 7, Intent(ACCION).setPackage(app.packageName), flags)
                    sesion.commit(pi.intentSender)
                }
            } catch (e: Exception) {
                principal.post { error("No se pudo descargar. Revisa el internet e inténtalo otra vez.") }
            }
        }.start()
    }

    private var registrado = false

    private fun registrarRespuesta(app: Context) {
        if (registrado) return
        registrado = true
        val receptor = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999) == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    @Suppress("DEPRECATION")
                    val confirmar = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    c.startActivity(confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
        val filtro = IntentFilter(ACCION)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receptor, filtro, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(receptor, filtro)
    }
}
