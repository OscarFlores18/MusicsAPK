package app.lento

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.SonicAudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private const val HZ = 44100
private const val LEVEL = 16000.0

/** Compara tonos puros antes y después de cambiar la velocidad: cuánto se apagan y cuánta basura se agrega. */
class ResamplerTest {
    private fun tone(hz: Double, frames: Int = HZ) =
        ShortArray(frames * 2) { i -> (LEVEL * sin(2 * PI * hz * (i / 2) / HZ) * if (i % 2 == 0) 1.0 else 0.5).roundToInt().toShort() }

    private fun run(processor: AudioProcessor, samples: ShortArray, chunks: () -> Int): ShortArray {
        processor.configure(AudioFormat(HZ, 2, C.ENCODING_PCM_16BIT))
        processor.flush(StreamMetadata.DEFAULT)
        assertTrue(processor.isActive)
        val out = ArrayList<Short>()
        fun drain() {
            val b = processor.output
            while (b.hasRemaining()) out += b.getShort()
        }
        var at = 0
        while (at < samples.size) {
            val end = minOf(samples.size, at + chunks() * 2)
            val b = ByteBuffer.allocateDirect((end - at) * 2).order(ByteOrder.nativeOrder())
            for (i in at until end) b.putShort(samples[i])
            b.flip()
            processor.queueInput(b)
            assertFalse(b.hasRemaining())
            drain()
            at = end
        }
        processor.queueEndOfStream()
        drain()
        assertTrue(processor.isEnded)
        return out.toShortArray()
    }

    private fun mine(rate: Float) = ResamplingAudioProcessor().apply { setRate(rate) }
    private fun sonic(rate: Float) = SonicAudioProcessor().apply { setSpeed(rate); setPitch(rate) }

    /** Nivel del tono respecto del original y del resto (ruido y distorsión) respecto del tono, en dB. */
    private fun measure(out: ShortArray, hz: Double): Pair<Double, Double> {
        val from = out.size / 8
        val n = out.size / 4
        val w = 2 * PI * hz / HZ
        // Cuadrados mínimos con seno y coseno: lo que sobra es lo que se agregó.
        var ss = 0.0; var cc = 0.0; var sc = 0.0; var sy = 0.0; var cy = 0.0
        for (i in 0 until n) {
            val y = out[(from + i) * 2].toDouble(); val s = sin(w * i); val c = cos(w * i)
            ss += s * s; cc += c * c; sc += s * c; sy += s * y; cy += c * y
        }
        val det = ss * cc - sc * sc
        val a = (sy * cc - cy * sc) / det
        val b = (cy * ss - sy * sc) / det
        var rest = 0.0
        for (i in 0 until n) {
            val e = out[(from + i) * 2] - a * sin(w * i) - b * cos(w * i)
            rest += e * e
        }
        val power = (a * a + b * b) / 2
        return 10 * log10(power / (LEVEL * LEVEL / 2)) to 10 * log10(rest / n / power)
    }

    @Test
    fun keepsTheSoundClean() {
        println("tasa  tono      |  antes: nivel   basura |  ahora: nivel   basura")
        for (rate in listOf(0.5f, 0.7937005f, 0.8908987f, 0.94f, 1.26f)) for (hz in listOf(100.0, 1000.0, 5000.0, 10000.0, 15000.0)) {
            val heard = hz * rate
            val old = measure(run(sonic(rate), tone(hz)) { 1024 }, heard)
            val new = measure(run(mine(rate), tone(hz)) { 1024 }, heard)
            println("%.2f %6.0f Hz |  %7.2f dB %7.1f dB |  %7.2f dB %7.1f dB".format(rate, hz, old.first, old.second, new.first, new.second))
            assertTrue("nivel $rate $hz", abs(new.first) < 0.05)
            assertTrue("basura $rate $hz", new.second < -85)
        }
    }

