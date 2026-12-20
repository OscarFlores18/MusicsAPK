package app.lento

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs

/**
 * [timeMs] es null cuando la letra no tiene tiempos. [words] son los tiempos de cada palabra, cuando la
 * letra los trae (formato LRC "mejorado"): posición en [text] donde empieza y cuándo se canta.
 */
data class LyricLine(val timeMs: Long?, val text: String, val words: List<Pair<Int, Long>>? = null)

/** De dónde salió una letra guardada. */
object LyricsSource {
    /** La eligió la app sola, con la búsqueda actual. */
    const val AUTO = "auto2"

    /** La eligió, pegó o ajustó el usuario: no se vuelve a buscar sola. */
    const val USER = "usuario"
}

/** [offsetMs] positivo adelanta la letra. [source] es null en las guardadas por versiones viejas. */
data class Lyrics(val text: String, val offsetMs: Long = 0, val source: String? = LyricsSource.USER) {
    val lines: List<LyricLine> = parseLrc(text)
    val synced: Boolean = lines.firstOrNull()?.timeMs != null

    /** Última línea que ya empezó, o -1 antes de la primera. */
    fun indexAt(positionMs: Long): Int = lines.indexOfLast { (it.timeMs ?: Long.MAX_VALUE) <= positionMs + offsetMs }
}

data class LyricsResult(
    val title: String,
    val artist: String,
    val durationMs: Long,
    val synced: String?,
    val plain: String?,
)

private val TIME_TAG = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
private val WORD_TAG = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")
private val WORD_TIME = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
private val META_TAG = Regex("""^\[[a-zA-Z#]+:.*]$""")

/** Acepta formato LRC ("[01:23.45] texto") o texto común. */
fun parseLrc(text: String): List<LyricLine> {
    val timed = mutableListOf<LyricLine>()
    val plain = mutableListOf<LyricLine>()
    text.removePrefix("﻿").lineSequence().map { it.trim() }.forEach { line ->
        if (META_TAG.matches(line)) return@forEach
        val tags = TIME_TAG.findAll(line).toList()
        val body = line.replace(TIME_TAG, "")
        val words = body.replace(WORD_TAG, "").trim()
        if (tags.isEmpty()) {
            plain += LyricLine(null, words)
        } else {
            val wordTimes = wordTimes(body)
            tags.forEach { tag ->
                val (min, sec, fraction) = tag.destructured
                timed += LyricLine(toMs(min, sec, fraction), words, wordTimes)
            }
        }
    }
    if (timed.isNotEmpty()) return timed.sortedBy { it.timeMs }
    return plain.dropWhile { it.text.isEmpty() }.dropLastWhile { it.text.isEmpty() }
}

private fun toMs(min: String, sec: String, fraction: String) =
    min.toLong() * 60_000 + sec.toLong() * 1000 + fraction.padEnd(3, '0').take(3).toLong()

/** "<00:12.00>Hace <00:12.50>tiempo" → dónde empieza cada palabra en el texto limpio y cuándo. */
private fun wordTimes(body: String): List<Pair<Int, Long>>? {
    if (!WORD_TAG.containsMatchIn(body)) return null
    val out = ArrayList<Pair<Int, Long>>()
    val leading = body.length - body.trimStart().length
    var clean = 0
    var at = 0
    WORD_TAG.findAll(body).forEach { m ->
        clean += m.range.first - at
        at = m.range.last + 1
        val (min, sec, fraction) = WORD_TIME.find(m.value)!!.destructured
        out += (clean - leading).coerceAtLeast(0) to toMs(min, sec, fraction)
    }
    return out.takeIf { it.isNotEmpty() }
}

fun toLrc(lines: List<LyricLine>): String = lines.joinToString("\n") {
    val t = it.timeMs ?: 0
    String.format(Locale.ROOT, "[%02d:%02d.%02d]%s", t / 60_000, t / 1000 % 60, t % 1000 / 10, it.text)
}

// ---- Adivinar artista y título a partir de nombres de archivo desprolijos ----

