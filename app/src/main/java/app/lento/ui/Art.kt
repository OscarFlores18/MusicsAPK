package app.lento.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import app.lento.Covers
import app.lento.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.absoluteValue

/** Tapa de una canción y los colores que salen de ella. [image] es null si no tiene tapa. */
@Immutable
data class Art(val songId: String, val image: ImageBitmap?, val backdrop: Color, val accent: Color)

private val cache = object : LruCache<String, Art>(48 * 1024) {
    override fun sizeOf(key: String, value: Art) =
        value.image?.let { it.width * it.height * 4 / 1024 + 1 } ?: 1
}

private fun hueOf(song: Song): Float = ((song.fileTitle + song.fileArtist).hashCode() % 360).absoluteValue.toFloat()

private fun artFrom(song: Song, image: ImageBitmap?, hue: Float, saturation: Float) = Art(
    songId = song.id,
    image = image,
    backdrop = Color.hsl(hue, (saturation * 0.8f).coerceAtMost(0.5f), 0.24f),
    // Siempre claro, para que se lea sobre el fondo oscuro sin importar la tapa.
    accent = Color.hsl(hue, saturation.coerceAtMost(0.9f), 0.74f),
)

private fun load(context: Context, song: Song, px: Int): Art {
    val bitmap = runCatching {
        val saved = Covers.load(song)
        if (saved != null) ThumbnailUtils.extractThumbnail(saved, minOf(px, saved.width), minOf(px, saved.height))
        else context.contentResolver.loadThumbnail(song.uri, Size(px, px), null).copy(Bitmap.Config.ARGB_8888, false)
    }.getOrNull() ?: return artFrom(song, null, hueOf(song), 0.55f)
    val palette = Palette.from(bitmap).generate()
    val swatch = palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.mutedSwatch ?: palette.dominantSwatch
    val hsl = FloatArray(3)
    if (swatch != null) ColorUtils.colorToHSL(swatch.rgb, hsl)
    // Un tono casi blanco o casi negro puede tener saturación alta sin verse de color:
    // se limita por el color que realmente se percibe, así una tapa gris da un fondo gris.
    val chroma = hsl[1] * (1f - (2f * hsl[2] - 1f).absoluteValue)
    return artFrom(song, bitmap.asImageBitmap(), hsl[0], minOf(hsl[1], chroma * 1.3f))
}

@Composable
fun rememberArt(song: Song?, px: Int): Art? {
    val context = LocalContext.current
    val version = song?.let { Covers.versionOf(it.id) }
    val art by produceState(song?.let { cache["${it.id} $px $version"] }, song?.id, px, version) {
        if (song == null) return@produceState
        val key = "${song.id} $px $version"
        value = cache[key] ?: withContext(Dispatchers.IO) { load(context, song, px) }.also { cache.put(key, it) }
    }
    return art
}

/** Muestra la tapa, o un vinilo de color propio si la canción no trae una. */
@Composable
fun Cover(song: Song, art: Art?, modifier: Modifier = Modifier) {
    // Mientras carga (o si todavía llega la tapa anterior) queda un fondo liso.
    if (art == null || art.songId != song.id) {
        Box(modifier.background(Color.White.copy(alpha = 0.08f)))
        return
    }
    if (art.image != null) {
        Image(art.image, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
        return
    }
    val hue = hueOf(song)
    Canvas(modifier) {
        drawRect(
            Brush.linearGradient(
                listOf(Color.hsl(hue, 0.5f, 0.5f), Color.hsl((hue + 40) % 360, 0.55f, 0.22f)),
                Offset.Zero, Offset(size.width, size.height),
            ),
        )
        val r = size.minDimension
        drawCircle(Color(0xFF131016), r * 0.36f)
        for (i in 1..4) {
            drawCircle(Color.White.copy(alpha = 0.07f), r * (0.16f + i * 0.04f), style = Stroke(r * 0.006f))
        }
        drawCircle(Color.hsl(hue, 0.6f, 0.7f), r * 0.12f)
        drawCircle(Color(0xFF131016), r * 0.02f)
    }
}