    @Test
    fun pieceSizeDoesNotChangeTheResult() {
        val random = Random(1)
        val whole = run(mine(0.89f), tone(3000.0)) { HZ }
        val pieces = run(mine(0.89f), tone(3000.0)) { random.nextInt(1, 3000) }
        assertEquals(whole.size, pieces.size)
        assertTrue(whole.indices.all { abs(whole[it] - pieces[it]) <= 1 })
        assertEquals(HZ / 0.89, whole.size / 2.0, 80.0)
    }

    @Test
    fun originalSpeedIsUntouched() {
        val chain = SoundChain()
        chain.audioProcessors.forEach { it.configure(AudioFormat(HZ, 2, C.ENCODING_PCM_16BIT)) }
        // El ecualizador queda siempre en la cadena; apagado no toca nada (lo prueba EqualizerTest).
        assertTrue(chain.audioProcessors.filter { it !is EqualizerProcessor }.none { it.isActive })
    }

    /** Arrastrar la barra: una tasa distinta en cada pedacito, terminando en el 100%. */
    @Test
    fun changingTheRateNeverCutsTheSound() {
        val p = ResamplingAudioProcessor()
        p.configure(AudioFormat(HZ, 2, C.ENCODING_PCM_16BIT))
        val hz = 300.0
        val samples = tone(hz, HZ * 4)
        val out = ArrayList<Short>()
        val piece = 1152
        val pieces = samples.size / 2 / piece
        for (n in 0 until pieces) {
            // Igual que el reproductor: vaciar, cambiar la tasa y seguir.
            p.queueEndOfStream()
            assertFalse(p.output.hasRemaining())
            assertTrue(p.isEnded)
            p.setRate(if (n > pieces * 3 / 4) 1f else 1f + 0.5f * sin(n / 7f))
            p.flush(StreamMetadata.DEFAULT)
            val b = ByteBuffer.allocateDirect(piece * 4).order(ByteOrder.nativeOrder())
            for (i in n * piece * 2 until (n + 1) * piece * 2) b.putShort(samples[i])
            b.flip()
            p.queueInput(b)
            val o = p.output
            while (o.hasRemaining()) out += o.getShort()
        }
        // Un tono de 300 Hz acelerado hasta 1,5 no puede saltar más que esto entre dos muestras seguidas.
        val limit = LEVEL * 2 * PI * hz * 1.5 / HZ * 1.05 + 2
        val left = out.filterIndexed { i, _ -> i % 2 == 0 }.drop(100)
        val jump = left.zipWithNext { a, b -> abs(a - b) }.max()
        println("salto más grande $jump, límite ${limit.roundToInt()}")
        assertTrue("chasquido", jump <= limit)
        // Y nunca queda en silencio: cada 10 ms tiene que haber señal.
        assertTrue("silencio", left.chunked(HZ / 100).dropLast(1).all { c -> c.maxOf { abs(it.toInt()) } > LEVEL * 0.8 })
        // De vuelta al 100% salen exactamente las mismas muestras del archivo.
        val tail = out.takeLast(20000)
        val end = samples.toList().subList(0, samples.size)
        val shift = (0..400).firstOrNull { end.subList(pieces * piece * 2 - 20000 - it, pieces * piece * 2 - it) == tail }
        assertTrue("el 100% no es idéntico al archivo", shift != null)
    }

    @Test
    fun changingTheRateIsCheap() {
        fun cost(p: ResamplingAudioProcessor): Double {
            p.configure(AudioFormat(HZ, 2, C.ENCODING_PCM_16BIT))
            val start = System.nanoTime()
            for (i in 1..200) { p.setRate(0.5f + i * 0.007f); p.flush(StreamMetadata.DEFAULT) }
            return (System.nanoTime() - start) / 200e6
        }
        val ms = cost(ResamplingAudioProcessor())
        println("cada cambio de tasa tarda %.4f ms".format(ms))
        assertTrue(ms < 0.5)
    }

    @Test
    fun accelerating() {
        // Más agudo que lo que entra en la salida: tiene que desaparecer, no volver como otro tono.
        val out = run(mine(1.5f), tone(19000.0)) { 1024 }
        val middle = out.drop(out.size / 4).take(out.size / 2)
        assertTrue(middle.maxOf { abs(it.toInt()) } < 16)
    }
}
