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
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList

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
    fun aFullDiskKeepsThePlaylistsSavedBefore() {
        val before = listOf(Playlist("1", "Before"))
        store.save(before)
        assertEquals(before, load())

        // New versions are first written to this file. Linux reports a full disk for /dev/full.
        val pending = File(app.filesDir, "playlists.json.new").toPath()
        Files.createSymbolicLink(pending, Path.of("/dev/full"))
        val errors = CopyOnWriteArrayList<Throwable>()
        val handler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> errors += error }
        try {
            store.save(listOf(Playlist("1", "After")))
            assertEquals(before, load())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(handler)
        }
        assertTrue("$errors", errors.single() is IOException)

        val after = listOf(Playlist("1", "Once there is room"))
        store.save(after)
        assertEquals(after, load())
    }

    @Test
    fun aDamagedFileIsSetAside() {
        File(app.filesDir, "playlists.json").writeText("[{\"id\":")
        assertEquals(emptyList<Playlist>(), load())
        assertTrue(File(app.filesDir, "playlists.json.damaged").exists())
    }
}
