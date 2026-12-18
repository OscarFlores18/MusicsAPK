package app.lento.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/** Una vuelta cada 9 segundos con la tasa al 100%. */
private const val DEGREES_PER_SECOND = 40f
private val Wax = Color(0xFF121014)

/**
 * Disco con la tapa del álbum impresa en toda la cara, como los "picture disc".
 * Gira tranquilo y en proporción a la tasa: al 50% da la mitad de las vueltas.
 */
@Composable
fun Vinyl(art: Art?, playing: Boolean, speed: Float, modifier: Modifier = Modifier) {
    var angle by remember { mutableFloatStateOf(0f) }
    // Arranca y frena de a poco, como una bandeja de verdad.
    val spin = animateFloatAsState(if (playing) 1f else 0f, tween(1000), label = "giro")
    val arm by animateFloatAsState(if (playing) 0f else -24f, tween(700), label = "brazo")
    val turning = animateFloatAsState(speed, tween(900), label = "velocidad")
    LaunchedEffect(Unit) {
        snapshotFlow { spin.value > 0f }.distinctUntilChanged().collectLatest { moving ->
            if (!moving) return@collectLatest
            var last = withFrameNanos { it }
            while (true) withFrameNanos { now ->
                angle = (angle + (now - last) / 1e9f * DEGREES_PER_SECOND * turning.value * spin.value) % 360f
                last = now
            }
        }
    }

    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = angle }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Wax, size.minDimension / 2)
            }
            val image = art?.image
            if (image != null) {
                // Queda un borde fino de vinilo negro alrededor de la foto.
                Image(image, null, Modifier.fillMaxSize(0.965f).clip(CircleShape), contentScale = ContentScale.Crop)
            }
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2
                drawCircle(Color.White.copy(alpha = 0.14f), r * 0.992f, style = Stroke(r * 0.008f))
                // Sobre la foto los surcos son sombras suaves, para que se siga viendo la cara.
                val groove = if (image != null) Color.Black else Color.White
                val strong = if (image != null) 0.2f else 0.11f
                for (i in 0..13) {
                    val alpha = if (i % 4 == 0) strong else strong / 2
                    drawCircle(groove.copy(alpha = alpha), r * (0.53f + i * 0.032f), style = Stroke(r * 0.005f))
                }
            }
            if (image == null) {
                Canvas(Modifier.fillMaxSize(0.46f).clip(CircleShape)) {
                    val color = art?.accent ?: Muted
                    drawRect(Brush.linearGradient(listOf(color, art?.backdrop ?: Raised)))
                    drawCircle(Color.Black.copy(alpha = 0.18f), size.minDimension * 0.36f, style = Stroke(size.minDimension * 0.012f))
                }
            }
        }
        // El brillo y el brazo no giran con el disco.
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            val shine = Color.White.copy(alpha = 0.11f)
            val clear = Color.Transparent
            drawCircle(
                Brush.sweepGradient(
                    0f to clear, 0.06f to clear, 0.125f to shine, 0.19f to clear,
                    0.56f to clear, 0.625f to shine, 0.69f to clear, 1f to clear,
                ),
                r,
            )
            drawCircle(Color.Black.copy(alpha = 0.35f), r * 0.062f)
            drawCircle(Ink, r * 0.035f)

            val pivot = Offset(size.width * 0.93f, size.height * 0.07f)
            rotate(arm, pivot) {
                val elbow = Offset(size.width * 0.90f, size.height * 0.52f)
                val tip = Offset(size.width * 0.775f, size.height * 0.68f)
                val metal = Color(0xFFD9D4D6)
                drawLine(metal, pivot, elbow, r * 0.026f, StrokeCap.Round)
                drawLine(metal, elbow, tip, r * 0.026f, StrokeCap.Round)
                drawLine(Color(0xFF3A353D), tip + (elbow - tip) * 0.28f, tip, r * 0.075f, StrokeCap.Round)
            }
            drawCircle(Color(0xFF3A353D), r * 0.1f, pivot)
            drawCircle(Color(0xFFD9D4D6), r * 0.05f, pivot)
        }
    }
}
