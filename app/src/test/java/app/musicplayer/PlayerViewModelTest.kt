package app.musicplayer

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerViewModelTest {

    private lateinit var phone: FakePhone
    private lateinit var viewModel: PlayerViewModel
    private val store = ViewModelStore()

    @Before
    fun setUp() {
        phone = FakePhone()
        viewModel = ViewModelProvider(
            store,
            ViewModelProvider.AndroidViewModelFactory(phone.app),
        )[PlayerViewModel::class.java]
    }

    @After
    fun tearDown() {
        store.clear()
        phone.service.destroy()
        idleMain()
    }

    private val state get() = viewModel.player.value
    private val library get() = viewModel.songs.value.orEmpty()

    private fun connect() =
        waitUntil("the service is connected") { phone.service.get().sessions.isNotEmpty() }

    private fun loadLibrary(count: Int = 5) {
        repeat(count) { phone.mediaStore.add(it + 1L, "Song ${it + 1}", "Artist ${it + 1}") }
        viewModel.loadSongs()
        waitUntil("the library is loaded") { viewModel.results.value.size == count }
        connect()
        idleMain()
    }

    private fun playInOrder(index: Int) {
        viewModel.toggleShuffle()
        waitUntil("shuffle is off") { !phone.player.shuffleModeEnabled }
        viewModel.play(library[index])
        waitUntil("the song is playing") { phone.player.isPlaying && state.showPause }
    }

    @Test
    fun startsWithNothingLoadedOrPlaying() {
        assertNull(viewModel.songs.value)
        assertEquals(PlayerState(), state)
        assertTrue(state.shuffle)
        assertFalse(state.showPause)
    }

    @Test
    fun buttonsDoNothingBeforeTheServiceConnects() {
        viewModel.play(Song(1, "Song", null, "1.mp3"))
        viewModel.togglePlay()
        viewModel.next()
        viewModel.previous()
        viewModel.restart()
        viewModel.seekTo(5_000)
        viewModel.toggleShuffle()
        assertEquals(PlayerState(), state)
        assertEquals(Progress(), viewModel.progress.value)
    }

    @Test
    fun searchFiltersTheLibraryAndClearingRestoresIt() {
        loadLibrary()
        viewModel.search("song (2|4)")
        waitUntil("results are filtered") { viewModel.results.value.map(Song::id) == listOf(2L, 4L) }
        assertEquals("song (2|4)", viewModel.query.value)

        viewModel.search("")
        waitUntil("results are restored") { viewModel.results.value.size == 5 }
    }

    @Test
    fun reloadingPicksUpNewSongs() {
        loadLibrary()
        phone.mediaStore.add(6, "Song 6")
        viewModel.loadSongs()
        waitUntil("the new song appears") { viewModel.results.value.size == 6 }
    }

    @Test
    fun playingASongShowsItAndQueuesTheWholeLibrary() {
        loadLibrary()
        viewModel.search("song 3")
        waitUntil("results are filtered") { viewModel.results.value.size == 1 }

        viewModel.play(viewModel.results.value.single())
        waitUntil("the song is playing") { phone.player.isPlaying && state.showPause }

        assertEquals(PlayerState(3, "Song 3", "Artist 3", showPause = true, shuffle = true), state)
        assertEquals(5, phone.player.mediaItemCount)
    }

    @Test
    fun playingASongThatIsNoLongerInTheLibraryDoesNothing() {
        loadLibrary()
        viewModel.play(Song(99, "Gone", null, "gone.mp3"))
        idleMain()
        assertEquals(0, phone.player.mediaItemCount)
    }

    @Test
    fun playButtonWithoutShuffleStartsTheFirstSong() {
        loadLibrary()
        viewModel.toggleShuffle()
        waitUntil("shuffle is off") { !state.shuffle && !phone.player.shuffleModeEnabled }
        viewModel.togglePlay()
        waitUntil("the first song is playing") { state.songId == 1L && phone.player.isPlaying }
    }

    @Test
    fun playButtonWithShuffleStartsASong() {
        loadLibrary()
        viewModel.togglePlay()
        waitUntil("a song is playing") { state.songId in 1L..5L && phone.player.isPlaying }
    }

    @Test
    fun playButtonWithAnEmptyLibraryDoesNothing() {
        loadLibrary(count = 0)
        viewModel.togglePlay()
        idleMain()
        assertEquals(0, phone.player.mediaItemCount)
        assertFalse(state.showPause)
    }

    @Test
    fun playButtonPausesAndResumes() {
        loadLibrary()
        playInOrder(0)
        viewModel.togglePlay()
        waitUntil("playback pauses") { !phone.player.playWhenReady && !state.showPause }
        viewModel.togglePlay()
        waitUntil("playback resumes") { phone.player.playWhenReady && state.showPause }
        assertEquals(1L, state.songId)
    }

    @Test
    fun nextAndPreviousMoveThroughTheQueue() {
        loadLibrary()
        playInOrder(1)
        viewModel.next()
        waitUntil("the next song is shown") { state.songId == 3L && state.title == "Song 3" }
        waitUntil("the service follows") { phone.player.currentMediaItemIndex == 2 }
        viewModel.previous()
        waitUntil("the previous song is shown") { state.songId == 2L && state.title == "Song 2" }
    }

    @Test
    fun restartReturnsToTheStartOfTheSameSong() {
        loadLibrary()
        playInOrder(1)
        phone.player.seekTo(30_000)
        waitUntil("the seek lands") { phone.player.currentPosition >= 30_000 }
        viewModel.restart()
        waitUntil("the song restarts") { phone.player.currentPosition < 1_000 }
        assertEquals(1, phone.player.currentMediaItemIndex)
    }

    @Test
    fun shuffleTogglesOffAndOn() {
        loadLibrary()
        viewModel.toggleShuffle()
        waitUntil("shuffle is off") { !state.shuffle && !phone.player.shuffleModeEnabled }
        viewModel.toggleShuffle()
        waitUntil("shuffle is on") { state.shuffle && phone.player.shuffleModeEnabled }
    }

    @Test
    fun seekingMovesPlaybackAndProgressEvenWhilePaused() {
        loadLibrary()
        playInOrder(1)
        viewModel.togglePlay()
        waitUntil("playback pauses") { !phone.player.playWhenReady }
        viewModel.seekTo(45_000)
        assertEquals(Progress(45_000, 60_000), viewModel.progress.value)
        waitUntil("the service follows") { phone.player.currentPosition == 45_000L }
        assertEquals(1, phone.player.currentMediaItemIndex)
    }
}
