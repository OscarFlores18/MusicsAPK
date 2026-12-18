package app.lento.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lento.LyricLine
import app.lento.Lyrics
import app.lento.LyricsResult
import app.lento.LyricsState
import app.lento.PlayerViewModel
import app.lento.Song
import app.lento.lyricsQuery
import app.lento.toLrc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import app.lento.TranslationState
import androidx.compose.material.icons.rounded.Translate

enum class LyricsOverlay { Search, Edit, Sync }

private const val MAX_FILE_BYTES = 512 * 1024

/** Letra que avanza con la canción. Tocar una línea salta a esa parte. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsPanel(vm: PlayerViewModel, song: Song, accent: Color, modifier: Modifier, onOverlay: (LyricsOverlay) -> Unit) {
    val state = vm.lyrics
    val found = (state as? LyricsState.Found)?.lyrics
    LaunchedEffect(vm.translateLyrics, found?.text, song.id) { vm.translate(song, found) }
    var options by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        val bytes = input.readNBytesCompat(MAX_FILE_BYTES + 1)
                        require(bytes.size <= MAX_FILE_BYTES && 0.toByte() !in bytes)
                        bytes.decodeToString()
                    }
                }.getOrNull()
            }
            if (text.isNullOrBlank()) {
                Toast.makeText(context, "Ese archivo no tiene una letra", Toast.LENGTH_SHORT).show()
            } else {
                vm.setLyrics(song, Lyrics(text))
            }
        }
    }

    // La pantalla no se apaga mientras se lee la letra.
    val view = LocalView.current
    DisposableEffect(vm.isPlaying) {
        view.keepScreenOn = vm.isPlaying
        onDispose { view.keepScreenOn = false }
    }

    Box(modifier) {
        when (state) {
            LyricsState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = accent)
            is LyricsState.Found -> LyricsText(vm, state.lyrics, accent, (vm.translation as? TranslationState.Ready)?.lines)
            LyricsState.NotFound -> NoLyrics(
                "No encontré la letra", "Buscala con otro nombre o pegala vos.",
                "Buscar", { onOverlay(LyricsOverlay.Search) }, "Pegar letra", { onOverlay(LyricsOverlay.Edit) },
            )
            LyricsState.Offline -> NoLyrics(
                "No se pudo buscar la letra", "Fijate si tenés internet y probá de nuevo.",
                "Reintentar", { vm.loadLyrics(song) }, "Pegar letra", { onOverlay(LyricsOverlay.Edit) },
            )
        }
        if (state != LyricsState.Loading) Column(Modifier.align(Alignment.TopEnd)) {
            IconButton(onClick = { options = true }) {
                Icon(Icons.Rounded.MoreVert, "Opciones de la letra", tint = Paper)
            }
            if (state is LyricsState.Found) IconButton(onClick = vm::toggleTranslation) {
                Icon(
                    Icons.Rounded.Translate, if (vm.translateLyrics) "Ocultar traducción" else "Ver traducción",
                    tint = if (vm.translateLyrics) accent else Paper.copy(alpha = 0.7f),
                )
            }
        }
        TranslationNote(vm.translation, vm.translateLyrics && state is LyricsState.Found, accent, Modifier.align(Alignment.BottomCenter))
    }

    if (options) {
        val lyrics = (state as? LyricsState.Found)?.lyrics
        fun pick(action: () -> Unit) {
            options = false
            action()
        }
        ModalBottomSheet(
            onDismissRequest = { options = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Raised,
        ) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
                if (lyrics?.synced == true) OffsetRow(lyrics) { vm.setLyrics(song, it) }
                SheetItem(Icons.Rounded.Search, "Buscar otra letra") { pick { onOverlay(LyricsOverlay.Search) } }
                SheetItem(Icons.Rounded.Edit, if (lyrics == null) "Pegar letra" else "Pegar o editar letra") {
                    pick { onOverlay(LyricsOverlay.Edit) }
                }
                SheetItem(Icons.Rounded.FolderOpen, "Abrir archivo .lrc o .txt") { pick { openFile.launch(arrayOf("*/*")) } }
                if (lyrics != null) {
                    SheetItem(Icons.Rounded.TouchApp, "Sincronizar a mano") { pick { onOverlay(LyricsOverlay.Sync) } }
                    SheetItem(Icons.Rounded.Delete, "Quitar letra") { pick { vm.setLyrics(song, Lyrics("")) } }
                }
            }
        }
    }
}

