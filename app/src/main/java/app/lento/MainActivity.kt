package app.lento

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lento.ui.AddToPlaylistSheet
import app.lento.ui.Apricot
import app.lento.ui.CoverPicker
import app.lento.ui.LentoTheme
import app.lento.ui.LibraryScreen
import app.lento.ui.MiniPlayer
import app.lento.ui.PermissionScreen
import app.lento.ui.PlayerScreen
import app.lento.ui.PlaylistScreen
import app.lento.ui.RenameSongDialog
import app.lento.ui.ReorderScreen
import app.lento.ui.SongOptionsSheet
import app.lento.ui.SongPicker
import app.lento.ui.YouTubeBrowser
import app.lento.ui.rememberArt

private val AUDIO_PERMISSION =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            SystemBarStyle.dark(Color.TRANSPARENT),
            SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent { LentoTheme { App(this) } }
    }
}

@Composable
private fun App(activity: ComponentActivity, vm: PlayerViewModel = viewModel()) {
    fun hasPermission() =
        activity.checkSelfPermission(AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(hasPermission()) }
    var expanded by rememberSaveable { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // Si ya lo rechazó dos veces, Android no vuelve a preguntar: se abre Ajustes.
        if (!ok && !activity.shouldShowRequestPermissionRationale(AUDIO_PERMISSION)) {
            activity.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${activity.packageName}".toUri()),
            )
        }
    }

    // Al volver a la app se relee la lista, por si se bajaron canciones nuevas.
    LifecycleResumeEffect(Unit) {
        granted = hasPermission()
        if (granted) vm.refreshSongs()
        onPauseOrDispose { }
    }

    if (!granted) {
        PermissionScreen(onAllow = { launcher.launch(AUDIO_PERMISSION) })
        return
    }

    var playlistId by rememberSaveable { mutableStateOf<String?>(null) }
    var youTubeUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var videoSong by remember { mutableStateOf<Song?>(null) }
    var backToPlayer by remember { mutableStateOf(false) }
    val openVideo: (Song) -> Unit = {
        vm.pause()
        videoSong = it
        youTubeUrl = vm.musicVideos.startUrl(it)
        backToPlayer = expanded
        expanded = false
    }
    var picking by rememberSaveable { mutableStateOf(false) }
    var sheetSong by remember { mutableStateOf<Song?>(null) }
    var renamingSong by remember { mutableStateOf<Song?>(null) }
    var reordering by rememberSaveable { mutableStateOf(false) }
    var queueOpen by remember { mutableStateOf(false) }
    var coverSong by remember { mutableStateOf<Song?>(null) }
    var optionsSong by remember { mutableStateOf<Song?>(null) }
    var deletingSong by remember { mutableStateOf<Song?>(null) }

    // Android muestra su propio aviso de confirmación y es quien borra el archivo.
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) deletingSong?.let(vm::onSongDeleted)
        deletingSong = null
    }
    val deleteFromDevice: (Song) -> Unit = { target ->
        deletingSong = target
        val request = MediaStore.createDeleteRequest(activity.contentResolver, listOf(target.uri))
        deleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
    }

    val song = vm.current
    // Si se quita la última canción de la cola, el reproductor queda cerrado y no se reabre solo.
    LaunchedEffect(vm.currentId) { if (vm.currentId == null) expanded = false }
    val art = rememberArt(song, 900)

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().hiddenBehind(expanded && song != null).imePadding()) {
            Box(Modifier.weight(1f)) {
                Box(Modifier.hiddenBehind(playlistId != null || youTubeUrl != null)) {
                    LibraryScreen(
                        vm, art,
                        onOpenPlayer = { expanded = true },
                        onOpenPlaylist = { playlistId = it },
                        onMore = { optionsSong = it },
                        onDelete = deleteFromDevice,
                        onOpenYouTube = {
                            videoSong = null
                            backToPlayer = false
                            youTubeUrl = it
                        },
                        onReorder = { reordering = true },
                    )
                }
                AnimatedContent(
                    playlistId to picking,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                    label = "playlist",
                ) { (id, choosing) ->
                    val playlist = vm.playlists.find { it.id == id }
                    when {
                        playlist == null -> Unit
                        choosing -> SongPicker(vm, playlist, onClose = { picking = false })
                        else -> PlaylistScreen(
                            vm, playlist,
                            onBack = { playlistId = null },
                            onAddSongs = { picking = true },
                            onOpenPlayer = { expanded = true },
                            onMore = { optionsSong = it },
                            onReorder = { reordering = true },
                        )
                    }
                }
                if (reordering) {
                    val playlist = vm.playlists.find { it.id == playlistId }
                    val songs = if (playlist != null) vm.songsOf(playlist) else vm.songs
                    if (songs != null) ReorderScreen(
                        playlist?.name ?: "Todas las canciones", songs,
                        onDone = {
                            if (playlist != null) vm.reorderPlaylist(playlist.id, it) else vm.reorderLibrary(it)
                            reordering = false
                        },
                        onClose = { reordering = false },
                    )
                }
                youTubeUrl?.let {
                    key(it, videoSong?.id) {
                        YouTubeBrowser(vm, it, videoSong, covered = expanded && song != null, onClose = {
                            youTubeUrl = null
                            if (backToPlayer) expanded = true
                        })
                    }
                }
            }
            song?.let { MiniPlayer(vm, it, art, art?.accent ?: Apricot, onOpen = { expanded = true }) }
            Spacer(Modifier.navigationBarsPadding())
        }
        BackHandler(enabled = playlistId != null && !reordering) { if (picking) picking = false else playlistId = null }
        BackHandler(enabled = expanded && song != null) { expanded = false }
        AnimatedVisibility(
            visible = expanded && song != null,
            enter = slideInVertically(tween(320)) { it },
            exit = slideOutVertically(tween(260)) { it },
        ) {
            song?.let {
                PlayerScreen(
                    vm, it, art,
                    onAddToPlaylist = { sheetSong = it },
                    onMore = { optionsSong = it },
                    onVideo = { openVideo(it) },
                    onQueue = { queueOpen = true },
                    onClose = { expanded = false },
                )
            }
        }
        if (queueOpen && expanded && song != null) {
            ReorderScreen(
                "Cola de reproducción", remember { vm.queueSongs() },
                onDone = {
                    vm.reorderPlaying(it)
                    queueOpen = false
                },
                onClose = { queueOpen = false },
                current = song.id, accent = art?.accent ?: Apricot,
            )
        }
        optionsSong?.let { target ->
            val playlist = vm.playlists.find { it.id == playlistId && target.id in it.songIds }
            SongOptionsSheet(
                target, playlist,
                onAddToPlaylist = { sheetSong = target },
                onRemoveFromPlaylist = { playlist?.let { vm.removeFromPlaylist(it.id, target.id) } },
                onVideo = { openVideo(target) },
                onRename = { renamingSong = target },
                onChangeCover = { coverSong = target },
                onHide = {
                    vm.hideSong(target)
                    Toast.makeText(activity, "Quitada. La podés traer de vuelta desde Ocultas", Toast.LENGTH_LONG).show()
                },
                onDelete = { deleteFromDevice(target) },
                onDismiss = { optionsSong = null },
            )
        }
        renamingSong?.let { target ->
            RenameSongDialog(target, onDismiss = { renamingSong = null }) { title, artist ->
                vm.rename(target, title, artist)
                renamingSong = null
            }
        }
        coverSong?.let { CoverPicker(vm, it, onClose = { coverSong = null }) }
        sheetSong?.let { AddToPlaylistSheet(vm, it, onDismiss = { sheetSong = null }) }
    }
}

/** Lo que queda tapado por otra pantalla no existe para los lectores de pantalla. */
private fun Modifier.hiddenBehind(covered: Boolean) = if (covered) clearAndSetSemantics { } else this
