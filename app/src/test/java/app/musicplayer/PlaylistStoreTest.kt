package app.musicplayer

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaylistStoreTest {

    private val app = RuntimeEnvironment.getApplication()
    private val store = PlaylistStore(app)

    private fun load() = runBlocking { PlaylistStore(app).load() }

    @Test
    fun nothingSavedMeansNoPlaylists() = assertEquals(emptyList<Playlist>(), load())

    @Test
    fun savedPlaylistsAreReadBackExactly() {
        val playlists = listOf(
            Playlist(
                id = "1",
                name = "Döner \"Mix\" / 2",
                songs = setOf("Music/AC DC/T.N.T. \\ live.mp3", "loose.mp3"),
                folders = setOf(listOf("Music", "Normal"), emptyList()),
            ),
            Playlist("2", "Empty"),
        )
        store.save(playlists)
        assertEquals(playlists, load())
    }

    @Test
    fun theLastSaveWins() {
        repeat(20) { store.save(listOf(Playlist("1", "Name $it"))) }
        assertEquals("Name 19", load().single().name)
    }

    @Test
    fun aDamagedFileIsSetAside() {
        File(app.filesDir, "playlists.json").writeText("[{\"id\":")
        assertEquals(emptyList<Playlist>(), load())
        assertTrue(File(app.filesDir, "playlists.json.damaged").exists())
    }
}
