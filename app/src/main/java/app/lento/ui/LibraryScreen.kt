package app.lento.ui

import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lento.PlayerViewModel
import app.lento.Song
import app.lento.SongOrder
import app.lento.normalize

@Composable
fun LibraryScreen(
    vm: PlayerViewModel,
    currentArt: Art?,
    onOpenPlayer: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onMore: (Song) -> Unit,
    onDelete: (Song) -> Unit,
    onOpenYouTube: (String) -> Unit,
    onReorder: () -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    // La pestaña de ocultas desaparece cuando no queda ninguna.
    val pageCount = if (vm.hiddenSongs.isEmpty()) 3 else 4
    val pager = rememberPagerState(selectedTab.coerceAtMost(pageCount - 1)) { pageCount }
    val tab = pager.currentPage
    LaunchedEffect(tab) { selectedTab = tab }
    val scope = rememberCoroutineScope()
    val songs = vm.songs
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(songs, query) {
        val q = normalize(query.trim())
        if (q.isEmpty()) songs.orEmpty() else songs.orEmpty().filter { q in it.searchKey }
    }
    val focus = LocalFocusManager.current
    val glow by animateColorAsState(currentArt?.backdrop ?: Color(0xFF3B2438), tween(700), label = "brillo")
    val accent by animateColorAsState(currentArt?.accent ?: Apricot, tween(700), label = "acento")

    Column(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Brush.verticalGradient(listOf(glow, Color.Transparent), endY = size.height * 0.38f)) }
            .statusBarsPadding(),
    ) {
        vm.update?.let { UpdateBanner(it, accent, onSkip = vm::skipUpdate) }
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 20.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Tu música", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                if (songs != null) {
                    Text(songCount(songs.size), fontSize = 14.sp, color = Paper.copy(alpha = 0.7f))
                }
            }
            if (tab == 0 && songs.orEmpty().size > 1) OrderMenu(vm, accent, onReorder)
            if (tab == 0 && shown.isNotEmpty()) {
                Box(
                    Modifier.size(54.dp).clip(CircleShape).background(accent)
                        .clickable(role = Role.Button) { focus.clearFocus(); vm.playShuffled(shown) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Shuffle, "Reproducir en aleatorio", tint = Ink) }
            }
        }

        Row(
            Modifier.padding(bottom = 12.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val go = { page: Int -> focus.clearFocus(); scope.launch { pager.animateScrollToPage(page) }; Unit }
            Chip("Canciones", tab == 0, accent) { go(0) }
            Chip("Playlists", tab == 1, accent) { go(1) }
            Chip("YouTube", tab == 2, accent) { go(2) }
            if (vm.hiddenSongs.isNotEmpty()) {
                Chip("Ocultas (${vm.hiddenSongs.size})", tab == 3, accent) { go(3) }
            }
        }

        // Deslizar a los costados cambia de apartado, como en Spotify.
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { it }) { page ->
            when (page) {
                1 -> PlaylistList(vm, accent, onOpenPlaylist, Modifier.fillMaxSize())
                2 -> YouTubeTab(vm, accent, onOpenYouTube, Modifier.fillMaxSize())
                3 -> HiddenList(vm, accent, onDelete, Modifier.fillMaxSize())
                else -> Column(Modifier.fillMaxSize()) {
                    SearchField(query, accent, onChange = { query = it }, Modifier.padding(horizontal = 16.dp))
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when {
                            songs == null -> Unit
                            songs.isEmpty() -> Message(
                                "Todavía no hay canciones",
                                "Bajá o copiá música a tu celular y va a aparecer acá sola.",
                            )
                            shown.isEmpty() -> Message("Sin resultados", "No hay ninguna canción o artista con “${query.trim()}”.")
                            else -> LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
                                itemsIndexed(shown, key = { _, s -> s.id }) { index, song ->
                                    SongRow(
                                        song, song.id == vm.currentId, vm.isPlaying, accent,
                                        onMore = { focus.clearFocus(); onMore(song) },
                                    ) {
                                        focus.clearFocus()
                                        if (song.id == vm.currentId) onOpenPlayer() else vm.play(shown, index)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "Hay una versión nueva": el botón abre la descarga del APK; Android pide confirmar la instalación. */
@Composable
private fun UpdateBanner(update: app.lento.Update, accent: Color, onSkip: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.18f)).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Hay una versión nueva", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = accent)
            Text("Musics ${update.version}", fontSize = 13.sp, color = Muted)
        }
        androidx.compose.material3.TextButton(onClick = onSkip) { Text("Ahora no", color = Muted) }
        androidx.compose.material3.TextButton(onClick = {
            runCatching {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(update.url)))
            }
        }) { Text("Bajar", color = accent, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun OrderMenu(vm: PlayerViewModel, accent: Color, onReorder: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(end = 8.dp)) {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Cambiar orden", tint = Paper) }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = Raised) {
            SongOrder.entries.forEach { option ->
                val on = option == vm.order
                DropdownMenuItem(
                    { Text(option.label, color = if (on) accent else Paper) },
                    onClick = {
                        open = false
                        vm.sortBy(option)
                        if (option == SongOrder.CUSTOM) onReorder()
                    },
                    trailingIcon = { if (on) Icon(Icons.Rounded.Check, "Elegido", tint = accent) },
                )
            }
        }
    }
}

fun songCount(n: Int) = if (n == 1) "1 canción" else "$n canciones"

@Composable
fun Chip(text: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) accent else Color.White.copy(alpha = 0.1f), label = "chip")
    Text(
        text,
        Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (selected) Ink else Paper,
    )
}

