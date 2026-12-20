package app.lento

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

const val MIN_SPEED = 0.5f
const val MAX_SPEED = 2f
const val MAX_SEMITONES = 12

/** La parte más corta que se puede repetir. */
private const val MIN_LOOP_MS = 300L

/** Velocidad que corresponde a un tono cuando van juntos, como un vinilo girando más lento. */
fun speedFor(semitones: Float): Float = 2f.pow(semitones / 12f)
fun semitonesFor(speed: Float): Float = 12f * log2(speed)

data class Preset(val name: String, val semitones: Int)

val PRESETS = listOf(
    Preset("Original", 0),
    Preset("Suave", -1),
    Preset("Slowed", -2),
    Preset("Muy lento", -4),
    Preset("Nightcore", 4),
)

sealed interface LyricsState {
    data object Loading : LyricsState
    data object NotFound : LyricsState
    data object Offline : LyricsState
    data class Found(val lyrics: Lyrics) : LyricsState
}

class PlayerViewModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("ajustes", 0)

    private var deviceSongs by mutableStateOf<List<Song>?>(null)
    private var hiddenIds by mutableStateOf(prefs.getStringSet("ocultas", null).orEmpty().toSet())

    /** Canciones visibles. Es null mientras se está leyendo el celular por primera vez. */
    val songs by derivedStateOf { deviceSongs?.filter { it.id !in hiddenIds }?.inOrder(order, customOrder) }

    private val names = SongNames(app)
    var order by mutableStateOf(SongOrder.entries.find { it.name == prefs.getString("orden", null) } ?: SongOrder.TITLE)
        private set
    private var customOrder by mutableStateOf(prefs.getString("ordenPropio", null)?.split('\n').orEmpty())

    /** Las que el usuario quitó de la app pero siguen en el celular. */
    val hiddenSongs by derivedStateOf { deviceSongs.orEmpty().filter { it.id in hiddenIds } }
    var currentId by mutableStateOf<String?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    var speed by mutableFloatStateOf(prefs.getFloat("velocidad", 1f))
        private set
    var semitones by mutableFloatStateOf(
        // "tono" es de las primeras versiones, que guardaban un número entero.
        if (prefs.contains("semitonos")) prefs.getFloat("semitonos", 0f) else prefs.getInt("tono", 0).toFloat(),
    )
        private set

    /** Si es true, tono y velocidad se mueven juntos. */
    var linked by mutableStateOf(prefs.getBoolean("vinculados", true))
        private set

    private val playlistStore = PlaylistStore(app)
    var playlists by mutableStateOf(playlistStore.load())
        private set

    /** Disco girando (true) o tapa cuadrada (false) en el reproductor. */
    var vinyl by mutableStateOf(prefs.getBoolean("vinilo", true))
        private set

    private val youTubeStore = YouTubeStore(app)
    var savedVideos by mutableStateOf(youTubeStore.load())
        private set

    val musicVideos = MusicVideos(app)

    // ---- Versión nueva en GitHub ----

    private val updates = Updates(app)

    /** La versión nueva para ofrecer, o null. */
    var update by mutableStateOf<Update?>(null)
        private set

    fun skipUpdate() {
        update?.let(updates::skip)
        update = null
    }

    private val lyricsRepository = LyricsRepository(app)
    private var lyricsJob: Job? = null
    var lyrics by mutableStateOf<LyricsState>(LyricsState.Loading)
        private set

    /** Cambia con cada salto de posición, para refrescar la barra aun en pausa. */
    var seekCount by mutableIntStateOf(0)
        private set

    private val songsById by derivedStateOf { songs.orEmpty().associateBy { it.id } }
    val current by derivedStateOf { songsById[currentId] }

    private var soundJob: Job? = null
    private var controller: MediaController? = null
    private val controllerFuture = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java)),
    ).buildAsync()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            seekCount++
        }

        override fun onPlayerError(error: PlaybackException) {
            Toast.makeText(app, "No se pudo reproducir esta canción", Toast.LENGTH_SHORT).show()
        }
    }

    init {
        Covers.init(app)
        viewModelScope.launch { update = withContext(Dispatchers.IO) { updates.check() } }
        if (linked) syncLinked()
        // Al empezar una canción sin tapa, se busca la de su álbum.
        viewModelScope.launch {
            snapshotFlow { current }.filterNotNull().distinctUntilChangedBy { it.id }.collectLatest { song ->
                findCover(song)
            }
        }
        controllerFuture.addListener({
            if (controllerFuture.isCancelled) return@addListener
            controller = runCatching { controllerFuture.get() }.getOrNull()?.also {
                it.addListener(listener)
                sync(it)
            }
            applyParameters()
        }, ContextCompat.getMainExecutor(app))
    }

    private fun sync(player: Player) {
        val id = player.currentMediaItem?.mediaId
        // El loop es de una canción: al pasar a otra se quita.
        if (id != currentId) clearLoop()
        currentId = id
        isPlaying = player.isPlaying
        shuffle = player.shuffleModeEnabled
        repeatMode = player.repeatMode
    }

    fun refreshSongs() {
        viewModelScope.launch {
            deviceSongs = withContext(Dispatchers.IO) { loadSongs(app).map(names::apply) }
        }
    }

    val position: Long get() = controller?.currentPosition ?: 0L

    fun play(list: List<Song>, index: Int) {
        val c = controller ?: return
        c.setMediaItems(list.map(Song::toMediaItem), index, 0L)
        c.prepare()
        c.play()
    }

    fun playShuffled(list: List<Song>) {
        if (list.isEmpty()) return
        controller?.shuffleModeEnabled = true
        play(list, list.indices.random())
    }

    fun playInOrder(list: List<Song>) {
        controller?.shuffleModeEnabled = false
        play(list, 0)
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            c.play()
        }
    }

    fun pause() {
        controller?.pause()
    }

    fun resume() {
        controller?.play()
    }

    fun next() {
        controller?.seekToNext()
    }

    fun previous() {
        controller?.seekToPrevious()
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
    }

    fun toggleShuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun changeSpeed(value: Float) {
        val s = (value.coerceIn(MIN_SPEED, MAX_SPEED) * 100).roundToInt() / 100f
        setSound(s, if (linked) semitonesFor(s) else semitones)
    }

    fun changeSemitones(value: Float) {
        val t = value.roundToInt().coerceIn(-MAX_SEMITONES, MAX_SEMITONES).toFloat()
        setSound(if (linked) speedFor(t) else speed, t)
    }

    /** Va al semitono entero siguiente, aunque el tono actual tenga decimales. */
    fun stepSemitones(direction: Int) {
        changeSemitones(if (direction > 0) floor(semitones + 0.01f) + 1 else ceil(semitones - 0.01f) - 1)
    }

    fun applyPreset(preset: Preset) = setSound(speedFor(preset.semitones.toFloat()), preset.semitones.toFloat())

    fun isActive(preset: Preset): Boolean =
        abs(semitones - preset.semitones) < 0.01f && abs(speed - speedFor(preset.semitones.toFloat())) < 0.005f

    fun toggleLinked() {
        linked = !linked
        prefs.edit { putBoolean("vinculados", linked) }
        if (linked) syncLinked()
    }

    /** Al vincular manda el tono, salvo que solo se hubiera tocado la velocidad. */
    private fun syncLinked() {
        if (semitones != 0f) setSound(speedFor(semitones), semitones) else setSound(speed, semitonesFor(speed))
    }

    private fun setSound(newSpeed: Float, newSemitones: Float) {
        if (newSpeed == speed && newSemitones == semitones) return
        speed = newSpeed
        semitones = newSemitones
        prefs.edit { putFloat("velocidad", newSpeed).putFloat("semitonos", newSemitones) }
        // Al arrastrar la barra llegan decenas de cambios por segundo: alcanza con mandar el último cada tanto.
        if (soundJob?.isActive == true) return
        soundJob = viewModelScope.launch {
            delay(60)
            applyParameters()
        }
    }

    private fun applyParameters() {
        controller?.playbackParameters = PlaybackParameters(speed, speedFor(semitones))
    }

    fun toggleVinyl() {
        vinyl = !vinyl
        prefs.edit { putBoolean("vinilo", vinyl) }
    }

    // ---- Tapas ----

    /** null si no hay conexión. La tapa original de la canción va primera. */
    suspend fun searchCovers(song: Song, query: String): List<CoverResult>? = withContext(Dispatchers.IO) {
        try {
            Covers.options(song, query)
        } catch (_: IOException) {
            null
        }
    }

    suspend fun setCover(song: Song, result: CoverResult): Boolean =
        withContext(Dispatchers.IO) { Covers.save(song, result) }.also { if (it) onCoverChanged(song) }

    suspend fun setCover(song: Song, image: Uri): Boolean =
        withContext(Dispatchers.IO) { Covers.save(app, song, image) }.also { if (it) onCoverChanged(song) }

    suspend fun restoreCover(song: Song) {
        withContext(Dispatchers.IO) { Covers.restoreOriginal(song) }
        onCoverChanged(song)
    }

    private suspend fun findCover(song: Song) {
        val found = withContext(Dispatchers.IO) { Covers.needsSearch(app, song) && Covers.findAndSave(song) }
        if (found) onCoverChanged(song)
    }

    private fun onCoverChanged(song: Song) {
        Covers.notifyChanged(song)
        refreshInQueue(song)
    }

    /** Actualiza la notificación sin cortar la música. */
    private fun refreshInQueue(old: Song) {
        val c = controller ?: return
        val song = songsById[old.id] ?: old
        for (i in 0 until c.mediaItemCount) {
            if (c.getMediaItemAt(i).mediaId == song.id) c.replaceMediaItem(i, song.toMediaItem())
        }
    }

    // ---- Loop A-B ----

    var loopA by mutableStateOf<Long?>(null)
        private set
    var loopB by mutableStateOf<Long?>(null)
        private set
    private var loopJob: Job? = null

    suspend fun waveform(song: Song): ByteArray? = Waveforms.load(app, song)

    /** Marca el comienzo de la parte a repetir donde está sonando ahora. */
    fun setLoopA(at: Long = position) {
        loopA = at.coerceAtLeast(0)
        if ((loopB ?: Long.MAX_VALUE) <= at + MIN_LOOP_MS) loopB = null
        startLoop()
    }

    /** Marca el final y empieza a repetir. Sin A, se repite desde el principio. */
    fun setLoopB(at: Long = position) {
        val a = loopA ?: 0L
        if (at <= a + MIN_LOOP_MS) return
        loopA = a
        loopB = at
        startLoop()
        seekTo(a)
    }

    fun clearLoop() {
        loopA = null
        loopB = null
        loopJob?.cancel()
    }

    private fun startLoop() {
        loopJob?.cancel()
        val a = loopA ?: return
        val b = loopB ?: return
        loopJob = viewModelScope.launch {
            while (true) {
                val c = controller ?: break
                val now = c.currentPosition
                if (now >= b) c.seekTo(a)
                // Se despierta justo antes de llegar a B, para que el salto sea preciso.
                val wait = if (c.isPlaying) ((b - now) / c.playbackParameters.speed).toLong() else 250L
                delay(wait.coerceIn(8, 250))
            }
        }
    }

    // ---- Traducción de la letra ----

    var translateLyrics by mutableStateOf(prefs.getBoolean("traducir", false))
        private set
    var translation by mutableStateOf<TranslationState>(TranslationState.Off)
        private set
    private val translator by lazy { LyricsTranslator(app) }

    fun toggleTranslation() {
        translateLyrics = !translateLyrics
        prefs.edit { putBoolean("traducir", translateLyrics) }
    }

    /** La llama la pantalla de la letra cada vez que cambia la letra o se prende la traducción. */
    suspend fun translate(song: Song, lyrics: Lyrics?) {
        if (!translateLyrics || lyrics == null || lyrics.text.isBlank()) {
            translation = TranslationState.Off
            return
        }
        translation = TranslationState.Working
        translation = translator.translate(song, lyrics) { translation = it }
    }

    // ---- Nombre y orden ----

    /** Cambia el nombre solo dentro de la app. Vacío vuelve al del archivo. */
    fun rename(song: Song, title: String, artist: String) {
        val renamed = song.copy(title = title.trim().ifEmpty { song.fileTitle }, artist = artist.trim().ifEmpty { song.fileArtist })
        if (renamed == song) return
        names.save(renamed)
        val before = songs.orEmpty().map { it.id }
        deviceSongs = deviceSongs?.map { if (it.id == song.id) renamed else it }
        refreshInQueue(renamed)
        reorderQueue(before, songs.orEmpty().map { it.id })
        viewModelScope.launch {
            withContext(Dispatchers.IO) { Covers.searchAgain(renamed) }
            findCover(renamed)
        }
    }

    fun sortBy(value: SongOrder) {
        val before = songs.orEmpty().map { it.id }
        // La primera vez, "a mi manera" arranca del orden que se estaba viendo.
        if (value == SongOrder.CUSTOM && customOrder.isEmpty()) saveCustomOrder(before)
        order = value
        prefs.edit { putString("orden", value.name) }
        reorderQueue(before, songs.orEmpty().map { it.id })
    }

    fun reorderLibrary(ids: List<String>) {
        val before = songs.orEmpty().map { it.id }
        // Las ocultas conservan su lugar, por si se restauran.
        val all = deviceSongs.orEmpty().inOrder(order, customOrder).map { it.id }
        saveCustomOrder(mergeOrder(all, ids))
        order = SongOrder.CUSTOM
        prefs.edit { putString("orden", order.name) }
        reorderQueue(before, ids)
    }

    private fun saveCustomOrder(ids: List<String>) {
        customOrder = ids
        prefs.edit { putString("ordenPropio", ids.joinToString("\n")) }
    }

    fun reorderPlaylist(id: String, ids: List<String>) {
        val playlist = playlists.find { it.id == id } ?: return
        val before = songsOf(playlist).map { it.id }
        editPlaylist(id) { it.copy(songIds = mergeOrder(it.songIds, ids)) }
        // Si está sonando esta playlist (aunque sea en aleatorio), sigue con el orden nuevo.
        val c = controller ?: return
        val queue = List(c.mediaItemCount) { c.getMediaItemAt(it).mediaId }
        if (queue.size == before.size && queue.toSet() == before.toSet()) reorderPlaying(ids)
    }

    /** Si está sonando justo esa lista, lo que sigue respeta el orden nuevo. La canción actual no se corta. */
    private fun reorderQueue(before: List<String>, after: List<String>) {
        val c = controller ?: return
        val queue = MutableList(c.mediaItemCount) { c.getMediaItemAt(it).mediaId }
        if (queue != before || before.size != after.size || before == after) return
        moveQueue(c, queue, after)
    }

    /** Lo que va a sonar, en el orden en que va a sonar (también con aleatorio). */
    fun queueSongs(): List<Song> {
        val c = controller ?: return emptyList()
        val timeline = c.currentTimeline
        if (timeline.isEmpty) return emptyList()
        val out = ArrayList<Song>()
        var i = timeline.getFirstWindowIndex(c.shuffleModeEnabled)
        while (i != C.INDEX_UNSET) {
            songsById[c.getMediaItemAt(i).mediaId]?.let(out::add)
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        }
        return out
    }

    /** Cambia el orden de lo que está sonando, sin cortar la canción actual. */
    fun reorderPlaying(ids: List<String>) {
        val c = controller ?: return
        val queue = MutableList(c.mediaItemCount) { c.getMediaItemAt(it).mediaId }
        if (queue.toSet().size != queue.size || queue.sorted() != ids.sorted()) return
        // El orden que eligió el usuario reemplaza al aleatorio.
        if (c.shuffleModeEnabled) c.shuffleModeEnabled = false
        moveQueue(c, queue, ids)
    }

    private fun moveQueue(c: MediaController, queue: MutableList<String>, after: List<String>) {
        for (i in after.indices) {
            while (queue[i] != after[i]) {
                // Si solo se bajó esta canción alcanza con moverla a ella; si no, se trae la que va acá.
                val down = queue[i + 1] == after[i]
                val from = if (down) i else queue.indexOf(after[i])
                val to = if (down) after.indexOf(queue[i]) else i
                c.moveMediaItem(from, to)
                queue.add(to, queue.removeAt(from))
            }
        }
    }

    // ---- YouTube ----

    fun saveVideo(id: String, pageTitle: String) {
        if (savedVideos.any { it.id == id }) return
        updateVideos(listOf(SavedVideo(id, pageTitle.ifBlank { "Video de YouTube" }, "")) + savedVideos)
        // Después se completa con el título exacto y el canal.
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { fetchVideoInfo(id) } ?: return@launch
            updateVideos(savedVideos.map { if (it.id == id) info else it })
        }
    }

    fun removeVideo(id: String) = updateVideos(savedVideos.filter { it.id != id })

    private fun updateVideos(value: List<SavedVideo>) {
        savedVideos = value
        runCatching { youTubeStore.save(value) }.onFailure {
            Toast.makeText(app, "No se pudo guardar el video", Toast.LENGTH_LONG).show()
        }
    }

    // ---- Quitar canciones ----

    /** La saca de la app sin tocar el archivo. En las playlists vuelve a aparecer si se restaura. */
    fun hideSong(song: Song) {
        removeFromQueue(song)
        saveHidden(hiddenIds + song.id)
    }

    fun restoreSong(song: Song) = saveHidden(hiddenIds - song.id)

    private fun saveHidden(ids: Set<String>) {
        hiddenIds = ids
        prefs.edit { putStringSet("ocultas", ids) }
    }

    /** Se llama cuando Android ya borró el archivo: limpia todo lo que quedaba de esa canción. */
    fun onSongDeleted(song: Song) {
        removeFromQueue(song)
        deviceSongs = deviceSongs?.filter { it.id != song.id }
        if (song.id in hiddenIds) saveHidden(hiddenIds - song.id)
        if (playlists.any { song.id in it.songIds }) {
            updatePlaylists(playlists.map { it.copy(songIds = it.songIds - song.id) })
        }
        musicVideos.forget(song)
        names.delete(song)
        Waveforms.delete(app, song)
        viewModelScope.launch(Dispatchers.IO) {
            lyricsRepository.delete(song)
            Covers.delete(song)
        }
    }

    private fun removeFromQueue(song: Song) {
        val c = controller ?: return
        for (i in c.mediaItemCount - 1 downTo 0) {
            if (c.getMediaItemAt(i).mediaId == song.id) c.removeMediaItem(i)
        }
    }

    // ---- Playlists ----

    fun songsOf(playlist: Playlist): List<Song> {
        val byId = songsById
        return playlist.songIds.mapNotNull { byId[it] }
    }

    fun createPlaylist(name: String, songIds: List<String> = emptyList()): String {
        val id = UUID.randomUUID().toString()
        updatePlaylists(playlists + Playlist(id, name.trim(), songIds))
        return id
    }

    fun renamePlaylist(id: String, name: String) = editPlaylist(id) { it.copy(name = name.trim()) }

    fun deletePlaylist(id: String) = updatePlaylists(playlists.filter { it.id != id })

    fun addToPlaylist(id: String, songIds: Collection<String>) =
        editPlaylist(id) { it.copy(songIds = (it.songIds + songIds).distinct()) }

    fun removeFromPlaylist(id: String, songId: String) = editPlaylist(id) { it.copy(songIds = it.songIds - songId) }

    private fun editPlaylist(id: String, change: (Playlist) -> Playlist) =
        updatePlaylists(playlists.map { if (it.id == id) change(it) else it })

    private fun updatePlaylists(value: List<Playlist>) {
        playlists = value
        runCatching { playlistStore.save(value) }.onFailure {
            Toast.makeText(app, "No se pudo guardar la playlist", Toast.LENGTH_LONG).show()
        }
    }

    // ---- Letras ----

    fun loadLyrics(song: Song) {
        lyricsJob?.cancel()
        lyrics = LyricsState.Loading
        lyricsJob = viewModelScope.launch {
            lyrics = withContext(Dispatchers.IO) {
                try {
                    val saved = lyricsRepository.saved(song)
                    // Las que eligió sola una versión vieja y quedaron sin tiempos se buscan de nuevo:
                    // ahora puede aparecer la sincronizada.
                    val retry = saved == null || (saved.source == null && !saved.synced && saved.text.isNotBlank())
                    val found = if (!retry) saved else {
                        lyricsRepository.find(song) { Waveforms.load(app, song) }
                            ?.takeIf { saved == null || it.synced }
                            ?.also { lyricsRepository.save(song, it) }
                            ?: saved
                    }
                    if (found == null || found.lines.isEmpty()) LyricsState.NotFound else LyricsState.Found(found)
                } catch (_: IOException) {
                    LyricsState.Offline
                }
            }
        }
    }

    /** null si no hay conexión. */
    suspend fun searchLyrics(query: String): List<LyricsResult>? = withContext(Dispatchers.IO) {
        try {
            lyricsRepository.search(query)
        } catch (_: IOException) {
            null
        }
    }

    /** Con un texto vacío la letra se quita y no se vuelve a buscar sola. */
    fun setLyrics(song: Song, value: Lyrics) {
        lyricsJob?.cancel()
        lyrics = if (value.lines.isEmpty()) LyricsState.NotFound else LyricsState.Found(value)
        viewModelScope.launch(Dispatchers.IO) { runCatching { lyricsRepository.save(song, value) } }
    }

    override fun onCleared() {
        MediaController.releaseFuture(controllerFuture)
    }
}