/** Dos versiones que difieren en menos que esto se toman como la misma grabación. */
internal const val SAME_RECORDING_MS = 4000L

private val BRACKET_NOISE = Regex(
    """[(\[][^)\]]*\b(official|oficial|video|videoclip|lyrics?|letra|audio|hd|hq|4k|visualizer|remaster(ed)?|""" +
        """slowed|reverb|sped|nightcore|explicit|prod|feat|ft)\b[^)\]]*[)\]]""",
    RegexOption.IGNORE_CASE,
)
private val YOUTUBE_ID = Regex("""\[[\w-]{11}]$""")
private val TRACK_NUMBER = Regex("""^\d{1,2}\s*[-.]\s+""")
private val SUFFIX_NOISE = Regex("""\s[-–]\s(\d{4}\s)?(remaster|live|en vivo|single version|radio edit).*$""", RegexOption.IGNORE_CASE)
private val FEATURING = Regex("""\s(feat|ft)\.?\s.*$""", RegexOption.IGNORE_CASE)
private val DASH = Regex("""\s[-–—]\s""")
private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")

/**
 * Saca los caracteres invisibles que traen muchos audios pasados por WhatsApp al principio del título y del
 * artista (la marca "\uFEFF"). Con eso pegado no se encontraba la letra de ninguna canción.
 */
internal fun tidy(text: String) = text.replace(INVISIBLE, "").trim()

private val INVISIBLE = Regex("[\\uFEFF\\u200B-\\u200F\\u2060]")

internal fun cleanTitle(raw: String) = tidy(raw).replace('_', ' ').trim()
    .replace(WEB, "")
    .replace(OFFICIAL_TAIL, "")
    .replace(YOUTUBE_ID, "")
    .replace(BRACKET_NOISE, "")
    .replace(TRACK_NUMBER, "")
    .replace(SUFFIX_NOISE, "")
    .replace(FEATURING, "")
    .trim()

internal fun words(text: String) = normalize(text).split(NOT_WORD).filter { it.isNotEmpty() }.toSet()

/** Pares artista/título para probar, del más al menos probable. El artista es null si no se conoce. */
internal fun guesses(song: Song) = guesses(song.title, song.artist)

internal fun guesses(rawTitle: String, rawArtist: String): List<Pair<String?, String>> {
    val artist = cleanArtist(rawArtist)
    val main = firstArtist(artist)
    // "Canción // Letra." o "Espera un poco || La Nave Del Olvido - Mon Laferte": se prueba cada parte.
    val segments = tidy(rawTitle).split(SEGMENT).map(::cleanTitle).filter { it.isNotBlank() }
    val first = LinkedHashSet<Pair<String?, String>>()
    val later = LinkedHashSet<Pair<String?, String>>()
    for (title in segments) {
        val parts = title.split(DASH, limit = 2).map { it.trim() }
        if (parts.size == 2 && parts.all { it.isNotEmpty() }) {
            first += parts[0] to parts[1]
            firstArtist(parts[0]).takeIf { it != parts[0] }?.let { first += it to parts[1] }
            later += parts[1] to parts[0] // a veces está al revés: "Canción - Artista"
        }
        first += artist to title
        if (main != artist) first += main to title
    }
    return (first + later).take(MAX_GUESSES)
}

private const val MAX_GUESSES = 6
private val SEGMENT = Regex("""\s*(//|\|\|)\s*""")
private val WEB = Regex("""\(?\b(https?://|www\.)\S+?\)?(?=\s|$)""", RegexOption.IGNORE_CASE)
private val OFFICIAL_TAIL = Regex("""[,\s]*\b(official|oficial)\s+(music\s+)?(video|audio|lyric video)\b.*$""", RegexOption.IGNORE_CASE)
private val ARTIST_SPLIT = Regex("""\s*(,|&|\bft\.?\s|\bfeat\.?\s|\bfeaturing\s|\sy\s|\sx\s|•)\s*""", RegexOption.IGNORE_CASE)

