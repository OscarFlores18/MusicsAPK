package app.lento

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/**
 * Forma de onda de una canción: el volumen de cada centésima de segundo, de 0 a 255 (255 es lo más fuerte
 * de esa canción). Se usa el volumen promedio y no los picos: en la música actual los picos casi siempre
 * están al máximo y la onda saldría pareja.
 * Se calcula una vez leyendo el archivo entero y queda guardada.
 */
object Waveforms {
    const val PER_SECOND = 100

    private fun fileOf(context: Context, song: Song) =
        File(File(context.filesDir, "ondas").apply { mkdirs() }, "${song.uri.lastPathSegment}_${song.fileTitle.hashCode()}.v2")

    suspend fun load(context: Context, song: Song): ByteArray? = withContext(Dispatchers.Default) {
        val file = fileOf(context, song)
        if (file.exists()) return@withContext runCatching { file.readBytes() }.getOrNull()
        val peaks = runCatching { decode(context, song) }.getOrNull() ?: return@withContext null
        runCatching { file.writeBytes(peaks) }
        peaks
    }

    fun delete(context: Context, song: Song) {
        fileOf(context, song).delete()
    }

    private suspend fun decode(context: Context, song: Song): ByteArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, song.uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            decoder.configure(format, null, null, 0)
            decoder.start()

            val durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else song.durationMs
            val slots = (durationMs * PER_SECOND / 1000).toInt().coerceAtLeast(1) + PER_SECOND
            val energy = DoubleArray(slots)
            val counts = IntArray(slots)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var float = false
            var frame = 0L
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var last = -1
            while (true) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val i = decoder.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(i)!!, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = decoder.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val out = decoder.outputFormat
                    rate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = out.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        out.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    val buffer = decoder.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val bytes = if (float) 4 else 2
                    while (buffer.remaining() >= bytes * channels) {
                        var sum = 0f
                        for (c in 0 until channels) sum += if (float) buffer.getFloat() else buffer.getShort() / 32768f
                        val v = sum / channels
                        val slot = (frame * PER_SECOND / rate).toInt()
                        if (slot < slots) {
                            energy[slot] += (v * v).toDouble()
                            counts[slot]++
                            last = maxOf(last, slot)
                        }
                        frame++
                    }
                    decoder.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            if (last < 0) return null
            val rms = DoubleArray(last + 1) { if (counts[it] == 0) 0.0 else sqrt(energy[it] / counts[it]) }
            val loudest = rms.max().takeIf { it > 0 } ?: return ByteArray(last + 1)
            return ByteArray(last + 1) { (rms[it] / loudest * 255).toInt().coerceIn(0, 255).toByte() }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }
}
