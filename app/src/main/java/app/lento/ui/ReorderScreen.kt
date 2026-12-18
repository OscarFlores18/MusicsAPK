package app.lento.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.lento.Song

/** Cambiar el orden arrastrando cada canción desde las rayitas de la derecha. */
@Composable
fun ReorderScreen(
    title: String,
    songs: List<Song>,
    onDone: (List<String>) -> Unit,
    onClose: () -> Unit,
    /** La que está sonando: se marca y la lista arranca ahí. */
    current: String? = null,
    accent: Color = Apricot,
) {
    val order = remember { songs.toMutableStateList() }
    val list = rememberLazyListState((songs.indexOfFirst { it.id == current } - 1).coerceAtLeast(0))
    var dragging by remember { mutableStateOf<String?>(null) }
    // Cuánto está corrida la canción que se arrastra respecto de su lugar en la lista.
    var offset by remember { mutableFloatStateOf(0f) }
    val edge = with(LocalDensity.current) { 72.dp.toPx() }
    BackHandler(onBack = onClose)

    fun dragged(): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.find { it.key == dragging }

    fun swapIfNeeded() {
        val item = dragged() ?: return
        // Si la lista todavía no se redibujó después del último cambio, se espera.
        if (order.getOrNull(item.index)?.id != dragging) return
        val middle = item.offset + offset + item.size / 2f
        val target = list.layoutInfo.visibleItemsInfo
            .find { it.key != dragging && middle >= it.offset && middle < it.offset + it.size } ?: return
        // Sin esto, al mover la primera visible la lista se desplaza siguiéndola.
        if (minOf(item.index, target.index) == list.firstVisibleItemIndex) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        order.add(target.index, order.removeAt(item.index))
        offset += item.offset - target.offset
    }

    LaunchedEffect(dragging) {
        if (dragging == null) return@LaunchedEffect
        // Cerca de los bordes la lista se mueve sola.
        while (true) {
            withFrameNanos { }
            val item = dragged() ?: continue
            val top = item.offset + offset
            val above = list.layoutInfo.viewportStartOffset + edge - top
            val below = top + item.size - (list.layoutInfo.viewportEndOffset - edge)
            val amount = if (above > 0) -above else if (below > 0) below else continue
            offset += list.scrollBy((amount * 0.15f).coerceIn(-28f, 28f))
            swapIfNeeded()
        }
    }

    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { }.statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Cancelar", tint = Paper) }
            Column(Modifier.weight(1f)) {
                Text("Cambiar orden", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(title, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Button(onClick = { onDone(order.map { it.id }) }) { Text("Listo") }
        }
        Text(
            "Arrastrá desde las rayitas para mover cada canción.",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 14.sp, color = Muted,
        )
        LazyColumn(Modifier.weight(1f), state = list) {
            items(order, key = { it.id }) { song ->
                val held = dragging == song.id
                fun move(by: Int): Boolean {
                    val from = order.indexOfFirst { it.id == song.id }
                    if (from + by !in order.indices) return false
                    order.add(from + by, order.removeAt(from))
                    return true
                }
                Row(
                    Modifier
                        .then(
                            if (held) Modifier.zIndex(1f).graphicsLayer { translationY = offset }.background(Raised)
                            else Modifier.animateItem(),
                        )
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {
                            customActions = listOf(
                                CustomAccessibilityAction("Subir") { move(-1) },
                                CustomAccessibilityAction("Bajar") { move(1) },
                            )
                        }
                        .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(song, rememberArt(song, 160), Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(
                            song.title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (song.id == current) accent else Paper,
                        )
                        Text(song.artist, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        Modifier.size(56.dp).pointerInput(song.id) {
                            detectDragGestures(
                                onDragStart = {
                                    dragging = song.id
                                    offset = 0f
                                },
                                onDragEnd = { dragging = null },
                                onDragCancel = { dragging = null },
                            ) { change, amount ->
                                change.consume()
                                offset += amount.y
                                swapIfNeeded()
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.DragHandle, "Mover ${song.title}", tint = if (held) Apricot else Muted) }
                }
            }
        }
    }
}
