package app.lento

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.roundToInt

/** [curve] son los decibeles en cada frecuencia de [CURVE_HZ]. */
data class EqPreset(val name: String, val curve: List<Float>)

private val CURVE_HZ = listOf(60f, 230f, 910f, 3600f, 14000f)

val EQ_PRESETS = listOf(
    EqPreset("Plano", listOf(0f, 0f, 0f, 0f, 0f)),
    EqPreset("Graves", listOf(7f, 4f, 0f, 0f, 0f)),
    EqPreset("Cálido", listOf(4f, 3f, 0f, -2f, -4f)),
    EqPreset("Voz", listOf(-3f, -1f, 3f, 4f, 1f)),
    EqPreset("Rock", listOf(5f, 2f, -2f, 2f, 5f)),
    EqPreset("Electrónica", listOf(6f, 3f, 0f, 2f, 5f)),
    EqPreset("Agudos", listOf(-1f, 0f, 0f, 4f, 7f)),
)

/** Frecuencia de cada banda, en Hz. */
val EQ_BANDS = listOf(60, 150, 400, 1000, 2500, 6000, 14000)

/**
 * Ecualizador propio de la app. Antes se usaba el del sistema, pero muchos celulares lo ignoran
 * (o lo pisan con su propio sonido) y no se notaba ningún cambio. Este trabaja sobre el sonido
 * mismo dentro del reproductor, así que se escucha igual en cualquier celular y con cualquier salida.
 */
object Effects {
    const val MAX_DB = 12f
    private const val BASS_DB = 9f
    private var prefs: SharedPreferences? = null

    val bands = EQ_BANDS
    var levels by mutableStateOf(EQ_BANDS.map { 0f })
        private set
    val maxDb = MAX_DB
    var enabled by mutableStateOf(false)
        private set

    /** De 0 a 1. */
    var bass by mutableFloatStateOf(0f)
        private set

    /** "Sonido HD": más cuerpo, agudos más claros y más amplitud, sin saturar. Va aparte del ecualizador. */
    var hd by mutableStateOf(false)
        private set

    /** Lo que lee el procesador de sonido desde su hilo. Se reemplaza entero en cada cambio. */
    @Volatile
    internal var settings = EqSettings(false, FloatArray(EQ_BANDS.size), 0f, false)
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.getSharedPreferences("ecualizador", 0).also { prefs = it }
        enabled = p.getBoolean("activo", false)
        bass = p.getFloat("graves", 0f)
        hd = p.getBoolean("hd", false)
        val saved = p.getString("niveles7", "").orEmpty().split(",").mapNotNull { it.toFloatOrNull() }
        if (saved.size == EQ_BANDS.size) levels = saved.map { it.coerceIn(-MAX_DB, MAX_DB) }
        apply()
    }

    fun turnHd(on: Boolean) {
        hd = on
        apply()
    }

    fun turn(on: Boolean) {
        enabled = on
        apply()
    }

    /** Mover cualquier control enciende el ecualizador: si no, parecería que no hace nada. */
    fun setLevel(band: Int, db: Float) {
        levels = levels.mapIndexed { i, old -> if (i == band) db.coerceIn(-MAX_DB, MAX_DB) else old }
        turn(true)
    }

    fun changeBass(value: Float) {
        bass = value.coerceIn(0f, 1f)
        turn(true)
    }

    fun use(preset: EqPreset) {
        levels = levelsOf(preset)
        if (preset == EQ_PRESETS.first()) bass = 0f
        turn(true)
    }

    fun isActive(preset: EqPreset): Boolean =
        enabled && levelsOf(preset).zip(levels).all { (a, b) -> abs(a - b) < 0.05f } &&
            (preset != EQ_PRESETS.first() || bass == 0f)

    /** Para mostrar en el botón: el nombre de la curva elegida, o null si está apagado o plano. */
    val summary: String?
        get() = when {
            !enabled -> null
            levels.all { abs(it) < 0.05f } && bass == 0f -> null
            else -> EQ_PRESETS.drop(1).find { isActive(it) }?.name ?: "A medida"
        }

    /** Cuánto se sube o baja en total en [hz], en decibeles, tal como suena. Sirve para el dibujo y las barras. */
    fun gainAt(hz: Float): Float {
        val s = settings
        if (!s.active) return 0f
        var db = s.preamp
        for (f in s.filters) db += f.gainDb(hz.toDouble(), 48000.0)
        return db
    }

    private fun levelsOf(preset: EqPreset) = EQ_BANDS.map { interpolate(preset.curve, it.toFloat()).coerceIn(-MAX_DB, MAX_DB) }

    private fun interpolate(curve: List<Float>, hz: Float): Float {
        if (hz <= CURVE_HZ.first()) return curve.first()
        if (hz >= CURVE_HZ.last()) return curve.last()
        val i = CURVE_HZ.indexOfLast { it <= hz }
        val t = ln(hz / CURVE_HZ[i]) / ln(CURVE_HZ[i + 1] / CURVE_HZ[i])
        return curve[i] + (curve[i + 1] - curve[i]) * t
    }

    private fun apply() {
        prefs?.edit {
            putBoolean("activo", enabled)
            putBoolean("hd", hd)
            putFloat("graves", bass)
            putString("niveles7", levels.joinToString(","))
        }
        settings = EqSettings(enabled, levels.toFloatArray(), bass * BASS_DB, hd)
    }
}