private fun cleanArtist(raw: String): String? =
    tidy(raw).replace(WEB, "").replace(Regex("""\s+-\s+Topic$"""), "").trim()
        .takeIf { it.isNotEmpty() && it != UNKNOWN_ARTIST }

/** "Plan B ft Tego Calderon" → "Plan B". */
private fun firstArtist(artist: String?): String? = artist?.split(ARTIST_SPLIT)?.firstOrNull()?.trim()?.ifEmpty { null } ?: artist

/** Texto inicial para la búsqueda manual. */
fun lyricsQuery(song: Song): String = guesses(song).first().let { (artist, title) -> listOfNotNull(artist, title).joinToString(" ") }

/** Busca letras en LRCLIB (base abierta y gratuita) y las guarda en el celular. */
class LyricsRepository(private val context: Context) {
    private val dir = File(context.filesDir, "letras").apply { mkdirs() }

    private fun fileOf(song: Song) = File(dir, "${song.uri.lastPathSegment}.json")

    /** null si nunca se buscó. Un texto vacío significa que el usuario la quitó. */
    fun saved(song: Song): Lyrics? = runCatching {
        val o = JSONObject(fileOf(song).readText())
        // El título confirma que el id sigue siendo de la misma canción.
        if (o.getString("title") != song.fileTitle) return null
        Lyrics(o.getString("text"), o.getLong("offset"), if (o.has("fuente")) o.getString("fuente") else null)
    }.getOrNull()

    fun save(song: Song, lyrics: Lyrics) {
        fileOf(song).writeText(
            JSONObject().put("title", song.fileTitle).put("text", lyrics.text).put("offset", lyrics.offsetMs)
                .put("fuente", lyrics.source).toString(),
        )
    }

    fun delete(song: Song) {
        fileOf(song).delete()
    }

    @Throws(IOException::class)
    fun search(query: String): List<LyricsResult> = searchLrclib(query)

    /**
     * Elige sola la mejor letra, o null si ninguna parece ser de esta canción.
     *
     * Prefiere siempre una con tiempos. Si tu archivo dura distinto que la versión de la base (pasa mucho con
     * los bajados de YouTube, que traen una intro o un final de más), igual la usa y acomoda los tiempos
     * mirando el audio: [envelope] es el volumen de la canción, 100 valores por segundo.
     */
    @Throws(IOException::class)
    suspend fun find(song: Song, envelope: suspend () -> ByteArray?): Lyrics? =
        choose(song.title, song.artist, song.durationMs, ::search, envelope)

