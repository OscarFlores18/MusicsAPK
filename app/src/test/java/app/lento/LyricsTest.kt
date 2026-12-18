package app.lento

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LyricsTest {
    /** Volumen de una canción de [seconds] con la parte fuerte entre [loudFrom] y [loudTo]. */
    private fun envelope(seconds: Int, loudFrom: Int, loudTo: Int) = ByteArray(seconds * 100) { i ->
        val s = i / 100
        val beat = if (i % 50 < 10) 60 else 0 // un poco de movimiento, como la música
        (if (s in loudFrom until loudTo) 140 + beat else 15 + beat / 4).toByte()
    }

    private fun lrc(vararg seconds: Int) = Lyrics(seconds.joinToString("\n") { "[%02d:%02d.00]línea".format(it / 60, it % 60) })

    @Test
    fun videoWithIntroShiftsTheLyricsLater() {
        // La versión de la letra dura 3:00. El archivo trae 20 s de intro hablada antes.
        val lyrics = lrc(10, 40, 80, 120, 150)
        val shift = LyricsRepository.align(lyrics, 20_000, envelope(200, 20, 200))
        assertTrue("corrimiento $shift", abs(shift - 20_000) <= 1000)
    }

    @Test
    fun extraEndingKeepsTheLyricsInPlace() {
        val lyrics = lrc(10, 40, 80, 120, 150)
        val shift = LyricsRepository.align(lyrics, 20_000, envelope(200, 0, 180))
        assertTrue("corrimiento $shift", abs(shift) <= 1000)
    }

    @Test
    fun wordTimesAreRead() {
        val line = Lyrics("[00:12.00]<00:12.00>Hace <00:12.50>tiempo <00:13.20>que").lines.single()
        assertEquals("Hace tiempo que", line.text)
        assertEquals(listOf(0 to 12_000L, 5 to 12_500L, 12 to 13_200L), line.words)
    }
}
