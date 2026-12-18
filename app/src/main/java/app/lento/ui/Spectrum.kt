package app.lento.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import app.lento.AudioLevels
import kotlin.math.exp

/** Barras que se mueven con lo que suena: los graves a la izquierda y los agudos a la derecha. */
@Composable
fun Spectrum(playing: Boolean, color: Color, modifier: Modifier = Modifier) {
    val heights = remember { FloatArray(AudioLevels.BARS) }
    val target = remember { FloatArray(AudioLevels.BARS) }
    var frame by remember { mutableLongStateOf(0L) }

    LifecycleStartEffect(Unit) {
        AudioLevels.watching = true
        onStopOrDispose { AudioLevels.watching = false }
    }
    LaunchedEffect(playing) {
        var last = withFrameNanos { it }
        // En pausa sigue solo hasta que bajan todas.
        while (playing || heights.any { it > 0.005f }) withFrameNanos { now ->
            val seconds = (now - last) / 1e9f
            last = now
            if (playing) AudioLevels.read(target) else target.fill(0f)
            for (i in heights.indices) {
                // Suben de golpe y bajan con suavidad, como las de un equipo de música.
                val pace = if (target[i] > heights[i]) 28f else 7f
                heights[i] += (target[i] - heights[i]) * (1 - exp(-pace * seconds))
            }
            frame = now
        }
    }

    Canvas(modifier) {
        frame // redibuja con cada cuadro
        val slot = size.width / heights.size
        val width = minOf(slot * 0.55f, 6.dp.toPx())
        heights.forEachIndexed { i, level ->
            val h = width + (size.height - width) * level
            drawRoundRect(
                color.copy(alpha = 0.45f + 0.55f * level),
                Offset(slot * i + (slot - width) / 2, (size.height - h) / 2),
                Size(width, h), CornerRadius(width / 2),
            )
        }
    }
}