    companion object {
    /** Igual que [find], sin celular de por medio: sirve para probar la búsqueda con canciones reales. */
    suspend fun choose(
        rawTitle: String,
        rawArtist: String,
        durationMs: Long,
        search: (String) -> List<LyricsResult>,
        envelope: suspend () -> ByteArray?,
    ): Lyrics? {
        val song = Durations(durationMs)
        for ((artist, title) in guesses(rawTitle, rawArtist)) {
            if (title.isBlank()) continue
            val results = search(listOfNotNull(artist, title).joinToString(" "))
                .filter { matches(it, artist, title, song.durationMs) }
                // Primero el mismo título exacto, después la duración más parecida.
                .sortedWith(compareBy({ words(cleanTitle(it.title)) != words(title) }, { gap(it, song) }))
            results.firstOrNull { it.synced != null && gap(it, song) <= SAME_RECORDING_MS }?.let {
                return Lyrics(it.synced!!, source = LyricsSource.AUTO)
            }
            // Otra duración: sin artista seguro sería adivinar demasiado.
            if (artist != null) results.firstOrNull { it.synced != null && gap(it, song) <= MAX_SHIFT_MS }?.let {
                val lyrics = Lyrics(it.synced!!, source = LyricsSource.AUTO)
                val shift = align(lyrics, song.durationMs - it.durationMs, envelope())
                return lyrics.copy(offsetMs = -shift)
            }
            results.firstOrNull { it.plain != null }?.let { return Lyrics(it.plain!!, source = LyricsSource.AUTO) }
        }
        return null
    }

    private class Durations(val durationMs: Long)

    private fun gap(result: LyricsResult, song: Durations) = abs(result.durationMs - song.durationMs)

    private fun matches(r: LyricsResult, artist: String?, title: String, durationMs: Long): Boolean {
        val wanted = words(title)
        val found = words(cleanTitle(r.title))
        if (wanted.isEmpty() || found.isEmpty()) return false
        if (!found.containsAll(wanted) && !wanted.containsAll(found)) return false
        // Sin artista, un título solo es ambiguo: tiene que coincidir también la duración.
        if (artist == null) return abs(r.durationMs - durationMs) <= SAME_RECORDING_MS
        // El artista tiene que coincidir de verdad (antes alcanzaba con una palabra del título).
        val by = words(r.artist)
        return words(artist).any { it in by }
    }

        @Throws(IOException::class)
        fun searchLrclib(query: String): List<LyricsResult> {
            val url = URL("https://lrclib.net/api/search?q=" + URLEncoder.encode(query, "UTF-8"))
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", "Musics")
                if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
                val array = JSONArray(connection.inputStream.bufferedReader().readText())
                return List(array.length()) { i ->
                    val o = array.getJSONObject(i)
                    fun text(key: String) = if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotBlank() }
                    LyricsResult(
                        title = text("trackName").orEmpty(),
                        artist = text("artistName").orEmpty(),
                        durationMs = (o.optDouble("duration", 0.0) * 1000).toLong(),
                        synced = text("syncedLyrics"),
                        plain = text("plainLyrics"),
                    )
                }.filter { it.synced != null || it.plain != null }
            } catch (e: org.json.JSONException) {
                throw IOException(e)
            } finally {
                connection.disconnect()
            }
        }

        /** Más diferencia que esto ya es otra versión (en vivo, remix): los tiempos no servirían. */
        private const val MAX_SHIFT_MS = 35_000L

        /**
         * Cuánto correr la letra (en ms, positivo = más tarde) para que caiga sobre la canción, sabiendo que el
         * archivo dura [extraMs] más que la versión de la letra. Se busca dónde cae esa versión dentro del
         * archivo: donde lo que queda adentro suena más fuerte que la intro o el final de más que quedan afuera.
         */
        fun align(lyrics: Lyrics, extraMs: Long, envelope: ByteArray?): Long {
            val times = lyrics.lines.mapNotNull { it.timeMs }
            if (envelope == null || times.isEmpty() || envelope.isEmpty()) return maxOf(0, extraMs).takeIf { it < 1500 } ?: 0
            val perSecond = Waveforms.PER_SECOND
            val prefix = DoubleArray(envelope.size + 1)
            for (i in envelope.indices) prefix[i + 1] = prefix[i] + (envelope[i].toInt() and 0xFF)
            fun mean(from: Int, to: Int): Double {
                val a = from.coerceIn(0, envelope.size)
                val b = to.coerceIn(0, envelope.size)
                return if (b <= a) 0.0 else (prefix[b] - prefix[a]) / (b - a)
            }
            val versionMs = envelope.size * 1000L / perSecond - extraMs
            fun score(shift: Long): Double {
                val start = (shift * perSecond / 1000).toInt()
                val end = ((shift + versionMs) * perSecond / 1000).toInt()
                val inside = mean(start, end)
                val outsideCount = start.coerceIn(0, envelope.size) + (envelope.size - end.coerceIn(0, envelope.size))
                val outside = if (outsideCount == 0) inside else
                    (mean(0, start) * start.coerceIn(0, envelope.size) + mean(end, envelope.size) * (envelope.size - end.coerceIn(0, envelope.size))) / outsideCount
                return inside - outside
            }
            val from = minOf(0L, extraMs) - 1000
            val to = maxOf(0L, extraMs) + 1000
            var best = 0L
            var bestScore = score(0)
            var shift = from
            while (shift <= to) {
                val s = score(shift)
                if (s > bestScore + 0.01) {
                    best = shift
                    bestScore = s
                }
                shift += 250
            }
            return best
        }
    }
}
