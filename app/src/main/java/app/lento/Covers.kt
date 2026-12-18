package app.lento

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Size
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.net.toUri
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import kotlin.math.abs

data class CoverResult(
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val durationMs: Long,
    val isAlbum: Boolean,
    /** Recopilados de varios artistas: casi nunca son el disco donde salió la canción. */
    val various: Boolean,
    private val artwork: String,
    /** Cuándo salió el disco, "2023-09-08". Solo se averigua para los que coinciden con la canción. */
    val released: String? = null,
    /** Es la tapa con la que salió la canción en su disco, o en el single si no tiene disco. */
    val original: Boolean = false,
) {
    fun url(px: Int): String = artwork.replace(ARTWORK_SIZE, "/${px}x$px")
}

private val ARTWORK_SIZE = Regex("""/\d+x\d+(?=[^/]*$)""")

/**
 * Tapas guardadas por la app: las que el usuario elige y las que se bajan de los catálogos de iTunes y Deezer
 * cuando el archivo no trae una. El archivo de música nunca se modifica.
 */
object Covers {
    private const val PIXELS = 1000
    private lateinit var dir: File

    /** Sube cada vez que cambia la tapa de una canción, para que las pantallas la recarguen. */
    private val versions = mutableStateMapOf<String, Int>()

    fun init(context: Context) {
        dir = File(context.filesDir, "tapas").apply { mkdirs() }
    }

    fun versionOf(songId: String): Int = versions[songId] ?: 0

    // El título va en el nombre por si el celular reusa el id para otra canción.
    private fun fileOf(song: Song) = File(dir, "${song.uri.lastPathSegment}_${song.fileTitle.hashCode()}.jpg")

    /** Marca de que ya se buscó sin suerte, o de que el usuario prefiere la original. */
    private fun skipOf(song: Song) = File(dir, "${fileOf(song).name}.sin")

    fun load(song: Song): Bitmap? = fileOf(song).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    /** Para la notificación. La versión en la dirección evita que quede la tapa anterior en memoria. */
    fun uriOf(song: Song): Uri? = fileOf(song).takeIf { it.exists() }
        ?.let { "${Uri.fromFile(it)}?v=${versionOf(song.id)}".toUri() }

    fun needsSearch(context: Context, song: Song): Boolean =
        !fileOf(song).exists() && !skipOf(song).exists() &&
            runCatching { context.contentResolver.loadThumbnail(song.uri, Size(64, 64), null) }.isFailure

    /** Devuelve false si no hay internet o no apareció nada. */
    fun findAndSave(song: Song): Boolean = try {
        val result = find(song)
        if (result == null) skipOf(song).createNewFile()
        result != null && save(song, result)
    } catch (_: IOException) {
        false
    }

    fun save(song: Song, result: CoverResult): Boolean {
        val bytes = download(result.url(PIXELS)) ?: return false
        return save(song, BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false)
    }