/** Un filtro de los de "Audio EQ Cookbook" (R. Bristow-Johnson). */
internal class Band(val kind: Int, val hz: Double, val db: Double, val q: Double) {
    fun coefficients(rate: Double): DoubleArray {
        val a = 10.0.pow(db / 40)
        val w = 2 * PI * hz.coerceAtMost(rate * 0.45) / rate
        val cw = cos(w)
        val alpha = sin(w) / (2 * q)
        val c = when (kind) {
            LOW_SHELF, HIGH_SHELF -> {
                val sign = if (kind == LOW_SHELF) 1 else -1
                val s = 2 * sqrt(a) * alpha
                doubleArrayOf(
                    a * ((a + 1) - sign * (a - 1) * cw + s),
                    sign * 2 * a * ((a - 1) - sign * (a + 1) * cw),
                    a * ((a + 1) - sign * (a - 1) * cw - s),
                    (a + 1) + sign * (a - 1) * cw + s,
                    -sign * 2 * ((a - 1) + sign * (a + 1) * cw),
                    (a + 1) + sign * (a - 1) * cw - s,
                )
            }
            else -> doubleArrayOf(1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a)
        }
        return doubleArrayOf(c[0] / c[3], c[1] / c[3], c[2] / c[3], c[4] / c[3], c[5] / c[3])
    }

    /** Respuesta del filtro en [f]. */
    fun gainDb(f: Double, rate: Double): Float {
        if (db == 0.0) return 0f
        val (b0, b1, b2, a1, a2) = coefficients(rate).let { listOf(it[0], it[1], it[2], it[3], it[4]) }
        val w = 2 * PI * f / rate
        fun mag2(c0: Double, c1: Double, c2: Double): Double {
            val re = c0 + c1 * cos(w) + c2 * cos(2 * w)
            val im = -c1 * sin(w) - c2 * sin(2 * w)
            return re * re + im * im
        }
        return (10 * kotlin.math.log10(mag2(b0, b1, b2) / mag2(1.0, a1, a2))).toFloat()
    }

    companion object {
        const val PEAK = 0
        const val LOW_SHELF = 1
        const val HIGH_SHELF = 2
    }
}

internal class EqSettings(val enabled: Boolean, levels: FloatArray, bassDb: Float, val hd: Boolean) {
    /** Si hay que tocar el sonido; si no, pasa tal cual. */
    val active = enabled || hd

    /** Cuánto se abre el estéreo: 1 es igual que el original. */
    val width = if (hd) 1.22 else 1.0

    val filters: List<Band> = buildList {
        if (hd) {
            add(Band(Band.LOW_SHELF, 110.0, 3.0, 0.7)) // cuerpo
            add(Band(Band.PEAK, 350.0, -1.2, 0.9)) // menos "barro"
            add(Band(Band.PEAK, 3200.0, 1.0, 1.0)) // voces al frente
            add(Band(Band.HIGH_SHELF, 9000.0, 3.0, 0.7)) // aire
        }
        if (enabled) levels.forEachIndexed { i, db ->
            val kind = when (i) {
                0 -> Band.LOW_SHELF
                levels.lastIndex -> Band.HIGH_SHELF
                else -> Band.PEAK
            }
            // Los estantes de las puntas arrancan un poco hacia adentro, para que la banda entera suba o baje.
            val hz = EQ_BANDS[i] * when (kind) { Band.LOW_SHELF -> 1.7; Band.HIGH_SHELF -> 0.6; else -> 1.0 }
            if (db != 0f) add(Band(kind, hz, db.toDouble(), if (kind == Band.PEAK) 1.1 else 0.8))
        }
        if (enabled && bassDb > 0f) add(Band(Band.LOW_SHELF, 90.0, bassDb.toDouble(), 0.7))
    }

