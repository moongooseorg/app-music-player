package app.musicplayer

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/** Keeps the playlists in a file in the app's private storage. */
class PlaylistStore(context: Context) {

    private val location = File(context.filesDir, "playlists.json")
    private val file = AtomicFile(location)

    suspend fun load(): List<Playlist> = withContext(queue) {
        try {
            val playlists = JSONArray(file.readFully().decodeToString())
            (0 until playlists.length()).map { playlists.getJSONObject(it).toPlaylist() }
        } catch (_: FileNotFoundException) {
            emptyList()
        } catch (_: JSONException) {
            // Set aside rather than overwritten by the next save.
            location.renameTo(File(location.path + ".damaged"))
            emptyList()
        }
    }

    /** Finishes even when the screen that asked for it is closed. */
    fun save(playlists: List<Playlist>) {
        scope.launch {
            val json = JSONArray(playlists.map(Playlist::toJson)).toString()
            val stream = file.startWrite()
            try {
                stream.write(json.encodeToByteArray())
                file.finishWrite(stream)
            } catch (e: java.io.IOException) {
                file.failWrite(stream)
                throw e
            }
        }
    }

    private companion object {
        /** Shared, and one at a time, so that a load always sees the saves made before it. */
        @OptIn(ExperimentalCoroutinesApi::class)
        val queue = Dispatchers.IO.limitedParallelism(1)
        val scope = CoroutineScope(SupervisorJob() + queue)
    }
}

private fun Playlist.toJson() = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("songs", JSONArray(songs))
    .put("folders", JSONArray(folders.map { it.joinToString("/") }))

private fun JSONObject.toPlaylist() = Playlist(
    id = getString("id"),
    name = getString("name"),
    songs = getJSONArray("songs").strings().toSet(),
    folders = getJSONArray("folders").strings().map(::folderPath).toSet(),
)

private fun JSONArray.strings(): List<String> = (0 until length()).map(::getString)
