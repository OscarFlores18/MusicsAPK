package app.lento

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Playlist(val id: String, val name: String, val songIds: List<String>)

/** Guarda las playlists en un archivo propio de la app. */
class PlaylistStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "playlists.json"))

    fun load(): List<Playlist> = runCatching {
        val array = JSONArray(file.readFully().decodeToString())
        List(array.length()) { i ->
            val o = array.getJSONObject(i)
            val songs = o.getJSONArray("songs")
            Playlist(o.getString("id"), o.getString("name"), List(songs.length()) { songs.getString(it) })
        }
    }.getOrDefault(emptyList())

    fun save(playlists: List<Playlist>) {
        val array = JSONArray()
        playlists.forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("songs", JSONArray(it.songIds)))
        }
        val out = file.startWrite()
        try {
            out.write(array.toString().encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}
