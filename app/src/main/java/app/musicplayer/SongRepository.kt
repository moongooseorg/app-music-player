package app.musicplayer

import android.content.Context
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SongRepository(private val context: Context) {

    suspend fun loadSongs(): List<Song> = withContext(Dispatchers.IO) {
        val columns = arrayOf(
            Media._ID,
            Media.TITLE,
            Media.ARTIST,
            Media.DISPLAY_NAME,
            Media.RELATIVE_PATH,
            Media.SIZE,
            Media.DATE_MODIFIED,
        )
        val songs = mutableListOf<Song>()
        context.contentResolver.query(
            Media.EXTERNAL_CONTENT_URI,
            columns,
            "${Media.IS_MUSIC} != 0",
            null,
            "${Media.TITLE} COLLATE NOCASE ASC",
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val fileName = cursor.getString(3).orEmpty()
                songs += Song(
                    id = cursor.getLong(0),
                    title = cursor.getString(1) ?: fileName,
                    artist = cursor.getString(2)?.takeIf { it != MediaStore.UNKNOWN_STRING },
                    fileName = fileName,
                    folder = folderPath(cursor.getString(4).orEmpty()),
                    size = cursor.getLong(5),
                    modified = cursor.getLong(6),
                )
            }
        }
        songs
    }
}
