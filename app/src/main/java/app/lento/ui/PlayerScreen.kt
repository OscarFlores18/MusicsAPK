package app.lento.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import app.lento.Effects
import app.lento.PlayerViewModel
import app.lento.Song
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Posición de la canción, actualizada solo mientras la app está a la vista. */
@Composable
fun rememberPosition(vm: PlayerViewModel): Long {
    var position by remember { mutableLongStateOf(vm.position) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(vm.isPlaying, vm.currentId, vm.seekCount, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            position = vm.position
            while (vm.isPlaying) {
                delay(200)
                position = vm.position
            }
        }
    }
    return position
}

@Composable
fun PlayerScreen(
    vm: PlayerViewModel,
    song: Song,
    art: Art?,
    onAddToPlaylist: () -> Unit,
    onMore: () -> Unit,
    onVideo: () -> Unit,
    onQueue: () -> Unit,
    onClose: () -> Unit,
) {
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var overlay by remember(song.id) { mutableStateOf<LyricsOverlay?>(null) }
    LaunchedEffect(showLyrics, song.id, song.title, song.artist) { if (showLyrics) vm.loadLyrics(song) }
    var sound by remember { mutableStateOf<SoundTab?>(null) }
    // El video se muestra en el lugar del disco: se cambia con un toque, como en Spotify.
    var showVideo by remember(song.id) { mutableStateOf(false) }
    val videoId = remember(song.id, vm.musicVideos.version) { vm.musicVideos.savedId(song) }
    BackHandler(enabled = showLyrics) { showLyrics = false }
    BackHandler(enabled = showVideo) { showVideo = false }

    val backdrop by animateColorAsState(art?.backdrop ?: Raised, tween(700), label = "fondo")
    val accent by animateColorAsState(art?.accent ?: Apricot, tween(700), label = "acento")
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }

    Box(
        Modifier
            .fillMaxSize()
            // Con offset y no con una capa aparte: dentro de una capa, el video de YouTube sale en negro.
            .offset { IntOffset(0, pull.value.roundToInt()) }
            .background(Ink)
            .background(
                Brush.verticalGradient(0f to backdrop, 0.6f to backdrop.copy(alpha = 0.45f), 1f to Color.Transparent),
            )
            .pointerInput(Unit) {
                // Deslizar hacia abajo cierra la pantalla, como en Spotify.
                detectVerticalDragGestures(
                    onDragEnd = {
                        if (pull.value > size.height * 0.15f) onClose()
                        else scope.launch { pull.animateTo(0f) }
                    },
                    onDragCancel = { scope.launch { pull.animateTo(0f) } },
                ) { change, amount ->
                    change.consume()
                    scope.launch { pull.snapTo((pull.value + amount).coerceAtLeast(0f)) }
                }
            },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Cerrar", Modifier.size(32.dp), tint = Paper)
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (showLyrics) Text("Letra", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    else SongVideoSwitch(showVideo, accent) { video ->
                        if (video && videoId == null) {
                            onVideo() // todavía no se eligió cuál es: se busca una sola vez
                        } else {
                            showVideo = video
                            if (video) vm.pause()
                        }
                    }
                }
                ToggleIcon(Icons.AutoMirrored.Rounded.QueueMusic, "Cola de reproducción", false, accent, onQueue)
                ToggleIcon(
                    Icons.Rounded.Lyrics, if (showLyrics) "Ocultar letra" else "Ver letra",
                    showLyrics, accent, onClick = {
                        showLyrics = !showLyrics
                        if (showLyrics) showVideo = false
                    },
                )
            }

            val artScale by animateFloatAsState(if (vm.isPlaying) 1f else 0.9f, tween(350), label = "tapa")
            if (showVideo && videoId != null && !showLyrics) {
                VideoPanel(
                    videoId, vm.position / 1000,
                    onChange = { vm.musicVideos.forget(song); showVideo = false; onVideo() },
                    onOpenYouTube = { showVideo = false; onVideo() },
                    Modifier.weight(1f).fillMaxWidth(),
                )
            } else if (showLyrics) {
                LyricsPanel(vm, song, accent, Modifier.weight(1f).fillMaxWidth(), onOverlay = { overlay = it })
            } else Crossfade(
                song to art,
                Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp),
                animationSpec = tween(350), label = "cambio",
            ) { (s, a) ->
                Box(
                    Modifier.fillMaxSize().clickable(
                        interactionSource = null, indication = null,
                        onClickLabel = if (vm.vinyl) "Ver la tapa" else "Ver el disco", onClick = vm::toggleVinyl,
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (vm.vinyl) Vinyl(a, vm.isPlaying, vm.speed)
                    else Cover(
                        s, a,
                        Modifier
                            .aspectRatio(1f)
                            .graphicsLayer { scaleX = artScale; scaleY = artScale }
                            .shadow(24.dp, RoundedCornerShape(14.dp))
                            .clip(RoundedCornerShape(14.dp)),
                    )
                }
            }

            if (!showLyrics && !showVideo) {
                Spectrum(vm.isPlaying, accent, Modifier.fillMaxWidth().height(44.dp))
            }

            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        song.title, Modifier.basicMarquee(),
                        fontSize = if (showLyrics) 18.sp else 23.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    )
                    Text(
                        song.artist, fontSize = 15.sp, color = Paper.copy(alpha = 0.7f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onAddToPlaylist) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Agregar a una playlist", Modifier.size(28.dp), tint = Paper)
                }
                IconButton(onClick = onMore) { Icon(Icons.Rounded.MoreVert, "Opciones de la canción", tint = Paper) }
            }

            SeekBar(rememberPosition(vm), song.durationMs, song.id, vm::seekTo)

            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToggleIcon(Icons.Rounded.Shuffle, "Aleatorio", vm.shuffle, accent, vm::toggleShuffle)
                IconButton(onClick = vm::previous, Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Anterior", Modifier.size(42.dp), tint = Paper)
                }
                Box(
                    Modifier.size(68.dp).clip(CircleShape).background(Paper)
                        .clickable(role = Role.Button, onClick = vm::togglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (vm.isPlaying) "Pausar" else "Reproducir",
                        Modifier.size(40.dp), tint = Ink,
                    )
                }
                IconButton(onClick = vm::next, Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Siguiente", Modifier.size(42.dp), tint = Paper)
                }
                ToggleIcon(
                    if (vm.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    when (vm.repeatMode) {
                        Player.REPEAT_MODE_ONE -> "Repetir esta canción"
                        Player.REPEAT_MODE_ALL -> "Repetir todo"
                        else -> "Repetir desactivado"
                    },
                    vm.repeatMode != Player.REPEAT_MODE_OFF, accent, vm::cycleRepeat,
                )
            }

            // Abajo, como en Spotify: dónde suena a la izquierda y los ajustes de sonido a la derecha.
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutputChip(accent, Modifier.weight(1f, fill = false))
                Spacer(Modifier.weight(0.01f))
                val rateOn = vm.speed != 1f || vm.semitones != 0f
                SoundButton(
                    Icons.Rounded.Speed,
                    if (vm.linked || vm.semitones == 0f) formatPercent(vm.speed) else "Tasa",
                    rateOn, accent,
                ) { sound = SoundTab.Rate }
                SoundButton(
                    Icons.Rounded.GraphicEq, if (Effects.hd) "HD" else "EQ",
                    Effects.summary != null || Effects.hd, accent,
                ) { sound = SoundTab.Equalizer }
                SoundButton(Icons.Rounded.Loop, "Loop", vm.loopB != null, accent) { sound = SoundTab.Loop }
            }
        }
        sound?.let { SoundSheet(vm, song, accent, it, onDismiss = { sound = null }) }
        overlay?.let { LyricsOverlayScreen(vm, song, it, accent, onClose = { overlay = null }) }
    }
}

