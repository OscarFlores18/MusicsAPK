package app.lento

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cuánto suena cada zona del sonido, de graves a agudos, para dibujar las barras del reproductor.
 *
 * El audio se analiza cuando pasa hacia el parlante, que es hasta un segundo antes de que se escuche:
 * por eso cada medición guarda a qué momento de la canción corresponde y se muestra en el momento justo.
 */
object AudioLevels {
    const val BARS = 28
    private const val SIZE = 2048
    private const val HOP = 1024
    private const val SLOTS = 256

    /** Solo se calcula mientras las barras están a la vista. */
    @Volatile
    var watching = false

    private val times = LongArray(SLOTS) { Long.MIN_VALUE }
    /** En decibeles, ya compensados para que los agudos también se vean. */
    private val levels = Array(SLOTS) { FloatArray(BARS) }
    private var next = 0

    private var positionUs = 0L
    private var positionAtMs = 0L
    private var speed = 1f

    // Todo lo de acá abajo lo usa únicamente el hilo de reproducción.
    private val recent = FloatArray(SIZE)
    private var writeAt = 0
    private var sinceHop = 0
    private var expectedUs = Long.MIN_VALUE
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private val magnitude = FloatArray(SIZE / 2)
    private val window = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / SIZE)).toFloat() }
    private val cosines = FloatArray(SIZE / 2) { cos(2 * PI * it / SIZE).toFloat() }
    private val sines = FloatArray(SIZE / 2) { sin(2 * PI * it / SIZE).toFloat() }

    /** Copia en [out] los niveles (de 0 a 1) de lo que se está escuchando ahora. */
    fun read(out: FloatArray) = synchronized(this) {
        val now = positionUs + ((SystemClock.elapsedRealtime() - positionAtMs).coerceIn(0, 300) * 1000 * speed).toLong()
        var best = -1
        for (i in 0 until SLOTS) {
            if (times[i] != Long.MIN_VALUE && abs(times[i] - now) < 80_000 && (best < 0 || abs(times[i] - now) < abs(times[best] - now))) best = i
        }
        if (best < 0) {
            out.fill(0f)
            return@synchronized
        }
        val eq = equalization()
        // Con el ecualizador puesto, las barras muestran lo que se escucha.
        for (b in 0 until BARS) out[b] = ((levels[best][b] + eq[b] + 46) / 42).coerceIn(0f, 1f)
    }

    private var eqFor: EqSettings? = null
    private val eqDb = FloatArray(BARS)

    private fun equalization(): FloatArray {
        val settings = Effects.settings
        if (settings !== eqFor) {
            eqFor = settings
            for (b in 0 until BARS) eqDb[b] = Effects.gainAt(sqrt(edge(b) * edge(b + 1)))
        }
        return eqDb
    }

    fun setPosition(us: Long, playbackSpeed: Float) = synchronized(this) {
        positionUs = us
        positionAtMs = SystemClock.elapsedRealtime()
        speed = playbackSpeed
    }

    fun clear() {
        synchronized(this) { times.fill(Long.MIN_VALUE) }
        expectedUs = Long.MIN_VALUE
    }

    /** Lee [buffer] sin consumirlo. */
    fun feed(buffer: ByteBuffer, timeUs: Long, encoding: Int, sampleRate: Int, channels: Int) {
        val bytes = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        if (!watching || sampleRate <= 0 || channels <= 0) return
        if (expectedUs == Long.MIN_VALUE || abs(timeUs - expectedUs) > 50_000) {
            recent.fill(0f)
            sinceHop = 0
        }
        val data = buffer.duplicate().order(ByteOrder.nativeOrder())
        val frames = data.remaining() / (bytes * channels)
        for (f in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) sum += if (bytes == 2) data.getShort() / 32768f else data.getFloat()
            recent[writeAt] = sum / channels
            writeAt = (writeAt + 1) % SIZE
            if (++sinceHop == HOP) {
                sinceHop = 0
                // La medición corresponde al medio del pedazo analizado.
                analyze(timeUs + (f + 1 - SIZE / 2) * 1_000_000L / sampleRate, sampleRate)
            }
        }
        expectedUs = timeUs + frames * 1_000_000L / sampleRate
    }

    private fun analyze(timeUs: Long, sampleRate: Int) {
        for (i in 0 until SIZE) re[i] = recent[(writeAt + i) % SIZE] * window[i]
        im.fill(0f)
        fft()
        // Con esta escala, un tono puro al máximo vale 1.
        for (i in magnitude.indices) magnitude[i] = sqrt(re[i] * re[i] + im[i] * im[i]) * 4 / SIZE
        val hzPerBin = sampleRate.toFloat() / SIZE
        synchronized(this) {
            val slot = levels[next]
            for (b in 0 until BARS) slot[b] = level(edge(b) / hzPerBin, edge(b + 1) / hzPerBin, edge(b))
            times[next] = timeUs
            next = (next + 1) % SLOTS
        }
    }

    private fun edge(bar: Int) = LOWEST_HZ * (HIGHEST_HZ / LOWEST_HZ).pow(bar.toFloat() / BARS)

    private fun level(from: Float, to: Float, hz: Float): Float {
        // En los graves una barra es más angosta que lo que distingue el análisis: se interpola.
        val middle = (from + to) / 2
        val i = middle.toInt()
        if (i + 1 >= magnitude.size) return -200f // más agudo de lo que trae el archivo: no hay nada
        var peak = magnitude[i] + (middle - i) * (magnitude[i + 1] - magnitude[i])
        for (k in from.toInt() + 1..to.toInt().coerceAtMost(magnitude.lastIndex)) peak = maxOf(peak, magnitude[k])
        // La música tiene mucha más fuerza en los graves: se compensa para que los agudos también se vean.
        return 20 * log10(peak + 1e-6f) + 3.5f * ln(hz / LOWEST_HZ) / ln(2f)
    }

    /** Transformada rápida de Fourier sobre [re] e [im]. */
    private fun fft() {
        var j = 0
        for (i in 1 until SIZE) {
            var bit = SIZE shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val t = re[i]
                re[i] = re[j]
                re[j] = t
            }
        }
        var length = 2
        while (length <= SIZE) {
            val step = SIZE / length
            val half = length / 2
            for (start in 0 until SIZE step length) for (k in 0 until half) {
                val c = cosines[k * step]
                val s = -sines[k * step]
                val a = start + k
                val b = a + half
                val x = re[b] * c - im[b] * s
                val y = re[b] * s + im[b] * c
                re[b] = re[a] - x
                im[b] = im[a] - y
                re[a] += x
                im[a] += y
            }
            length *= 2
        }
    }

    private const val LOWEST_HZ = 40f
    private const val HIGHEST_HZ = 14000f
}

/** Salida de audio normal, que además le cuenta a [AudioLevels] qué está pasando. No cambia el sonido. */
@OptIn(UnstableApi::class)
class MeteredAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private var encoding = C.ENCODING_INVALID
    private var sampleRate = 0
    private var channels = 0
    private var lastTimeUs = Long.MIN_VALUE

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        super.configure(audioSinkConfig)
        encoding = audioSinkConfig.format.pcmEncoding
        sampleRate = audioSinkConfig.format.sampleRate
        channels = audioSinkConfig.format.channelCount
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // El mismo pedazo se ofrece varias veces hasta que entra: se mide una sola.
        if (presentationTimeUs != lastTimeUs) {
            lastTimeUs = presentationTimeUs
            AudioLevels.feed(buffer, presentationTimeUs, encoding, sampleRate, channels)
        }
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val position = super.getCurrentPositionUs(sourceEnded)
        if (position != AudioSink.CURRENT_POSITION_NOT_SET) AudioLevels.setPosition(position, playbackParameters.speed)
        return position
    }

    override fun flush() {
        super.flush()
        lastTimeUs = Long.MIN_VALUE
        AudioLevels.clear()
    }
}
