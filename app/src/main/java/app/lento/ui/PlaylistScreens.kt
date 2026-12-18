package app.lento.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lento.PlayerViewModel
import app.lento.Playlist
import app.lento.Song
import app.lento.UNKNOWN_ARTIST
import app.lento.guesses
import app.lento.normalize

/** Mosaico con las primeras cuatro tapas, o una sola si hay menos. */
@Composable
fun PlaylistCover(songs: List<Song>, size: Dp, px: Int) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 12)).background(Raised),
        contentAlignment = Alignment.Center,
    ) {
        when {
            songs.isEmpty() -> Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, Modifier.size(size / 2), tint = Muted)
            songs.size < 4 -> Cover(songs[0], rememberArt(songs[0], px), Modifier.fillMaxSize())
            else -> Column {
                for (row in 0..1) Row {
                    for (col in 0..1) {
                        val song = songs[row * 2 + col]
                        Cover(song, rememberArt(song, 160), Modifier.size(size / 2))
                    }
                }
            }
        }
    }
}

@Composable
fun PlaylistList(vm: PlayerViewModel, accent: Color, onOpen: (String) -> Unit, modifier: Modifier) {
    var creating by remember { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 12.dp)) {
        item { NewPlaylistRow(accent) { creating = true } }
        items(vm.playlists, key = { it.id }) { PlaylistRow(it, vm.songsOf(it), onClick = { onOpen(it.id) }) }
    }
    if (creating) {
        NameDialog("Nueva playlist", "", "Crear", onDismiss = { creating = false }) {
            creating = false
            onOpen(vm.createPlaylist(it))
        }
    }
}

@Composable
private fun NewPlaylistRow(accent: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(60.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Add, null, Modifier.size(30.dp), tint = accent) }
        Text("Nueva playlist", Modifier.padding(start = 14.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PlaylistRow(playlist: Playlist, songs: List<Song>, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistCover(songs, 60.dp, 160)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                playlist.name, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(songCount(songs.size), fontSize = 13.sp, color = Muted)
        }
        trailing()
    }
}

@Composable
fun PlaylistScreen(
    vm: PlayerViewModel,
    playlist: Playlist,
    onBack: () -> Unit,
    onAddSongs: () -> Unit,
    onOpenPlayer: () -> Unit,
    onMore: (Song) -> Unit,
    onReorder: () -> Unit,
) {
    val songs = vm.songsOf(playlist)
    val art = rememberArt(songs.firstOrNull(), 160)
    val accent = art?.accent ?: Apricot
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .background(Brush.verticalGradient(0f to (art?.backdrop ?: Raised), 0.45f to Color.Transparent))
            .pointerInput(Unit) { } // que los toques no pasen a la pantalla de atrás
            .statusBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver", tint = Paper) }
            Box(Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Opciones de la playlist", tint = Paper) }
                DropdownMenu(menu, onDismissRequest = { menu = false }, containerColor = Raised) {
                    if (songs.size > 1) DropdownMenuItem({ Text("Cambiar orden") }, onClick = { menu = false; onReorder() })
                    DropdownMenuItem({ Text("Cambiar nombre") }, onClick = { menu = false; renaming = true })
                    DropdownMenuItem({ Text("Borrar playlist") }, onClick = { menu = false; deleting = true })
                }
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    Box(Modifier.align(Alignment.CenterHorizontally)) { PlaylistCover(songs, 190.dp, 500) }
                    Text(playlist.name, Modifier.padding(top = 18.dp), fontSize = 27.sp, fontWeight = FontWeight.Bold)
                    Row(Modifier.padding(top = 2.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (songs.isEmpty()) "Sin canciones"
                            else "${songCount(songs.size)}  ·  ${formatTime(songs.sumOf { it.durationMs })}",
                            Modifier.weight(1f), fontSize = 14.sp, color = Paper.copy(alpha = 0.7f),
                        )
                        if (songs.isNotEmpty()) {
                            if (songs.size > 1) IconButton(onClick = onReorder) {
                                Icon(Icons.Rounded.SwapVert, "Cambiar orden", tint = Paper)
                            }
                            IconButton(onClick = { vm.playShuffled(songs) }) {
                                Icon(Icons.Rounded.Shuffle, "Reproducir en aleatorio", tint = accent)
                            }
                            Box(
                                Modifier.padding(start = 8.dp).size(54.dp).clip(CircleShape).background(accent)
                                    .clickable(role = Role.Button) { vm.playInOrder(songs) },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.PlayArrow, "Reproducir playlist", Modifier.size(32.dp), tint = Ink) }
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onAddSongs)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Add, null, tint = accent) }
                    Text("Agregar canciones", Modifier.padding(start = 14.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            itemsIndexed(songs, key = { _, s -> s.id }) { index, song ->
                SongRow(song, song.id == vm.currentId, vm.isPlaying, accent, onMore = { onMore(song) }) {
                    if (song.id == vm.currentId) onOpenPlayer() else vm.play(songs, index)
                }
            }
        }
    }

    if (renaming) {
        NameDialog("Cambiar nombre", playlist.name, "Guardar", onDismiss = { renaming = false }) {
            renaming = false
            vm.renamePlaylist(playlist.id, it)
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = Raised,
            title = { Text("¿Borrar “${playlist.name}”?") },
            text = { Text("Las canciones siguen en tu celular.") },
            confirmButton = {
                TextButton(onClick = { deleting = false; onBack(); vm.deletePlaylist(playlist.id) }) { Text("Borrar") }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancelar") } },
        )
    }
}

