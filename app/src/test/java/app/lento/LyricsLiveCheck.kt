package app.lento

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Prueba a mano, con internet: qué letra elige la app para una lista de canciones reales.
 * Solo corre si SONGS_TSV apunta a un archivo "archivo<TAB>título<TAB>artista<TAB>duración en ms".
 */
class LyricsLiveCheck {
    @Test
    fun chooseForRealSongs() = runBlocking {
        val input = System.getenv("SONGS_TSV")?.let(::File)
        assumeTrue(input?.exists() == true)
        val out = StringBuilder()
        input!!.readLines().map { it.split('\t') }.filter { it.size >= 4 && it[3].toLong() > 60_000 }.forEach { (file, rawTitle, rawArtist, ms) ->
            val title = rawTitle.trim().ifEmpty { file.substringBeforeLast('.') }
            val artist = rawArtist.trim().ifEmpty { UNKNOWN_ARTIST }
            var picked: LyricsResult? = null
            val lyrics = runCatching {
                LyricsRepository.choose(title, artist, ms.toLong(), { q ->
                    Thread.sleep(800) // sin apurar al servidor de letras
                    val list = runCatching { LyricsRepository.searchLrclib(q) }
                        .recoverCatching { Thread.sleep(5000); LyricsRepository.searchLrclib(q) }.getOrThrow()
                    list.also { picked = null; lastResults = it }
                }, { null })
            }.getOrElse { out.append("$file\tERROR ${it.message}\n"); return@forEach }
            val match = lyrics?.let { l -> lastResults.firstOrNull { it.synced == l.text || it.plain == l.text } }
            out.append(
                listOf(
                    file, "$artist — $title", formatMs(ms.toLong()),
                    match?.let { "${it.artist} — ${it.title} (${formatMs(it.durationMs)})" } ?: "SIN LETRA",
                    if (lyrics == null) "" else if (lyrics.synced) "sinc offset=${lyrics.offsetMs}" else "sin tiempos",
                ).joinToString("\t") + "\n",
            )
            picked
        }
        File(input.parentFile, "elegidas.tsv").writeText(out.toString())
    }

    private var lastResults: List<LyricsResult> = emptyList()

    private fun formatMs(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
}
