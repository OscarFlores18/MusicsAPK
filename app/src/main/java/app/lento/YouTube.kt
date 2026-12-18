package app.lento

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Un video guardado es solo su enlace: se reproduce siempre desde YouTube. */
data class SavedVideo(val id: String, val title: String, val channel: String)

private val VIDEO_ID = Regex("""[\w-]{11}""")

fun youTubeSearchUrl(query: String) = "https://m.youtube.com/results?search_query=" + URLEncoder.encode(query, "UTF-8")
fun youTubeVideoUrl(id: String) = "https://m.youtube.com/watch?v=$id"

/** Páginas que se pueden abrir adentro de la app: YouTube y los avisos de consentimiento de Google. */
fun isYouTubePage(uri: Uri): Boolean {
    val host = uri.host.orEmpty()
    return uri.scheme == "https" &&
        (host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" || host == "consent.google.com")
}

fun youTubeVideoId(url: String?): String? {
    val uri = url?.toUri() ?: return null
    if (!isYouTubePage(uri)) return null
    val id = when {
        uri.host == "youtu.be" -> uri.pathSegments.firstOrNull()
        uri.path == "/watch" -> uri.getQueryParameter("v")
        uri.pathSegments.firstOrNull() == "shorts" -> uri.pathSegments.getOrNull(1)
        else -> null
    }
    return id?.takeIf { VIDEO_ID.matches(it) }
}

fun isYouTubeSearch(url: String?): Boolean = url?.toUri()?.let { isYouTubePage(it) && it.path == "/results" } ?: false

/** Recuerda qué video eligió el usuario para cada canción, para abrirlo directo la próxima vez. */
class MusicVideos(context: Context) {
    private val prefs = context.getSharedPreferences("videos", 0)

    // Con el título, por si el celular reusa el id para otra canción.
    private fun key(song: Song) = "${song.uri.lastPathSegment}_${song.fileTitle.hashCode()}"

    fun searchUrl(song: Song) = youTubeSearchUrl(lyricsQuery(song) + " video oficial")
    /** Sube con cada cambio, para que la pantalla se entere. */
    var version by mutableIntStateOf(0)
        private set

    fun startUrl(song: Song) = savedId(song)?.let(::youTubeVideoUrl) ?: searchUrl(song)
    fun savedId(song: Song): String? = prefs.getString(key(song), null)

    fun remember(song: Song, videoId: String) {
        prefs.edit { putString(key(song), videoId) }
        version++
    }

    fun forget(song: Song) {
        prefs.edit { remove(key(song)) }
        version++
    }
}

class YouTubeStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "youtube.json"))

    fun load(): List<SavedVideo> = runCatching {
        val array = JSONArray(file.readFully().decodeToString())
        List(array.length()) { i ->
            array.getJSONObject(i).run { SavedVideo(getString("id"), getString("title"), getString("channel")) }
        }
    }.getOrDefault(emptyList())

    fun save(videos: List<SavedVideo>) {
        val array = JSONArray()
        videos.forEach { array.put(JSONObject().put("id", it.id).put("title", it.title).put("channel", it.channel)) }
        val out = file.startWrite()
        try {
            out.write(array.toString().encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}

/** null si falla por cualquier motivo. */
internal fun download(url: String): ByteArray? = runCatching {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 8000
        c.readTimeout = 8000
        if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null
    } finally {
        c.disconnect()
    }
}.getOrNull()

/** Título y canal, por el servicio público de YouTube para compartir enlaces (oEmbed). */
fun fetchVideoInfo(id: String): SavedVideo? = runCatching {
    val link = URLEncoder.encode("https://www.youtube.com/watch?v=$id", "UTF-8")
    val json = JSONObject(download("https://www.youtube.com/oembed?format=json&url=$link")!!.decodeToString())
    SavedVideo(id, json.getString("title"), json.optString("author_name"))
}.getOrNull()

fun fetchThumbnail(id: String): Bitmap? =
    download("https://i.ytimg.com/vi/$id/mqdefault.jpg")?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