/** Lista con casillas para sumar varias canciones de una. */
@Composable
fun SongPicker(vm: PlayerViewModel, playlist: Playlist, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    val available = remember(vm.songs, playlist.id) { vm.songs.orEmpty().filter { it.id !in playlist.songIds } }
    val shown = remember(available, query) {
        val q = normalize(query.trim())
        if (q.isEmpty()) available else available.filter { q in it.searchKey }
    }
    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { }.statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Cancelar", tint = Paper) }
            Text("Agregar canciones", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Button(
                onClick = {
                    // En el orden de la lista, no en el que se tocaron.
                    vm.addToPlaylist(playlist.id, available.map { it.id }.filter { it in chosen })
                    onClose()
                },
                enabled = chosen.isNotEmpty(),
            ) { Text(if (chosen.isEmpty()) "Agregar" else "Agregar ${chosen.size}") }
        }
        SearchField(query, Apricot, { query = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        Box(Modifier.weight(1f)) {
            if (shown.isEmpty()) {
                if (query.isBlank()) Message("Ya están todas", "Esta playlist tiene todas las canciones de tu celular.")
                else Message("Sin resultados", "No hay ninguna canción o artista con “${query.trim()}”.")
            } else LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.id }) { song ->
                    val on = song.id in chosen
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(role = Role.Checkbox) { chosen = if (on) chosen - song.id else chosen + song.id }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(song, rememberArt(song, 160), Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)))
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(song.title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        CheckMark(on)
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckMark(on: Boolean) {
    Icon(
        if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
        if (on) "Elegida" else "Sin elegir",
        tint = if (on) Apricot else Muted,
    )
}

/** Muestra en qué playlists está la canción; tocar una la agrega o la quita. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(vm: PlayerViewModel, song: Song, onDismiss: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Raised,
    ) {
        Column(Modifier.navigationBarsPadding()) {
            Text("Agregar a una playlist", Modifier.padding(horizontal = 16.dp), fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(
                song.title, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                fontSize = 14.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            LazyColumn {
                item { NewPlaylistRow(Apricot) { creating = true } }
                items(vm.playlists, key = { it.id }) { playlist ->
                    val on = song.id in playlist.songIds
                    PlaylistRow(
                        playlist, vm.songsOf(playlist),
                        onClick = {
                            if (on) vm.removeFromPlaylist(playlist.id, song.id)
                            else vm.addToPlaylist(playlist.id, listOf(song.id))
                        },
                    ) { CheckMark(on) }
                }
            }
        }
    }
    if (creating) {
        NameDialog("Nueva playlist", "", "Crear", onDismiss = { creating = false }) {
            creating = false
            vm.createPlaylist(it, listOf(song.id))
        }
    }
}

@Composable
private fun NameDialog(title: String, initial: String, action: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    val valid = name.text.isNotBlank()
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Raised,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth().focusRequester(focus),
                singleLine = true,
                label = { Text("Nombre") },
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onDone(name.text) }),
            )
        },
        confirmButton = { TextButton(onClick = { onDone(name.text) }, enabled = valid) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** El nombre cambia solo en la app: el archivo queda como está. */
@Composable
fun RenameSongDialog(song: Song, onDismiss: () -> Unit, onDone: (title: String, artist: String) -> Unit) {
    // Un archivo "Artista - Canción" sin artista se propone ya separado.
    val (guessArtist, guessTitle) = remember(song) { guesses(song).first() }
    val split = !song.renamed && song.artist == UNKNOWN_ARTIST && guessArtist != null
    var title by remember { mutableStateOf(if (split) guessTitle else song.title) }
    var artist by remember { mutableStateOf(if (split) guessArtist.orEmpty() else song.artist.takeIf { it != UNKNOWN_ARTIST }.orEmpty()) }
    val done = { if (title.isNotBlank()) onDone(title, artist) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Raised,
        title = { Text("Cambiar nombre") },
        text = {
            Column {
                OutlinedTextField(
                    title, { title = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Canción") },
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    artist, { artist = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text("Artista") },
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                )
                if (song.renamed) {
                    TextButton(onClick = { onDone(song.fileTitle, song.fileArtist) }, Modifier.padding(top = 4.dp)) {
                        Text("Volver al nombre original")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = done, enabled = title.isNotBlank()) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Opciones de una canción. [playlist] es la playlist desde la que se abrió, si hay una. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongOptionsSheet(
    song: Song,
    playlist: Playlist?,
    onAddToPlaylist: () -> Unit,
    onRemoveFromPlaylist: () -> Unit,
    onVideo: () -> Unit,
    onRename: () -> Unit,
    onChangeCover: () -> Unit,
    onHide: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    fun pick(action: () -> Unit) {
        onDismiss()
        action()
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Raised,
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Row(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(song, rememberArt(song, 160), Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)))
                Column(Modifier.padding(start = 14.dp)) {
                    Text(song.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            SheetItem(Icons.AutoMirrored.Rounded.PlaylistAdd, "Agregar a una playlist") { pick(onAddToPlaylist) }
            if (playlist != null) {
                SheetItem(Icons.Rounded.PlaylistRemove, "Quitar de “${playlist.name}”") { pick(onRemoveFromPlaylist) }
            }
            SheetItem(Icons.Rounded.OndemandVideo, "Ver video musical", "En YouTube") { pick(onVideo) }
            SheetItem(Icons.Rounded.Edit, "Cambiar nombre") { pick(onRename) }
            SheetItem(Icons.Rounded.Image, "Cambiar tapa") { pick(onChangeCover) }
            SheetItem(Icons.Rounded.VisibilityOff, "Quitar de la app", "El archivo queda en tu celular") { pick(onHide) }
            SheetItem(Icons.Rounded.DeleteForever, "Eliminar del celular", "Borra el archivo para siempre", Danger) { pick(onDelete) }
        }
    }
}

/** Canciones quitadas de la app, para poder traerlas de vuelta. */
@Composable
fun HiddenList(vm: PlayerViewModel, accent: Color, onDelete: (Song) -> Unit, modifier: Modifier) {
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 12.dp)) {
        items(vm.hiddenSongs, key = { it.id }) { song ->
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(song, rememberArt(song, 160), Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)))
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(song.title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { vm.restoreSong(song) }) { Text("Restaurar", color = accent) }
                IconButton(onClick = { onDelete(song) }) {
                    Icon(Icons.Rounded.DeleteForever, "Eliminar ${song.title} del celular", tint = Muted)
                }
            }
        }
    }
}

/** Renglón con ícono para las hojas de opciones. */
@Composable
fun SheetItem(icon: ImageVector, text: String, detail: String? = null, color: Color = Paper, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 54.dp).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Icon(icon, null, tint = color)
        Column {
            Text(text, fontSize = 16.sp, color = color)
            if (detail != null) Text(detail, fontSize = 13.sp, color = Muted)
        }
    }
}
