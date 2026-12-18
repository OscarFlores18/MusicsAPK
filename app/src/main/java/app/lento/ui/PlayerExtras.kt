package app.lento.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.Settings
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.lento.PlayerViewModel
import app.lento.Song

// ---- Por dónde sale el sonido ----

/** Dónde está sonando la música, como el "dispositivo" de Spotify. */
data class Output(val name: String, val icon: ImageVector, val external: Boolean)

private fun outputOf(context: Context): Output {
    val devices = context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    // Si hay varios, Android usa el último conectado de estos, en este orden de preferencia.
    val pick = devices.firstOrNull { it.type in BLUETOOTH }
        ?: devices.firstOrNull { it.type in WIRED }
        ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_DEVICE }
    val name = pick?.productName?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != android.os.Build.MODEL }
    return when (pick?.type) {
        null -> Output("Este celular", Icons.Rounded.PhoneAndroid, false)
        in BLUETOOTH -> Output(name ?: "Auriculares Bluetooth", Icons.Rounded.Bluetooth, true)
        in WIRED -> Output("Auriculares con cable", Icons.Rounded.Headphones, true)
        else -> Output(name ?: "Salida USB", Icons.Rounded.Usb, true)
    }
}

private val BLUETOOTH = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID,
)
private val WIRED = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET)

/** Se actualiza solo al conectar o desconectar auriculares. */
@Composable
fun rememberOutput(): Output {
    val context = LocalContext.current
    var output by remember { mutableStateOf(outputOf(context)) }
    DisposableEffect(context) {
        val audio = context.getSystemService(AudioManager::class.java)
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) { output = outputOf(context) }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) { output = outputOf(context) }
        }
        audio.registerAudioDeviceCallback(callback, null)
        onDispose { audio.unregisterAudioDeviceCallback(callback) }
    }
    return output
}

/** Tocarlo abre el Bluetooth, para conectar o cambiar de auriculares. */
@Composable
fun OutputChip(accent: Color, modifier: Modifier = Modifier) {
    val output = rememberOutput()
    val context = LocalContext.current
    val color by animateColorAsState(if (output.external) accent else Paper.copy(alpha = 0.7f), label = "salida")
    Row(
        modifier.clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = "Conectar auriculares") {
                runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(output, label = "salida") { o ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (o.icon == Icons.Rounded.PhoneAndroid) Icons.Rounded.Speaker else o.icon, null, Modifier.size(18.dp), tint = color)
                Text(
                    o.name, Modifier.padding(start = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ---- Panel de sonido: tasa, ecualizador y loop en un solo lugar ----

enum class SoundTab(val label: String) { Rate("Tasa"), Equalizer("Ecualizador"), Loop("Loop") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundSheet(vm: PlayerViewModel, song: Song, accent: Color, start: SoundTab, onDismiss: () -> Unit) {
    var tab by remember { mutableStateOf(start) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Raised,
    ) {
        Column(Modifier.navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp)
                    .clip(CircleShape).background(Color.White.copy(alpha = 0.07f)).padding(4.dp),
            ) {
                SoundTab.entries.forEach { t ->
                    val on = t == tab
                    val bg by animateColorAsState(if (on) accent else Color.Transparent, label = "pestaña")
                    Text(
                        t.label,
                        Modifier.weight(1f).clip(CircleShape).background(bg)
                            .clickable(role = Role.Tab) { tab = t }.padding(vertical = 9.dp),
                        textAlign = TextAlign.Center, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        color = if (on) Ink else Paper,
                    )
                }
            }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (tab) {
                    SoundTab.Rate -> RatePanel(vm, accent, Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    SoundTab.Equalizer -> EqualizerContent(accent)
                    SoundTab.Loop -> LoopPanel(vm, song, accent, onClose = onDismiss)
                }
            }
        }
    }
}

// ---- Video dentro del reproductor ----

/**
 * El video oficial en el mismo lugar del disco, con el reproductor de YouTube para insertar en otras páginas
 * (el que YouTube permite usar en apps). Mientras se ve, la música se pausa.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun VideoPanel(videoId: String, startSeconds: Long, onChange: () -> Unit, onOpenYouTube: () -> Unit, modifier: Modifier) {
    val openYouTube by rememberUpdatedState(onOpenYouTube)
    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            run {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.mediaPlaybackRequiresUserGesture = false
                            setBackgroundColor(android.graphics.Color.BLACK)
                            webChromeClient = WebChromeClient()
                            // Si se toca el logo o el título, se abre en la pantalla de YouTube y no acá adentro.
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    if (request.url.path?.startsWith("/embed/") == true) return false
                                    view.post(openYouTube)
                                    return true
                                }
                            }
                            // La página oficial para insertar videos. YouTube pide saber desde qué app se ve:
                            // se manda el nombre del paquete y nada más.
                            loadUrl(
                                "https://www.youtube.com/embed/$videoId?autoplay=1&playsinline=1&rel=0&iv_load_policy=3&start=$startSeconds",
                                mapOf("Referer" to "https://app.lento/"),
                            )
                        }
                    },
                    onRelease = { it.destroy() },
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                )
            }
        }
        Row(Modifier.padding(top = 4.dp)) {
            TextButton(onClick = onOpenYouTube) { Text("Pantalla completa", fontSize = 13.sp, color = Paper.copy(alpha = 0.7f)) }
            TextButton(onClick = onChange) { Text("Elegir otro video", fontSize = 13.sp, color = Paper.copy(alpha = 0.7f)) }
        }
    }
}
