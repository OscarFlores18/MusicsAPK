package app.lento

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Una versión publicada en GitHub. [url] es el APK para bajar (o la página de la versión, si no tiene APK). */
data class Update(val version: String, val url: String)

/**
 * Se fija si en GitHub hay una versión más nueva que la instalada. Solo pregunta a la API pública de GitHub,
 * sin mandar nada del celular.
 */
class Updates(private val context: Context) {
    private val prefs = context.getSharedPreferences("actualizaciones", 0)

    val installed: String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty()

    /** null si no hay nada nuevo, si no hay internet o si el usuario ya dijo "Ahora no" a esa versión. */
    fun check(): Update? = runCatching {
        val c = URL(LATEST).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "Musics")
            if (c.responseCode != 200) return null
            val o = JSONObject(c.inputStream.bufferedReader().readText())
            val version = o.getString("tag_name").removePrefix("v").removePrefix("V")
            if (!isNewer(version, installed) || prefs.getString("saltear", null) == version) return null
            val assets = o.optJSONArray("assets")
            val apk = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") }?.optString("browser_download_url")
            Update(version, apk ?: o.getString("html_url"))
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    fun skip(update: Update) = prefs.edit { putString("saltear", update.version) }

    companion object {
        private const val LATEST = "https://api.github.com/repos/OscarFlores18/MusicsAPK/releases/latest"

        /** "0.15" es más nueva que "0.14"; "0.14.1" que "0.14". */
        fun isNewer(candidate: String, current: String): Boolean {
            fun parts(v: String) = v.split('.', '-').map { it.toIntOrNull() ?: 0 }
            val a = parts(candidate)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