    fun save(context: Context, song: Song, image: Uri): Boolean = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, image)) { decoder, info, _ ->
            val scale = PIXELS.toFloat() / minOf(info.size.width, info.size.height)
            if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrNull()?.let { save(song, it) } ?: false

    private fun save(song: Song, bitmap: Bitmap): Boolean = runCatching {
        // Primero a un archivo aparte: si se corta a la mitad no queda una tapa rota.
        val temp = File.createTempFile("tapa", null, dir)
        val written = temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        written && temp.renameTo(fileOf(song))
    }.getOrDefault(false)

    fun restoreOriginal(song: Song) {
        fileOf(song).delete()
        skipOf(song).writeText("original")
    }

    /** Con otro nombre puede aparecer la tapa que antes no, salvo que el usuario haya pedido la original. */
    fun searchAgain(song: Song) {
        skipOf(song).let { if (it.length() == 0L) it.delete() }
    }

    fun delete(song: Song) {
        fileOf(song).delete()
        skipOf(song).delete()
    }

    /** En el hilo principal, después de guardar o borrar. */
    fun notifyChanged(song: Song) {
        versions[song.id] = versionOf(song.id) + 1
    }

    /** Todas las tapas para elegir: primero las de esta canción, desde la original, y después el resto. */
    @Throws(IOException::class)
    fun options(song: Song, query: String): List<CoverResult> {
        val found = searchITunes(query)
        val guess = guesses(song).firstNotNullOfOrNull { g -> found.filter { matches(it, g, song) }.ifEmpty { null } }.orEmpty()
        val ranked = if (guess.any { it.isAlbum }) rank(guess, ::datesFromITunes) else {
            // iTunes no siempre devuelve la canción buscada: se completa con Deezer.
            val more = runCatching { searchDeezer(query) }.getOrDefault(emptyList())
            val extra = guesses(song).firstNotNullOfOrNull { g -> more.filter { matches(it, g, song) }.ifEmpty { null } }.orEmpty()
            rank(extra, ::datesFromDeezer).ifEmpty { rank(guess, ::datesFromITunes) }
        }
        return (ranked + found.sortedBy { !it.isAlbum }).distinctBy { it.url(300) }.distinctBy { it.album to it.artist }
    }

    private fun find(song: Song): CoverResult? =
        guesses(song).filter { words(it.second).isNotEmpty() }.firstNotNullOfOrNull { (artist, title) ->
            options(song, listOfNotNull(artist, title).joinToString(" ")).firstOrNull { it.original }
        }

    private fun matches(r: CoverResult, guess: Pair<String?, String>, song: Song): Boolean {
        val (artist, title) = guess
        if (words(cleanTitle(r.title)) != words(title)) return false
        if (artist == null) return abs(r.durationMs - song.durationMs) <= SAME_RECORDING_MS
        val wanted = words(artist)
        val found = words(r.artist)
        return found.isNotEmpty() && wanted.isNotEmpty() && (found.containsAll(wanted) || wanted.containsAll(found))
    }

    /** El disco más viejo del artista con esa canción es el original; los demás son reediciones o recopilados. */
    private fun rank(results: List<CoverResult>, dates: (List<CoverResult>) -> Map<String, String>): List<CoverResult> {
        if (results.isEmpty()) return results
        val byId = runCatching { dates(results) }.getOrDefault(emptyMap())
        return results.map { it.copy(released = byId[it.albumId]) }
            .sortedWith(compareBy({ !it.isAlbum }, { it.various }, { it.released ?: "9999" }, { it.album.length }))
            .mapIndexed { i, r -> r.copy(original = i == 0) }
    }

    @Throws(IOException::class)
    private fun json(url: String): JSONObject = try {
        JSONObject((download(url) ?: throw IOException("Sin respuesta")).decodeToString())
    } catch (e: JSONException) {
        throw IOException(e)
    }

    private fun JSONObject.list(key: String): List<JSONObject> =
        optJSONArray(key)?.let { array -> List(array.length()) { array.getJSONObject(it) } }.orEmpty()

    private fun searchITunes(query: String): List<CoverResult> =
        json("https://itunes.apple.com/search?media=music&entity=song&limit=50&term=" + URLEncoder.encode(query, "UTF-8"))
            .list("results")
            .filter { it.optString("artworkUrl100").startsWith("https://") }
            .map {
                val album = it.optString("collectionName")
                CoverResult(
                    it.optString("trackName"), it.optString("artistName"), album, it.optString("collectionId"),
                    it.optLong("trackTimeMillis"),
                    isAlbum = !album.endsWith("- Single") && !album.endsWith("- EP"),
                    various = it.optString("collectionArtistName") == "Various Artists",
                    artwork = it.getString("artworkUrl100"),
                )
            }

    private fun datesFromITunes(results: List<CoverResult>): Map<String, String> =
        json("https://itunes.apple.com/lookup?id=" + results.map { it.albumId }.distinct().joinToString(","))
            .list("results").associate { it.optString("collectionId") to it.optString("releaseDate").take(10) }

    private fun searchDeezer(query: String): List<CoverResult> =
        json("https://api.deezer.com/search?limit=40&q=" + URLEncoder.encode(query, "UTF-8"))
            .list("data")
            .filter { it.optJSONObject("album")?.optString("cover_xl").orEmpty().startsWith("https://") }
            .map {
                val album = it.getJSONObject("album")
                val title = it.optString("title")
                CoverResult(
                    title, it.optJSONObject("artist")?.optString("name").orEmpty(), album.optString("title"), album.optString("id"),
                    it.optLong("duration") * 1000,
                    // Deezer no lo dice en la búsqueda, pero los singles se llaman igual que la canción.
                    isAlbum = words(cleanTitle(album.optString("title"))) != words(cleanTitle(title)),
                    various = false,
                    artwork = album.getString("cover_xl"),
                )
            }

    private fun datesFromDeezer(results: List<CoverResult>): Map<String, String> =
        results.map { it.albumId }.distinct().take(5).associateWith { json("https://api.deezer.com/album/$it").optString("release_date") }
}
