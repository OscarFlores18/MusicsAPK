package app.lento.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lento.PlayerViewModel
import app.lento.Song
import app.lento.Waveforms
import kotlin.math.abs

private val ZOOMS = listOf(1, 2, 4, 8)

/**
 * La onda de la canción, para ver dónde está cada parte y repetir un pedazo (A-B), como en Music Speed
 * Changer. Lo ya escuchado se pinta fuerte. Tocar o arrastrar la onda lleva a ese momento.
 */
@Composable
fun LoopPanel(vm: PlayerViewModel, song: Song, accent: Color, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val peaks by produceState<ByteArray?>(null, song.id, song.fileTitle) { value = vm.waveform(song) }
    var zoom by remember(song.id) { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(vm.position) }
    var dragging by remember { mutableStateOf<Long?>(null) }
    val total = song.durationMs.coerceAtLeast(1)

    // La línea avanza en cada cuadro, sin saltos.
    LaunchedEffect(vm.isPlaying, vm.seekCount, song.id) {
        position = vm.position
        while (vm.isPlaying) withFrameNanos { position = vm.position }
    }

    Column(
        modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Loop", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(14.dp))
            Marker("A", vm.loopA != null, accent) { vm.setLoopA() }
            Spacer(Modifier.width(10.dp))
            Marker("B", vm.loopB != null, accent) { vm.setLoopB() }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { zoom = (zoom + 1) % ZOOMS.size }) {
                Icon(
                    if (zoom == ZOOMS.lastIndex) Icons.Rounded.ZoomOut else Icons.Rounded.ZoomIn,
                    if (zoom == ZOOMS.lastIndex) "Ver la canción entera" else "Acercar la onda",
                    tint = if (zoom > 0) accent else Paper,
                )
            }
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Cerrar loop", tint = Paper) }
        }

        Wave(
            peaks, total, dragging ?: position, vm.loopA, vm.loopB, ZOOMS[zoom], accent,
            onDrag = { dragging = it },
            onSeek = {
                dragging = null
                vm.seekTo(it)
                position = it
            },
            modifier = Modifier.fillMaxWidth().padding(end = 8.dp, top = 4.dp).height(96.dp),
        )

        Row(Modifier.padding(top = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val a = vm.loopA
            val b = vm.loopB
            Text(
                when {
                    a != null && b != null -> "Repitiendo de ${formatTime(a)} a ${formatTime(b)}"
                    a != null -> "Desde ${formatTime(a)}. Tocá B donde termina la parte"
                    peaks == null -> "Dibujando la onda…"
                    else -> "Tocá A donde empieza la parte y B donde termina"
                },
                Modifier.weight(1f), fontSize = 13.sp, color = if (b != null) accent else Paper.copy(alpha = 0.7f),
            )
            if (a != null) Text(
                "Quitar",
                Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = vm::clearLoop).padding(horizontal = 10.dp, vertical = 6.dp),
                color = accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun Marker(letter: String, set: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape)
            .background(if (set) accent else Color.White.copy(alpha = 0.12f))
            .clickable(role = Role.Button, onClickLabel = "Marcar $letter acá", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(letter, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (set) Ink else Paper) }
}

@Composable
private fun Wave(
    peaks: ByteArray?,
    total: Long,
    position: Long,
    loopA: Long?,
    loopB: Long?,
    zoom: Int,
    accent: Color,
    onDrag: (Long) -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier,
) {
    val span = total / zoom
    // Con zoom, la ventana sigue a la canción dejando la línea a un tercio.
    val start = if (zoom == 1) 0L else (position - span / 3).coerceIn(0, total - span)
    val currentStart by rememberUpdatedState(start)
    val currentSpan by rememberUpdatedState(span)
    val dragTo by rememberUpdatedState(onDrag)
    val seekTo by rememberUpdatedState(onSeek)

    Canvas(
        modifier
            .semantics { contentDescription = "Onda de la canción. Tocá para ir a esa parte" }
            .pointerInput(total) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    // La ventana queda quieta mientras se arrastra.
                    val from = currentStart
                    val width = currentSpan
                    fun fixed(x: Float) = (from + x / size.width * width).toLong().coerceIn(0, total)
                    var t = fixed(down.position.x)
                    dragTo(t)
                    drag(down.id) {
                        it.consume()
                        t = fixed(it.position.x)
                        dragTo(t)
                    }
                    seekTo(t)
                }
            },
    ) {
        val bar = 2.dp.toPx()
        val gap = 1.dp.toPx()
        val step = bar + gap
        val mid = size.height / 2
        fun x(t: Long) = (t - start).toFloat() / span * size.width

        if (loopA != null) {
            val from = x(loopA).coerceIn(0f, size.width)
            val to = x(loopB ?: (start + span)).coerceIn(0f, size.width)
            drawRect(accent.copy(alpha = 0.16f), Offset(from, 0f), Size(to - from, size.height))
        }

        val played = x(position)
        val count = (size.width / step).toInt()
        for (i in 0 until count) {
            val left = i * step
            val level = if (peaks == null) 0.06f else {
                // El pico más alto de lo que cae en esta rayita.
                val t0 = start + (left / size.width * span).toLong()
                val t1 = start + ((left + step) / size.width * span).toLong()
                val s0 = (t0 * Waveforms.PER_SECOND / 1000).toInt()
                val s1 = maxOf(s0 + 1, (t1 * Waveforms.PER_SECOND / 1000).toInt())
                var p = 0
                for (s in s0 until minOf(s1, peaks.size)) p = maxOf(p, peaks[s].toInt() and 0xFF)
                p / 255f
            }
            val h = maxOf(bar, size.height * 0.96f * level)
            val color = if (left + bar / 2 < played) accent else accent.copy(alpha = 0.38f)
            drawRect(color, Offset(left, mid - h / 2), Size(bar, h))
        }

        listOfNotNull(loopA, loopB).forEach { t ->
            val lx = x(t)
            if (lx in 0f..size.width) drawRect(Paper, Offset(lx - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
        }
        if (played in 0f..size.width) {
            drawRect(Paper, Offset(played - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
            drawCircle(Paper, 4.dp.toPx(), Offset(played, 3.dp.toPx()))
        }
        // Cerca del borde no se ve qué tan larga es la canción: una marca chiquita lo indica.
        if (abs(span - total) > 1 && start + span < total) {
            drawRect(Paper.copy(alpha = 0.3f), Offset(size.width - 1.dp.toPx(), mid - 6.dp.toPx()), Size(1.dp.toPx(), 12.dp.toPx()))
        }
    }
}
