package app.lento

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.text.Normalizer

data class Song(
    val uri: Uri,
    val title: String,
    val artist: String,
    val albumId: Long,
    val durationMs: Long,
    /** Segundos desde 1970 en que se agregó al celular. */
    val addedAt: Long = 0,
    /** Lo que dice el archivo, aunque el usuario le haya puesto otro nombre en la app. */
    val fileTitle: String = title,
    val fileArtist: String = artist,
) {
    val id: String = uri.toString()
    val searchKey: String = normalize("$title $artist")

    val renamed: Boolean get() = title != fileTitle || artist != fileArtist

    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setArtworkUri(Covers.uriOf(this) ?: ContentUris.withAppendedId(ALBUM_ART, albumId))
                .build(),
        )
        .build()
}

const val UNKNOWN_ARTIST = "Artista desconocido"

private val ALBUM_ART by lazy { "content://media/external/audio/albumart".toUri() }
private val ACCENTS = Regex("\\p{Mn}+")

/** Para que "cancion" encuentre "Canción". */
fun normalize(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()

fun loadSongs(context: Context): List<Song> {
    val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    val songs = mutableListOf<Song>()
    context.contentResolver.query(
        collection,
        arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
        ),
        "${MediaStore.Audio.Media.IS_MUSIC} != 0",
        null,
        null,
    )?.use { c ->
        while (c.moveToNext()) {
            val artist = c.getString(2)?.let(::tidy)
            songs += Song(
                uri = ContentUris.withAppendedId(collection, c.getLong(0)),
                title = tidy(c.getString(1).orEmpty()),
                artist = if (artist.isNullOrBlank() || artist == MediaStore.UNKNOWN_STRING) UNKNOWN_ARTIST else artist,
                albumId = c.getLong(3),
                durationMs = c.getLong(4),
                addedAt = c.getLong(5),
            )
        }
    }
    return songs
}

/** Nombres que el usuario les puso a las canciones. El archivo del celular no se toca. */
class SongNames(context: Context) {
    private val prefs = context.getSharedPreferences("nombres", 0)

    // Con el título del archivo, por si el celular reusa el id para otra canción.
    private fun key(song: Song) = "${song.uri.lastPathSegment}_${song.fileTitle.hashCode()}"

    fun apply(song: Song): Song {
        val saved = prefs.getString(key(song), null)?.split('\n') ?: return song
        return song.copy(title = saved[0], artist = saved.getOrElse(1) { song.artist })
    }

    fun save(song: Song) = prefs.edit { if (song.renamed) putString(key(song), "${song.title}\n${song.artist}") else remove(key(song)) }
    fun delete(song: Song) = prefs.edit { remove(key(song)) }
}