@Composable
fun SearchField(
    query: String,
    accent: Color,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "Buscar canción o artista",
    onSearch: (() -> Unit)? = null,
) {
    BasicTextField(
        query, onChange, modifier.fillMaxWidth(),
        singleLine = true,
        textStyle = TextStyle(color = Paper, fontSize = 16.sp),
        cursorBrush = SolidColor(accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() ?: defaultKeyboardAction(ImeAction.Done) }),
        decorationBox = { field ->
            Row(
                Modifier.height(48.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.1f))
                    .padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = Paper.copy(alpha = 0.7f))
                Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    if (query.isEmpty()) {
                        Text(hint, fontSize = 16.sp, color = Paper.copy(alpha = 0.65f))
                    }
                    field()
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, "Borrar búsqueda", tint = Paper) }
                }
            }
        },
    )
}

@Composable
fun SongRow(
    song: Song,
    isCurrent: Boolean,
    isPlaying: Boolean,
    accent: Color,
    onMore: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(song, rememberArt(song, 160), Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                song.title, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                color = if (isCurrent) accent else Paper, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(song.artist, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (isCurrent) PlayingBars(isPlaying, accent)
        else Text(formatTime(song.durationMs), fontSize = 13.sp, color = Muted)
        IconButton(onClick = onMore) { Icon(Icons.Rounded.MoreVert, "Opciones de ${song.title}", tint = Muted) }
    }
}

@Composable
private fun PlayingBars(moving: Boolean, color: Color) {
    val heights = if (moving) {
        val t = rememberInfiniteTransition(label = "barras")
        listOf(420, 560, 360).map { ms ->
            t.animateFloat(
                0.25f, 1f,
                infiniteRepeatable(tween(ms, easing = LinearEasing), RepeatMode.Reverse), label = "barra",
            )
        }
    } else {
        null
    }
    Canvas(Modifier.size(18.dp)) {
        val w = size.width / 5
        for (i in 0..2) {
            val h = size.height * (heights?.get(i)?.value ?: 0.3f)
            drawRoundRect(color, Offset(i * w * 2, size.height - h), Size(w, h), CornerRadius(w / 2))
        }
    }
}

@Composable
fun MiniPlayer(vm: PlayerViewModel, song: Song, art: Art?, accent: Color, onOpen: () -> Unit) {
    val bg by animateColorAsState(art?.backdrop ?: Raised, tween(700), label = "mini")
    val position = rememberPosition(vm)
    Column(
        Modifier
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(onClickLabel = "Abrir reproductor", onClick = onOpen),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(song, art, Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    song.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val changed = vm.speed != 1f || vm.semitones != 0f
                Text(
                    if (changed) "${formatPercent(vm.speed)}  ·  tono ${formatSemitones(vm.semitones)}" else song.artist,
                    fontSize = 13.sp, color = if (changed) accent else Paper.copy(alpha = 0.7f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = vm::previous) {
                Icon(Icons.Rounded.SkipPrevious, "Anterior", Modifier.size(30.dp), tint = Paper)
            }
            IconButton(onClick = vm::togglePlay) {
                Icon(
                    if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (vm.isPlaying) "Pausar" else "Reproducir",
                    Modifier.size(30.dp), tint = Paper,
                )
            }
            IconButton(onClick = vm::next) {
                Icon(Icons.Rounded.SkipNext, "Siguiente", Modifier.size(30.dp), tint = Paper)
            }
        }
        Canvas(Modifier.fillMaxWidth().height(2.dp)) {
            drawRect(Color.White.copy(alpha = 0.18f))
            val f = position.toFloat() / song.durationMs.coerceAtLeast(1)
            drawRect(accent, size = Size(size.width * f.coerceIn(0f, 1f), size.height))
        }
    }
}

@Composable
fun Message(title: String, body: String) {
    Column(
        Modifier.fillMaxSize().padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(body, Modifier.padding(top = 8.dp), fontSize = 15.sp, color = Muted, textAlign = TextAlign.Center)
    }
}

@Composable
fun PermissionScreen(onAllow: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF4A2C4F), Ink)))
            .systemBarsPadding()
            .padding(28.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Text("Tu música,\na tu ritmo", fontSize = 42.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold)
        Text(
            "Para mostrar tus canciones, Musics necesita permiso para leer la música de tu celular. Tu música no sale del teléfono: solo se usa internet para buscar letras, tapas y videos.",
            Modifier.padding(top = 16.dp, bottom = 28.dp),
            fontSize = 16.sp, lineHeight = 23.sp, color = Paper.copy(alpha = 0.8f),
        )
        Button(onClick = onAllow, Modifier.fillMaxWidth().height(54.dp)) {
            Text("Permitir acceso", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
