package app.lento.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.util.LruCache
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.lento.PlayerViewModel
import app.lento.SavedVideo
import app.lento.Song
import app.lento.fetchThumbnail
import app.lento.isYouTubePage
import app.lento.isYouTubeSearch
import app.lento.youTubeSearchUrl
import app.lento.youTubeVideoId
import app.lento.youTubeVideoUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val thumbnails = LruCache<String, Bitmap>(40)

/** Pestaña de YouTube: buscador arriba y los videos guardados abajo. */
@Composable
fun YouTubeTab(vm: PlayerViewModel, accent: Color, onOpen: (String) -> Unit, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val search = {
        if (query.isNotBlank()) {
            focus.clearFocus()
            onOpen(youTubeSearchUrl(query.trim()))
        }
    }
    Column(modifier.fillMaxWidth()) {
        SearchField(
            query, accent, { query = it }, Modifier.padding(horizontal = 16.dp),
            hint = "Buscar en YouTube", onSearch = search,
        )
        if (query.isNotBlank()) {
            Button(onClick = search, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).height(48.dp)) {
                Text("Buscar “${query.trim()}”", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (vm.savedVideos.isEmpty()) {
            Message("Nada guardado todavía", "Buscá una canción, abrila y tocá Guardar para tenerla siempre a mano acá.")
        } else {
            Text(
                "Guardados", Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                fontSize = 18.sp, fontWeight = FontWeight.Bold,
            )
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
                items(vm.savedVideos, key = { it.id }) { video ->
                    VideoRow(video, onClick = { onOpen(youTubeVideoUrl(video.id)) }, onRemove = { vm.removeVideo(video.id) })
                }
            }
        }
    }
}

@Composable
private fun VideoRow(video: SavedVideo, onClick: () -> Unit, onRemove: () -> Unit) {
    val thumbnail by produceState(thumbnails[video.id], video.id) {
        if (value == null) {
            value = withContext(Dispatchers.IO) { fetchThumbnail(video.id) }?.also { thumbnails.put(video.id, it) }
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(6.dp)).background(Raised)) {
            thumbnail?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(video.title, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (video.channel.isNotEmpty()) {
                Text(video.channel, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = onRemove) { Icon(Icons.Rounded.Delete, "Quitar ${video.title} de guardados", tint = Muted) }
    }
}

/**
 * La página de YouTube tal cual, con su propio reproductor. Igual que en el navegador,
 * el video se pausa al salir de la app o de esta pantalla.
 * Con [song] se está buscando su video musical, y se recuerda el que se elija.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeBrowser(vm: PlayerViewModel, startUrl: String, song: Song?, covered: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    var url by remember { mutableStateOf(startUrl) }
    var progress by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val videoId = youTubeVideoId(url)
    val saved = videoId != null && vm.savedVideos.any { it.id == videoId }

    val web = remember {
        WebView(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                // Los enlaces que salen de YouTube (avisos, tiendas, otras apps) no se abren acá.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    request.isForMainFrame && !isYouTubePage(request.url)

                override fun doUpdateVisitedHistory(view: WebView, newUrl: String, isReload: Boolean) {
                    val id = youTubeVideoId(newUrl)
                    // Solo el que se toca en los resultados: los que siguen solos después no cuentan.
                    if (song != null && id != null && isYouTubeSearch(url)) vm.musicVideos.remember(song, id)
                    url = newUrl
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) failed = true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    progress = newProgress
                }
            }
            loadUrl(startUrl)
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) web.onPause()
            if (event == Lifecycle.Event.ON_RESUME) web.onResume()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            web.destroy()
        }
    }

    val back = { if (web.canGoBack()) web.goBack() else onClose() }
    BackHandler(enabled = !covered, onBack = back)

    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { }.statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver", tint = Paper) }
            Text(
                if (song != null) "Video" else "YouTube", Modifier.weight(1f),
                fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            )
            if (song != null && videoId != null) {
                TextButton(onClick = { web.loadUrl(vm.musicVideos.searchUrl(song)) }) { Text("Buscar otro", fontSize = 15.sp) }
            }
            if (videoId != null) {
                TextButton(
                    onClick = {
                        if (saved) vm.removeVideo(videoId)
                        else vm.saveVideo(videoId, web.title.orEmpty().removeSuffix(" - YouTube"))
                    },
                ) {
                    Icon(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, null)
                    Text(if (saved) "Guardado" else "Guardar", Modifier.padding(start = 6.dp), fontSize = 15.sp)
                }
            }
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Cerrar YouTube", tint = Paper) }
        }
        if (progress < 100 && !failed) {
            LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth(), color = Apricot, trackColor = Raised)
        }
        // Sin recortar, el fondo negro del WebView tapa la barra de arriba mientras carga.
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            AndroidView({ web }, Modifier.fillMaxSize())
            if (failed) {
                Column(
                    Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.weight(1f)) { Message("No se pudo abrir YouTube", "Fijate si tenés internet y probá de nuevo.") }
                    Button(onClick = { failed = false; web.reload() }, Modifier.padding(bottom = 40.dp)) { Text("Reintentar") }
                }
            }
        }
    }
}
