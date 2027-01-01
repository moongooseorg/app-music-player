package app.musicplayer

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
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
import java.util.concurrent.CountDownLatch

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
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
        viewModel.playFolder(emptyList())
        viewModel.play(library[index])
        waitUntil("the song is playing") {
            phone.player.isPlaying && phone.player.currentMediaItemIndex == index &&
                state.showPause && state.songId == library[index].id
        }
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
        viewModel.seekTo(5_000)
        viewModel.toggleShuffle()
        viewModel.toggleRepeatOne()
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
    fun playingASongFoundBySearchShowsItAndQueuesOnlyIt() {
        loadLibrary()
        viewModel.search("song 3")
        waitUntil("results are filtered") { viewModel.results.value.size == 1 }

        viewModel.play(viewModel.results.value.single())
        waitUntil("the song is playing") { phone.player.isPlaying && state.showPause }

        assertEquals(PlayerState(3, "Song 3", "Artist 3", showPause = true, shuffle = true), state)
        assertEquals(setOf(3L), queuedIds())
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
    fun playButtonWithShuffleStartsWithASongNotHeardRecently() {
        loadLibrary()
        phone.history.change { ListeningSessions(listOf(setOf(1, 2), setOf(3, 5))) }
        viewModel.togglePlay()
        waitUntil("a song is playing") { phone.player.isPlaying }
        assertEquals("4", phone.player.currentMediaItem?.mediaId)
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
    fun previousReturnsToTheStartOfTheSameSong() {
        loadLibrary()
        playInOrder(1)
        phone.player.seekTo(30_000)
        waitUntil("the seek lands") { phone.player.currentPosition >= 30_000 }
        viewModel.previous()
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

    private fun loadFolders() {
        phone.mediaStore.add(1, "Halo Theme", folder = "Music/Game/")
        phone.mediaStore.add(2, "Numb", folder = "Music/Normal/Linkin Park/")
        phone.mediaStore.add(3, "Somewhere I Belong", folder = "Music/Normal/Linkin Park/")
        phone.mediaStore.add(4, "The Chain", folder = "Music/Normal/Fleetwood Mac/")
        phone.mediaStore.add(5, "Voice Memo", folder = "Download/")
        viewModel.loadSongs()
        waitUntil("the folders are loaded") { viewModel.openFolder.value != null }
        connect()
        idleMain()
    }

    private val linkinPark = listOf("Music", "Normal", "Linkin Park")

    private fun queuedIds() = (0 until phone.player.mediaItemCount)
        .map { phone.player.getMediaItemAt(it).mediaId.toLong() }.toSet()

    private fun open(path: FolderPath) {
        viewModel.openFolder(path)
        waitUntil("the folder is open") { viewModel.openFolder.value?.path == path }
    }

    @Test
    fun opensInTheMusicFolder() {
        loadFolders()
        val contents = viewModel.openFolder.value!!
        assertEquals(listOf("Music"), contents.path)
        assertEquals(listOf("Game", "Normal"), contents.folders.map(Folder::name))
    }

    @Test
    fun playingAFolderQueuesOnlyTheSongsWithinIt() {
        loadFolders()
        viewModel.playFolder(linkinPark)
        waitUntil("the folder is playing") { phone.player.isPlaying }
        assertEquals(setOf(2L, 3L), queuedIds())

        viewModel.playFolder(listOf("Music", "Normal"))
        waitUntil("subfolders are included") { queuedIds() == setOf(2L, 3L, 4L) }
    }

    @Test
    fun playingAFolderWithoutShuffleStartsAtItsFirstSong() {
        loadFolders()
        viewModel.toggleShuffle()
        viewModel.playFolder(linkinPark)
        waitUntil("the first song is playing") { phone.player.isPlaying && state.songId == 2L }
        assertEquals(0, phone.player.currentMediaItemIndex)
    }

    @Test
    fun playingAFolderWithoutSongsDoesNothing() {
        loadFolders()
        viewModel.playFolder(listOf("Music", "Empty"))
        idleMain()
        assertEquals(0, phone.player.mediaItemCount)
    }

    @Test
    fun choosingASongInTheQueueKeepsTheQueueWhateverFolderIsOpen() {
        loadFolders()
        viewModel.playFolder(listOf("Music"))
        waitUntil("the folder is playing") { phone.player.isPlaying }
        open(linkinPark)
        for (id in listOf(3L, 2L, 3L)) {
            viewModel.play(library.first { it.id == id })
            waitUntil("the song is playing") {
                phone.player.isPlaying && phone.player.currentMediaItem?.mediaId == "$id"
            }
            assertEquals(setOf(1L, 2L, 3L, 4L), queuedIds())
        }
    }

    @Test
    fun choosingASongInAPausedQueueStartsIt() {
        loadLibrary()
        playInOrder(0)
        viewModel.togglePlay()
        waitUntil("playback pauses") { !phone.player.playWhenReady }
        viewModel.play(library[3])
        waitUntil("the song is playing") {
            phone.player.isPlaying && phone.player.currentMediaItemIndex == 3
        }
        assertEquals(5, phone.player.mediaItemCount)
    }

    @Test
    fun choosingASongOutsideTheQueueQueuesOnlyThatSong() {
        loadFolders()
        viewModel.playFolder(linkinPark)
        waitUntil("the folder is playing") { phone.player.isPlaying }
        viewModel.play(library.first { it.id == 1L })
        waitUntil("the song is playing") { phone.player.isPlaying && state.songId == 1L }
        assertEquals(setOf(1L), queuedIds())
    }

    @Test
    fun playButtonStartsTheOpenFolder() {
        loadFolders()
        open(linkinPark)
        viewModel.togglePlay()
        waitUntil("the folder is playing") { phone.player.isPlaying }
        assertEquals(setOf(2L, 3L), queuedIds())
    }

    @Test
    fun reloadingKeepsTheOpenFolder() {
        loadFolders()
        open(linkinPark)
        phone.mediaStore.add(6, "Faint", folder = "Music/Normal/Linkin Park/")
        viewModel.loadSongs()
        waitUntil("the new song appears") { viewModel.openFolder.value?.songs?.size == 3 }
        assertEquals(linkinPark, viewModel.openFolder.value?.path)
    }

    private fun repeatOne() {
        viewModel.toggleRepeatOne()
        waitUntil("repeat is on") {
            state.repeatOne && phone.player.repeatMode == Player.REPEAT_MODE_ONE
        }
    }

    @Test
    fun repeatOnePlaysTheSameSongAgainWhenItEnds() {
        loadLibrary()
        playInOrder(1)
        repeatOne()
        phone.player.seekTo(59_500)
        waitUntil("the seek lands") { phone.player.currentPosition >= 59_500 }
        waitUntil("the song starts over") { phone.player.currentPosition in 1..5_000 }
        assertEquals(1, phone.player.currentMediaItemIndex)
        assertTrue(phone.player.isPlaying)
    }

    @Test
    fun turningRepeatOffLetsTheNextSongPlay() {
        loadLibrary()
        playInOrder(1)
        repeatOne()
        viewModel.toggleRepeatOne()
        waitUntil("repeat is off") {
            !state.repeatOne && phone.player.repeatMode == Player.REPEAT_MODE_OFF
        }
        phone.player.seekTo(59_500)
        waitUntil("the next song plays") { phone.player.currentMediaItemIndex == 2 }
    }

    @Test
    fun nextAndPreviousStillChangeSongsWhileRepeating() {
        loadLibrary()
        playInOrder(1)
        repeatOne()
        viewModel.next()
        waitUntil("the next song is current") { phone.player.currentMediaItemIndex == 2 }
        viewModel.previous()
        waitUntil("the previous song is current") { phone.player.currentMediaItemIndex == 1 }
        assertTrue(state.repeatOne)
    }

    /** A playlist with one linked folder and one single song: songs 1, 2 and 3. */
    private fun createMix(): String {
        waitUntil("the playlists are loaded") { viewModel.playlists.value != null }
        val id = viewModel.createPlaylist("Mix")!!
        viewModel.changePlaylist(id) { it.withFolder(linkinPark) }
        viewModel.changePlaylist(id) { it.withSong(library.first { song -> song.id == 1L }.path) }
        return id
    }

    private fun openPlaylist(id: String) {
        viewModel.openPlaylist(id)
        waitUntil("the playlist is open") { viewModel.openFolder.value?.playlist?.id == id }
    }

    @Test
    fun playlistsAreListedOnlyInTheOpeningFolder() {
        loadFolders()
        val id = createMix()
        waitUntil("the playlist is listed with its song count") {
            viewModel.openFolder.value?.playlists == listOf(PlaylistSummary(id, "Mix", 3))
        }
        open(linkinPark)
        assertEquals(emptyList<PlaylistSummary>(), viewModel.openFolder.value?.playlists)
    }

    @Test
    fun openingAPlaylistShowsAllItsSongsByTitle() {
        loadFolders()
        openPlaylist(createMix())
        assertEquals(
            listOf("Halo Theme", "Numb", "Somewhere I Belong"),
            viewModel.openFolder.value?.songs?.map(Song::title),
        )
    }

    @Test
    fun playingAPlaylistQueuesOnlyItsSongs() {
        loadFolders()
        viewModel.playPlaylist(createMix())
        waitUntil("the playlist is playing") { phone.player.isPlaying }
        assertEquals(setOf(1L, 2L, 3L), queuedIds())
    }

    @Test
    fun revealingTheCurrentSongLeavesThePlaylistForItsFolder() {
        loadFolders()
        viewModel.revealCurrentSong()
        assertNull(viewModel.songToReveal.value)

        openPlaylist(createMix())
        val song = viewModel.openFolder.value!!.songs.first { it.folder != listOf("Music") }
        viewModel.play(song)
        waitUntil("the song is current") { state.songId == song.id }
        viewModel.revealCurrentSong()
        waitUntil("the song's folder is open") {
            viewModel.openFolder.value?.run { playlist == null && path == song.folder } == true
        }
        assertEquals(song.id, viewModel.songToReveal.value)

        viewModel.openFolder(listOf("Music"))
        assertNull(viewModel.songToReveal.value)
    }

    @Test
    fun choosingASongInAnOpenPlaylistThatIsNotPlayingQueuesOnlyThatSong() {
        loadFolders()
        openPlaylist(createMix())
        viewModel.play(library.first { it.id == 3L })
        waitUntil("the song is playing") { phone.player.isPlaying && state.songId == 3L }
        assertEquals(setOf(3L), queuedIds())
    }

    @Test
    fun playButtonStartsTheOpenPlaylist() {
        loadFolders()
        openPlaylist(createMix())
        viewModel.togglePlay()
        waitUntil("the playlist is playing") { phone.player.isPlaying }
        assertEquals(setOf(1L, 2L, 3L), queuedIds())
    }

    @Test
    fun songsCopiedIntoALinkedFolderJoinThePlaylist() {
        loadFolders()
        openPlaylist(createMix())
        phone.mediaStore.add(6, "Faint", folder = "Music/Normal/Linkin Park/")
        viewModel.loadSongs()
        waitUntil("the new song appears") { viewModel.openFolder.value?.songs?.size == 4 }
    }

    @Test
    fun deletingTheOpenPlaylistReturnsToTheFolder() {
        loadFolders()
        val id = createMix()
        openPlaylist(id)
        viewModel.deletePlaylist(id)
        waitUntil("the folder is shown") {
            viewModel.openFolder.value?.run { playlist == null && path == listOf("Music") } == true
        }
    }

    @Test
    fun playlistsSurviveARestart() {
        loadFolders()
        createMix()
        val saved = viewModel.playlists.value
        // Loading may otherwise be done before the next line runs.
        val mayLoad = CountDownLatch(1)
        CoroutineScope(PlaylistStore.queue).launch { mayLoad.await() }
        try {
            reopenApp()
            assertNull(viewModel.playlists.value)
            assertNull(viewModel.createPlaylist("Too early"))
        } finally {
            mayLoad.countDown()
        }
        waitUntil("the playlists are back") { viewModel.playlists.value == saved }
    }

    private fun reopenApp() {
        store.clear()
        viewModel = ViewModelProvider(
            store,
            ViewModelProvider.AndroidViewModelFactory(phone.app),
        )[PlayerViewModel::class.java]
    }

    private fun reopenAppAndLoad() {
        reopenApp()
        viewModel.loadSongs()
        waitUntil("the library is loaded") { viewModel.openFolder.value != null }
    }

    @Test
    fun reopeningTheAppReturnsToTheOpenPlaylist() {
        loadFolders()
        val id = createMix()
        openPlaylist(id)
        reopenAppAndLoad()
        assertEquals(id, viewModel.openFolder.value?.playlist?.id)
        assertEquals(listOf("Music"), viewModel.openFolder.value?.path)
    }

    @Test
    fun reopeningTheAppAfterLeavingThePlaylistShowsTheMusicFolder() {
        loadFolders()
        openPlaylist(createMix())
        viewModel.openFolder(listOf("Music"))
        reopenAppAndLoad()
        assertNull(viewModel.openFolder.value?.playlist)
    }

    @Test
    fun reopeningTheAppAfterDeletingTheOpenPlaylistShowsTheMusicFolder() {
        loadFolders()
        val id = createMix()
        openPlaylist(id)
        viewModel.deletePlaylist(id)
        reopenAppAndLoad()
        assertNull(viewModel.openFolder.value?.playlist)
        assertEquals(listOf("Music"), viewModel.openFolder.value?.path)
    }
}