/**
 * Cuántas letras de [line] ya se cantaron en [now]. Si la letra trae el tiempo de cada palabra se usa ese;
 * si no, se estima repartiendo la línea según su largo, a un ritmo de canto normal, y siempre de a palabras.
 */
private fun sungChars(line: LyricLine, next: LyricLine?, now: Long): Int {
    val start = line.timeMs ?: return 0
    val text = line.text
    line.words?.let { words ->
        val i = words.indexOfLast { it.second <= now }
        return if (i < 0) 0 else words.getOrNull(i + 1)?.first ?: text.length
    }
    val gap = (next?.timeMs ?: (start + 6000)) - start
    val duration = minOf(gap * 0.9, text.length * 70.0 + 400).coerceAtLeast(300.0)
    val chars = ((now - start) / duration * text.length).toInt()
    if (chars <= 0) return 0
    if (chars >= text.length) return text.length
    // Se completa la palabra que se está cantando.
    val end = text.indexOf(' ', chars)
    return if (end < 0) text.length else end
}

/** Qué pasa con la traducción, cuando no está lista. */
@Composable
private fun TranslationNote(state: TranslationState, on: Boolean, accent: Color, modifier: Modifier) {
    val text = when {
        !on -> null
        state is TranslationState.Working -> "Traduciendo…"
        state is TranslationState.Downloading -> "Bajando el traductor de ${state.language} (solo la primera vez)…"
        state is TranslationState.Same -> "La letra ya está en ${state.language}"
        state is TranslationState.Failed -> state.message
        else -> null
    } ?: return
    Row(
        modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(50)).background(Ink.copy(alpha = 0.85f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state is TranslationState.Working || state is TranslationState.Downloading) {
            CircularProgressIndicator(Modifier.size(14.dp), color = accent, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = 13.sp, color = Paper)
    }
}

/** InputStream.readNBytes recién existe en Android 13. */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

@Composable
private fun OffsetRow(lyrics: Lyrics, onChange: (Lyrics) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Ajustar tiempo", fontSize = 16.sp)
            val seconds = String.format(Locale.ROOT, "%.1f", kotlin.math.abs(lyrics.offsetMs) / 1000f)
            Text(
                when {
                    lyrics.offsetMs > 0 -> "La letra va $seconds s antes"
                    lyrics.offsetMs < 0 -> "La letra va $seconds s después"
                    else -> "Si la letra llega tarde, tocá +"
                },
                fontSize = 13.sp, color = Muted,
            )
        }
        IconButton(onClick = { onChange(lyrics.copy(offsetMs = lyrics.offsetMs - 500)) }) {
            Icon(Icons.Rounded.Remove, "Atrasar la letra", tint = Paper)
        }
        IconButton(onClick = { onChange(lyrics.copy(offsetMs = lyrics.offsetMs + 500)) }) {
            Icon(Icons.Rounded.Add, "Adelantar la letra", tint = Paper)
        }
    }
}

@Composable
private fun NoLyrics(title: String, body: String, main: String, onMain: () -> Unit, second: String, onSecond: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(
            body, Modifier.padding(top = 8.dp, bottom = 20.dp),
            fontSize = 15.sp, color = Paper.copy(alpha = 0.75f), textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onMain) { Text(main) }
            OutlinedButton(onClick = onSecond) { Text(second, color = Paper) }
        }
    }
}

