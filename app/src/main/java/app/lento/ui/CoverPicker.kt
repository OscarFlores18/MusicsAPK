package app.lento.ui

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lento.CoverResult
import app.lento.PlayerViewModel
import app.lento.Song
import app.lento.download
import app.lento.lyricsQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Elegir la tapa de una canción: del catálogo, de la galería, o volver a la del archivo. */
@Composable
fun CoverPicker(vm: PlayerViewModel, song: Song, onClose: () -> Unit) {
    var query by remember { mutableStateOf(lyricsQuery(song)) }
    var searched by remember { mutableStateOf(query) }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<CoverResult>?>(emptyList()) }
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    fun apply(change: suspend () -> Boolean) {
        if (saving) return
        saving = true
        scope.launch {
            val ok = change()
            saving = false
            if (ok) onClose() else Toast.makeText(context, "No se pudo usar esa imagen", Toast.LENGTH_SHORT).show()
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) apply { vm.setCover(song, uri) }
    }
    LaunchedEffect(searched, attempt) {
        loading = true
        results = if (searched.isBlank()) emptyList() else vm.searchCovers(song, searched)
        loading = false
    }
    val search: () -> Unit = {
        focus.clearFocus()
        searched = query.trim()
        attempt++
    }
    BackHandler(onBack = onClose)

    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { }.systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Cerrar", tint = Paper) }
            Text("Cambiar tapa", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = search) { Text("Buscar") }
        }
        SearchField(query, Apricot, { query = it }, Modifier.padding(horizontal = 16.dp), hint = "Artista, canción o álbum", onSearch = search)
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                Modifier.weight(1f),
            ) { Text("De mi galería", color = Paper) }
            OutlinedButton(onClick = { apply { vm.restoreCover(song); true } }, Modifier.weight(1f)) {
                Text("La del archivo", color = Paper)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val found = results
            when {
                loading || saving -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Apricot)
                found == null -> Message("No se pudo buscar", "Fijate si tenés internet y tocá Buscar de nuevo.")
                found.isEmpty() -> Message("Sin resultados", "Probá con el nombre del artista y del álbum.")
                else -> LazyVerticalGrid(
                    GridCells.Fixed(2),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) { items(found, key = { it.url(300) }) { r -> CoverCard(r) { apply { vm.setCover(song, r) } } } }
            }
        }
    }
}

@Composable
private fun CoverCard(result: CoverResult, onClick: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, result) {
        value = withContext(Dispatchers.IO) {
            download(result.url(300))?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
        }
    }
    Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(Raised)) {
            image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        if (result.original) {
            Text("Tapa original", Modifier.padding(top = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Apricot)
        }
        Text(
            result.album, Modifier.padding(top = if (result.original) 0.dp else 6.dp),
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val year = result.released?.take(4)?.takeIf { it.length == 4 }
        Text(listOfNotNull(result.artist, year).joinToString(" · "), fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
