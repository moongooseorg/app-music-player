package app.musicplayer

import android.provider.MediaStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SongRepositoryTest {

    private lateinit var mediaStore: FakeMediaStore

    @Before
    fun setUp() {
        mediaStore = Robolectric.buildContentProvider(FakeMediaStore::class.java)
            .create(MediaStore.AUTHORITY).get()
    }

    private fun load() = runBlocking {
        SongRepository(RuntimeEnvironment.getApplication()).loadSongs()
    }

    @Test
    fun readsEveryField() {
        mediaStore.add(5, "The Chain", "Fleetwood Mac", "chain.mp3", folder = "Music/Normal/Fleetwood Mac/", modified = 7)
        val folder = listOf("Music", "Normal", "Fleetwood Mac")
        assertEquals(listOf(Song(5, "The Chain", "Fleetwood Mac", "chain.mp3", folder, modified = 7)), load())
    }

    @Test
    fun sortsByTitleIgnoringCase() {
        mediaStore.add(1, "banana")
        mediaStore.add(2, "Cherry")
        mediaStore.add(3, "Apple")
        assertEquals(listOf("Apple", "banana", "Cherry"), load().map(Song::title))
    }

    @Test
    fun leavesOutAudioThatIsNotMusic() {
        mediaStore.add(1, "Song")
        mediaStore.add(2, "Ringtone", isMusic = false)
        assertEquals(listOf(1L), load().map(Song::id))
    }

    @Test
    fun treatsUnknownArtistAsMissing() {
        mediaStore.add(1, "A", artist = MediaStore.UNKNOWN_STRING)
        mediaStore.add(2, "B", artist = null)
        assertEquals(listOf(null, null), load().map(Song::artist))
    }

    @Test
    fun fallsBackToFileNameWhenTitleIsMissing() {
        mediaStore.add(1, title = null, fileName = "track01.mp3")
        assertEquals("track01.mp3", load().single().title)
    }

    @Test
    fun toleratesMissingFileName() {
        mediaStore.add(1, "Song", fileName = null)
        assertEquals("", load().single().fileName)
    }

    @Test
    fun songsOutsideAnyFolderAreAtTheTopOfStorage() {
        mediaStore.add(1, "A", folder = null)
        mediaStore.add(2, "B", folder = "/")
        assertEquals(listOf(emptyList<String>(), emptyList()), load().map(Song::folder))
    }

    @Test
    fun emptyLibraryGivesNoSongs() = assertEquals(emptyList<Song>(), load())

    @Test
    fun unavailableMediaStoreGivesNoSongs() {
        mediaStore.unavailable = true
        assertEquals(emptyList<Song>(), load())
    }
}