@Composable
private fun LyricsText(vm: PlayerViewModel, lyrics: Lyrics, accent: Color, translated: List<String?>?) {
    val list = rememberLazyListState()
    var active by remember(lyrics.text) { mutableIntStateOf(-1) }
    // Hasta qué letra de la línea activa ya se cantó.
    var sung by remember(lyrics.text) { mutableIntStateOf(0) }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var following by remember(lyrics.text) { mutableStateOf(true) }

    if (lyrics.synced) {
        LaunchedEffect(lyrics, vm.isPlaying, vm.seekCount) {
            do {
                val now = vm.position + lyrics.offsetMs
                active = lyrics.indexAt(vm.position)
                sung = lyrics.lines.getOrNull(active)?.let { sungChars(it, lyrics.lines.getOrNull(active + 1), now) } ?: 0
                delay(50)
            } while (vm.isPlaying)
        }
        // Si el usuario mueve la letra, se espera un rato antes de volver a seguirla.
        LaunchedEffect(dragged) {
            if (dragged) {
                following = false
            } else if (!following) {
                delay(3500)
                following = true
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val lead = maxHeight * 0.32f
        LaunchedEffect(active, following) {
            // El relleno de arriba deja la línea activa cerca del centro.
            if (lyrics.synced && following) list.animateScrollToItem(active.coerceAtLeast(0))
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = if (lyrics.synced) PaddingValues(top = lead, bottom = maxHeight * 0.6f)
            else PaddingValues(top = 12.dp, bottom = 24.dp),
        ) {
            itemsIndexed(lyrics.lines) { i, line ->
                val color by animateColorAsState(
                    when {
                        !lyrics.synced -> Paper
                        i == active -> accent
                        i < active -> Paper.copy(alpha = 0.6f)
                        else -> Paper.copy(alpha = 0.45f)
                    },
                    tween(220), label = "línea",
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(
                            if (line.timeMs == null) Modifier
                            else Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Ir a esta parte") {
                                following = true
                                vm.seekTo((line.timeMs - lyrics.offsetMs).coerceAtLeast(0))
                            },
                        )
                        .padding(
                            start = 4.dp, end = 48.dp, // deja libre el botón de opciones
                            top = if (lyrics.synced) 8.dp else 3.dp, bottom = if (lyrics.synced) 8.dp else 3.dp,
                        ),
                ) {
                    val shown = if (lyrics.synced) line.text.ifEmpty { "♪" } else line.text
                    Text(
                        if (i == active && line.text.isNotEmpty()) {
                            // Palabra por palabra: lo ya cantado se pinta, el resto espera más apagado.
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = accent)) { append(shown.take(sung)) }
                                withStyle(SpanStyle(color = Paper.copy(alpha = 0.55f))) { append(shown.drop(sung)) }
                            }
                        } else AnnotatedString(shown),
                        color = color,
                        fontSize = if (lyrics.synced) 24.sp else 18.sp,
                        lineHeight = if (lyrics.synced) 31.sp else 26.sp,
                        fontWeight = if (lyrics.synced) FontWeight.Bold else FontWeight.Medium,
                    )
                    // Como en Spotify: la traducción abajo de cada línea, más chica.
                    translated?.getOrNull(i)?.let {
                        Text(
                            it, Modifier.padding(top = 2.dp),
                            color = color.copy(alpha = color.alpha * 0.72f),
                            fontSize = if (lyrics.synced) 17.sp else 15.sp,
                            lineHeight = if (lyrics.synced) 22.sp else 20.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

// ---- Pantallas que se abren encima del reproductor ----

@Composable
fun LyricsOverlayScreen(vm: PlayerViewModel, song: Song, overlay: LyricsOverlay, accent: Color, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { }.systemBarsPadding().imePadding()) {
        when (overlay) {
            LyricsOverlay.Search -> SearchLyrics(vm, song, accent, onClose)
            LyricsOverlay.Edit -> EditLyrics(vm, song, accent, onClose)
            LyricsOverlay.Sync -> SyncLyrics(vm, song, accent, onClose)
        }
    }
}

@Composable
private fun TopBar(title: String, onClose: () -> Unit, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Cerrar", tint = Paper) }
        Text(title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        action()
    }
}

@Composable
private fun SearchLyrics(vm: PlayerViewModel, song: Song, accent: Color, onClose: () -> Unit) {
    var query by remember { mutableStateOf(lyricsQuery(song)) }
    var searched by remember { mutableStateOf(query) }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var results by remember { mutableStateOf<List<LyricsResult>?>(emptyList()) }
    val focus = LocalFocusManager.current

    LaunchedEffect(searched, attempt) {
        if (searched.isBlank()) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        results = vm.searchLyrics(searched)
        loading = false
    }
    val search: () -> Unit = {
        focus.clearFocus()
        searched = query.trim()
        attempt++
    }

    TopBar("Buscar letra", onClose) { TextButton(onClick = search) { Text("Buscar") } }
    SearchField(query, accent, { query = it }, Modifier.padding(horizontal = 16.dp), hint = "Artista y canción", onSearch = search)
    Box(Modifier.fillMaxSize()) {
        val found = results
        when {
            loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = accent)
            found == null -> Message("No se pudo buscar", "Fijate si tenés internet y tocá Buscar de nuevo.")
            found.isEmpty() -> Message("Sin resultados", "Probá escribiendo solo el artista y el nombre de la canción.")
            else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                items(found) { r ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable {
                                vm.setLyrics(song, Lyrics(r.synced ?: r.plain.orEmpty()))
                                onClose()
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(r.title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(r.artist, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(formatTime(r.durationMs), fontSize = 13.sp, color = Muted)
                            Text(
                                if (r.synced != null) "En tiempo real" else "Solo texto",
                                fontSize = 12.sp, color = if (r.synced != null) accent else Muted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditLyrics(vm: PlayerViewModel, song: Song, accent: Color, onClose: () -> Unit) {
    val current = (vm.lyrics as? LyricsState.Found)?.lyrics
    var text by remember { mutableStateOf(current?.text.orEmpty()) }
    TopBar("Tu letra", onClose) {
        Button(
            onClick = {
                vm.setLyrics(song, Lyrics(text, current?.offsetMs ?: 0))
                onClose()
            },
            enabled = text.isNotBlank(),
        ) { Text("Guardar") }
    }
    BasicTextField(
        text, { text = it },
        Modifier.fillMaxSize().padding(16.dp).clip(RoundedCornerShape(12.dp)).background(Raised).padding(16.dp),
        textStyle = TextStyle(color = Paper, fontSize = 17.sp, lineHeight = 25.sp),
        cursorBrush = SolidColor(accent),
        decorationBox = { field ->
            if (text.isEmpty()) {
                Text(
                    "Pegá acá la letra, una línea por renglón.\n\nDespués podés sincronizarla con la música.",
                    fontSize = 17.sp, lineHeight = 25.sp, color = Muted,
                )
            }
            field()
        },
    )
}

/** El usuario toca un botón cuando empieza cada línea y así se arman los tiempos. */
@Composable
private fun SyncLyrics(vm: PlayerViewModel, song: Song, accent: Color, onClose: () -> Unit) {
    val lines = remember {
        (vm.lyrics as? LyricsState.Found)?.lyrics?.lines.orEmpty().map { it.text }.filter { it.isNotEmpty() }
    }
    var times by remember { mutableStateOf(emptyList<Long>()) }
    val list = rememberLazyListState()

    LaunchedEffect(Unit) {
        vm.seekTo(0)
        if (!vm.isPlaying) vm.togglePlay()
    }
    LaunchedEffect(times.size) { list.animateScrollToItem((times.size - 2).coerceAtLeast(0)) }

    TopBar("Sincronizar a mano", onClose) {
        TextButton(
            onClick = {
                times = times.dropLast(1)
                vm.seekTo(((times.lastOrNull() ?: 0L) - 1000).coerceAtLeast(0))
            },
            enabled = times.isNotEmpty(),
        ) { Text("Deshacer") }
    }
    Text(
        "Tocá el botón justo cuando empieza la línea resaltada.",
        Modifier.padding(horizontal = 20.dp, vertical = 4.dp), fontSize = 14.sp, color = Muted,
    )
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(20.dp)) {
            itemsIndexed(lines) { i, line ->
                Text(
                    line, Modifier.padding(vertical = 7.dp),
                    fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold,
                    color = when {
                        i == times.size -> accent
                        i < times.size -> Paper.copy(alpha = 0.4f)
                        else -> Paper.copy(alpha = 0.7f)
                    },
                )
            }
        }
        Button(
            onClick = {
                // Volver a tocar enseguida nunca deja una línea antes que la anterior.
                times = times + maxOf(vm.position, times.lastOrNull() ?: 0L)
                if (times.size == lines.size) {
                    vm.setLyrics(song, Lyrics(toLrc(lines.mapIndexed { i, text -> LyricLine(times[i], text) })))
                    onClose()
                }
            },
            Modifier.fillMaxWidth().padding(16.dp).height(84.dp),
            enabled = times.size < lines.size,
            shape = RoundedCornerShape(20.dp),
        ) { Text("Marcar línea ${minOf(times.size + 1, lines.size)} de ${lines.size}", fontSize = 19.sp, fontWeight = FontWeight.Bold) }
    }
}
