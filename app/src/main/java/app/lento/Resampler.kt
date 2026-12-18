package app.lento

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cambia la velocidad y el tono juntos, como un vinilo girando más lento, sin perder calidad.
 *
 * El procesador que trae Media3 (Sonic) une las muestras con una línea recta, y eso opaca los
 * agudos y agrega distorsión. Acá cada muestra se reconstruye con un filtro sinc con ventana de
 * Kaiser que mira 64 muestras vecinas (más si se acelera).
 *
 * Mientras se arrastra la barra la tasa cambia muchas veces por segundo, así que cambiarla no puede
 * costar nada: la tabla del filtro sirve para cualquier tasa y el sonido sigue desde donde estaba.
 */
@OptIn(UnstableApi::class)
class ResamplingAudioProcessor : BaseAudioProcessor() {
    /** Muestras de entrada que se consumen por cada una de salida. */
    private var rate = 1.0

    /** El próximo flush es por un cambio de tasa y no por un salto: hay que seguir sin cortar. */
    private var continuing = false

    private var format = AudioProcessor.AudioFormat.NOT_SET
    private var channels = 0
    private val weights = FloatArray(MAX_HALF * 2)

    private var input = FloatArray(0)
    private var frames = 0

    /** Dónde cae la próxima muestra de salida dentro de [input]. */
    private var position = 0.0

    /** Como en Sonic, se llama con el procesador vacío y toma efecto en el flush que sigue. */
    fun setRate(value: Float) {
        rate = value.toDouble().coerceIn(0.01, MAX_RATE)
        continuing = true
    }

    fun getMediaDuration(playoutDuration: Long): Long = if (isActive) (playoutDuration * rate).toLong() else playoutDuration

    override fun getDurationAfterProcessorApplied(durationUs: Long): Long = if (isActive) (durationUs / rate).toLong() else durationUs

    // Si venía sonando a otra tasa y vuelve al 100%, sigue hasta el próximo salto copiando las muestras tal cual.
    override fun isActive() = super.isActive() && (rate != 1.0 || frames > 0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        if (!continuing || format != inputAudioFormat) frames = 0
        continuing = false
        format = inputAudioFormat
        channels = inputAudioFormat.channelCount
        if (rate == 1.0) position = position.roundToInt().toDouble()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val samples = inputBuffer.remaining() / 2
        if (samples == 0) return
        if (frames == 0) {
            // Antes de la primera muestra se repite esa misma, para que el filtro tenga de dónde agarrarse sin un chasquido.
            reserve(MAX_HALF * channels)
            val at = inputBuffer.position()
            for (i in 0 until MAX_HALF * channels) input[i] = inputBuffer.getShort(at + i % channels * 2).toFloat()
            frames = MAX_HALF
            position = MAX_HALF.toDouble()
        }
        reserve(samples)
        val start = frames * channels
        for (i in 0 until samples) input[start + i] = inputBuffer.getShort().toFloat()
        frames += samples / channels
        process()
    }

    // Al terminar no se completa con silencio: si sigue otra tasa u otra canción, el sonido continúa.
    // Al final de todo quedan sin sonar 64 muestras, menos de 2 milésimas de segundo.

    override fun onReset() {
        input = FloatArray(0)
        frames = 0
        rate = 1.0
        continuing = false
    }

    private fun reserve(samples: Int) {
        val needed = frames * channels + samples
        if (input.size < needed) input = input.copyOf(maxOf(needed, input.size * 2))
    }

    private fun process() {
        // Al acelerar, lo que quedaría por encima de lo audible se filtra para que no se pliegue.
        val cutoff = minOf(1.0, 1 / rate)
        val half = ceil(HALF_TAPS / cutoff).toInt()
        // Para calcular una salida hacen falta `half` muestras de cada lado.
        val count = ceil((frames - half - position) / rate).toInt()
        if (count <= 0) return
        val out = replaceOutputBuffer(count * channels * 2)

        val taps = half * 2
        val step = cutoff * STEPS
        for (n in 0 until count) {
            val at = position + n * rate
            val base = at.toInt()
            val fraction = at - base
            for (k in 0 until taps) {
                val x = abs(k - half + 1 - fraction) * step
                val i = x.toInt()
                weights[k] = if (i >= FILTER.size - 1) 0f else FILTER[i] + (x - i).toFloat() * (FILTER[i + 1] - FILTER[i])
            }
            val first = (base - half + 1) * channels
            for (c in 0 until channels) {
                var sum = 0f
                var i = first + c
                for (k in 0 until taps) {
                    sum += weights[k] * input[i]
                    i += channels
                }
                out.putShort((sum * cutoff.toFloat()).roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        out.flip()
        position += count * rate

        // Se descarta lo que ya no va a usar ninguna salida, con la tasa que sea.
        val drop = (position.toInt() - MAX_HALF + 1).coerceIn(0, frames)
        input.copyInto(input, 0, drop * channels, frames * channels)
        frames -= drop
        position -= drop
    }

    private companion object {
        const val HALF_TAPS = 32
        const val MAX_RATE = 2.0
        const val MAX_HALF = 64
        const val STEPS = 512
        const val KAISER_BETA = 9.0

        /** Medio filtro (es simétrico), con [STEPS] valores por muestra. Se calcula una sola vez. */
        val FILTER = FloatArray(HALF_TAPS * STEPS + 1) { i ->
            val x = i.toDouble() / STEPS
            val edge = x / HALF_TAPS
            val window = bessel(KAISER_BETA * sqrt(1 - edge * edge)) / bessel(KAISER_BETA)
            when {
                i == 0 -> 1f
                i % STEPS == 0 -> 0f
                else -> (window * sin(PI * x) / (PI * x)).toFloat()
            }
        }

        fun bessel(x: Double): Double {
            var sum = 1.0
            var term = 1.0
            var k = 1
            while (term > sum * 1e-12) {
                term *= (x / (2 * k)) * (x / (2 * k))
                sum += term
                k++
            }
            return sum
        }
    }
}

/**
 * Sonic queda solo para estirar el tiempo cuando velocidad y tono van por separado. Con los dos
 * vinculados no interviene, y al 100% no interviene ninguno: el audio sale tal cual está en el archivo.
 */
@OptIn(UnstableApi::class)
class SoundChain : AudioProcessorChain {
    private val stretcher = SonicAudioProcessor()
    private val resampler = ResamplingAudioProcessor()
    // El ecualizador va al final: así trabaja sobre las frecuencias tal como se escuchan.
    private val processors = arrayOf<AudioProcessor>(stretcher, resampler, EqualizerProcessor())

    override fun getAudioProcessors() = processors

    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters {
        val stretch = playbackParameters.speed / playbackParameters.pitch
        val together = abs(stretch - 1f) < 0.0001f
        stretcher.setSpeed(if (together) 1f else stretch)
        resampler.setRate(if (together) playbackParameters.speed else playbackParameters.pitch)
        return playbackParameters
    }

    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean) = false

    override fun getMediaDuration(playoutDuration: Long): Long {
        val stretched = resampler.getMediaDuration(playoutDuration)
        return if (stretcher.isActive) stretcher.getMediaDuration(stretched) else stretched
    }

    override fun getSkippedOutputFrameCount() = 0L
}