@Composable
private fun ToggleIcon(icon: ImageVector, label: String, on: Boolean, accent: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, label, Modifier.size(24.dp), tint = if (on) accent else Paper.copy(alpha = 0.6f))
    }
}

/** [active] es que está cambiando el sonido: se pinta del color del tema. */
@Composable
private fun SoundButton(icon: ImageVector, text: String, active: Boolean, accent: Color, onClick: () -> Unit) {
    val bg by animateColorAsState(if (active) accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f), label = "botón")
    val color = if (active) accent else Paper
    Row(
        Modifier.padding(start = 6.dp).height(38.dp).clip(CircleShape).background(bg)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = color)
        Text(text, Modifier.padding(start = 5.dp), color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** "Canción | Video", para pasar de uno al otro con un toque. */
@Composable
private fun SongVideoSwitch(video: Boolean, accent: Color, onChange: (Boolean) -> Unit) {
    Row(Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.1f)).padding(3.dp)) {
        listOf(false to "Canción", true to "Video").forEach { (v, label) ->
            val on = v == video
            val bg by animateColorAsState(if (on) accent else Color.Transparent, label = "modo")
            Text(
                label,
                Modifier.clip(CircleShape).background(bg).clickable(role = Role.Tab) { onChange(v) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) Ink else Paper, maxLines = 1,
            )
        }
    }
}

@Composable
private fun SeekBar(position: Long, duration: Long, songId: String, onSeek: (Long) -> Unit) {
    var dragFraction by remember(songId) { mutableStateOf<Float?>(null) }
    val currentOnSeek by rememberUpdatedState(onSeek)
    val total = duration.coerceAtLeast(1)
    val fraction = dragFraction ?: (position.toFloat() / total).coerceIn(0f, 1f)
    val thumb by animateFloatAsState(if (dragFraction != null) 9f else 6f, label = "punto")

    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(32.dp)
                .semantics {
                    contentDescription = "Posición de la canción"
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    setProgress { onSeek((it * total).toLong()); true }
                }
                .pointerInput(songId, total) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        var f = (down.position.x / size.width).coerceIn(0f, 1f)
                        dragFraction = f
                        val finished = drag(down.id) {
                            f = (it.position.x / size.width).coerceIn(0f, 1f)
                            dragFraction = f
                            it.consume()
                        }
                        if (finished) currentOnSeek((f * total).toLong())
                        dragFraction = null
                    }
                },
        ) {
            val h = 4.dp.toPx()
            val y = center.y - h / 2
            val x = size.width * fraction
            drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(0f, y), Size(size.width, h), CornerRadius(h / 2))
            drawRoundRect(Paper, Offset(0f, y), Size(x, h), CornerRadius(h / 2))
            drawCircle(Paper, thumb.dp.toPx(), Offset(x, center.y))
        }
        Row {
            Text(formatTime((fraction * total).toLong()), fontSize = 12.sp, color = Paper.copy(alpha = 0.7f))
            Spacer(Modifier.weight(1f))
            Text(formatTime(duration), fontSize = 12.sp, color = Paper.copy(alpha = 0.7f))
        }
    }
}
