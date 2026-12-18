package app.lento

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** El ecualizador tiene que cambiar de verdad el volumen de cada zona, sin saturar. */
class EqualizerTest {
    private val rate = 48000

    /** Nivel de salida de un tono de [hz], respecto de la entrada, en dB. */
    private fun gain(hz: Double): Double {
        val p = EqualizerProcessor()
        p.configure(AudioFormat(rate, 1, C.ENCODING_PCM_16BIT))
        p.flush(StreamMetadata.DEFAULT)
        val frames = rate
        val input = ByteBuffer.allocateDirect(frames * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) input.putShort((6000 * sin(2 * PI * hz * i / rate)).toInt().toShort())
        input.flip()
        p.queueInput(input)
        val out = p.output
        var sum = 0.0
        var n = 0
        var i = 0
        while (out.hasRemaining()) {
            val v = out.getShort()
            // Se saltea el comienzo, mientras el filtro se acomoda.
            if (i++ > rate / 4) { sum += v.toDouble() * v; n++ }
        }
        return 20 * log10(sqrt(sum / n) / (6000 / sqrt(2.0)))
    }

    @Test
    fun offLeavesSoundUntouched() {
        Effects.turn(false)
        assertEquals(0.0, gain(60.0), 0.05)
        assertEquals(0.0, gain(5000.0), 0.05)
    }

    @Test
    fun bassPresetRaisesBassOverTheRest() {
        Effects.use(EQ_PRESETS.first { it.name == "Graves" })
        val bass = gain(60.0)
        val mid = gain(1000.0)
        // Lo que se escucha es la diferencia entre graves y medios.
        assertEquals(7.0, bass - mid, 1.0)
        assertTrue("no tiene que pasarse del máximo: $bass", bass < 3.0)
        assertEquals(bass - mid, (Effects.gainAt(60f) - Effects.gainAt(1000f)).toDouble(), 0.5)
    }

    @Test
    fun cuttingTrebleLowersIt() {
        Effects.use(EQ_PRESETS.first())
        Effects.setLevel(EQ_BANDS.indexOf(6000), -12f)
        assertTrue(gain(6000.0) < -9)
        assertEquals(0.0, gain(200.0), 0.5)
    }

    @Test
    fun hdSoundsFullerWithoutTheEqualizer() {
        Effects.turn(false)
        Effects.turnHd(true)
        try {
            assertTrue(gain(60.0) - gain(1000.0) > 2.0)
            assertTrue(gain(12000.0) - gain(1000.0) > 2.0)
        } finally {
            Effects.turnHd(false)
        }
    }
}