    /** Si algo sube, se baja todo un poco para que no sature. */
    val preamp: Float = run {
        val peak = (0..120).maxOf { i ->
            val hz = 20.0 * 1000.0.pow(i / 120.0)
            filters.sumOf { it.gainDb(hz, 48000.0).toDouble() }
        }
        // Con Sonido HD se baja menos y el limitador se encarga de los picos: así no pierde volumen.
        -(peak.coerceAtLeast(0.0) * if (hd) 0.4 else 0.75).toFloat()
    }
}

/** Aplica [Effects] al sonido. Siempre está en la cadena; apagado deja pasar todo igual. */
@OptIn(UnstableApi::class)
class EqualizerProcessor : BaseAudioProcessor() {
    private var current: EqSettings? = null
    private var coefficients = emptyArray<DoubleArray>()

    /** Dos muestras anteriores de entrada y salida, por filtro y canal. */
    private var memory = DoubleArray(0)
    private var gain = 1.0

    /** Cuánto está bajando el limitador ahora (1 = nada). */
    private var limit = 1.0
    private var release = 0.0
    private var noise = 0x2545F491

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        current = null
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        memory.fill(0.0)
        limit = 1.0
    }

    /** Ruido muy suave (menos de un escalón de 16 bits) para que los sonidos que se apagan no se "escalonen". */
    private fun dither(): Double {
        noise = noise xor (noise shl 13)
        noise = noise xor (noise ushr 17)
        noise = noise xor (noise shl 5)
        val a = (noise and 0xFFFF) / 65536.0
        noise = noise xor (noise shl 13)
        noise = noise xor (noise ushr 17)
        noise = noise xor (noise shl 5)
        return a - (noise and 0xFFFF) / 65536.0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val settings = Effects.settings
        val out = replaceOutputBuffer(bytes)
        if (!settings.active || settings.filters.isEmpty()) {
            out.put(inputBuffer).flip()
            return
        }
        val channels = inputAudioFormat.channelCount
        if (settings !== current) {
            val rate = inputAudioFormat.sampleRate.toDouble()
            coefficients = settings.filters.map { it.coefficients(rate) }.toTypedArray()
            // Los filtros nuevos siguen desde el sonido de antes: así no hay chasquidos al mover una barra.
            if (memory.size != coefficients.size * channels * 4) memory = DoubleArray(coefficients.size * channels * 4)
            gain = 10.0.pow(settings.preamp / 20.0)
            release = 1.0 / (0.15 * rate) // vuelve al volumen normal en unos 150 ms
            current = settings
        }
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val frames = bytes / (2 * channels)
        val frame = DoubleArray(channels)
        val width = if (channels == 2) settings.width else 1.0
        for (f in 0 until frames) {
            for (ch in 0 until channels) frame[ch] = filter(input.getShort() / 32768.0 * gain, ch, channels)
            if (width != 1.0) {
                val mid = (frame[0] + frame[1]) / 2
                val side = (frame[0] - frame[1]) / 2 * width
                frame[0] = mid + side
                frame[1] = mid - side
            }
            // Limitador: si algo se pasaría del máximo, baja el volumen justo lo necesario y lo devuelve de a poco.
            var peak = 0.0
            for (v in frame) peak = maxOf(peak, abs(v))
            limit = minOf(1.0, limit + release)
            if (peak * limit > CEILING) limit = CEILING / peak
            for (v in frame) out.putShort((v * limit * 32767 + dither()).roundToInt().coerceIn(-32768, 32767).toShort())
        }
        out.flip()
    }

    private fun filter(sample: Double, ch: Int, channels: Int): Double {
            var x = sample
            for (k in coefficients.indices) {
                val c = coefficients[k]
                val m = (k * channels + ch) * 4
                val y = c[0] * x + c[1] * memory[m] + c[2] * memory[m + 1] - c[3] * memory[m + 2] - c[4] * memory[m + 3]
                memory[m + 1] = memory[m]
                memory[m] = x
                memory[m + 3] = memory[m + 2]
                memory[m + 2] = y
                x = y
            }
            return x
    }

    private companion object {
        const val CEILING = 0.97
    }
}
