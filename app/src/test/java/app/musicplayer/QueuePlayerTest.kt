package app.musicplayer

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class QueuePlayerTest {

    private lateinit var player: QueuePlayer

    @Before
    fun setUp() {
        player = QueuePlayer(createExoPlayer(RuntimeEnvironment.getApplication()))
        val items = (0 until SIZE).map { MediaItem.fromUri("content://songs/$it") }
        player.setMediaItems(items, START, 0)
    }

    @After
    fun tearDown() = player.release()

    private fun playThrough(): List<Int> = buildList {
        add(player.currentMediaItemIndex)
        while (player.hasNextMediaItem()) {
            player.seekToNext()
            add(player.currentMediaItemIndex)
        }
    }

    @Test
    fun shuffleIsOnByDefault() = assertTrue(player.shuffleModeEnabled)

    @Test
    fun shufflePlaysChosenSongFirstThenEveryOtherSong() {
        val order = playThrough()
        assertEquals(START, order.first())
        assertEquals((0 until SIZE).toList(), order.sorted())
        assertNotEquals((START until SIZE).toList(), order)
    }

    @Test
    fun enablingShuffleMidQueueStillPlaysEverySong() {
        player.shuffleModeEnabled = false
        player.seekTo(20, 0)
        player.shuffleModeEnabled = true
        val order = playThrough()
        assertEquals(20, order.first())
        assertEquals(SIZE, order.size)
    }

    @Test
    fun enablingShuffleAgainKeepsTheCurrentOrder() {
        val order = playThrough()
        player.seekToDefaultPosition(START)
        player.shuffleModeEnabled = true
        assertEquals(order, playThrough())
    }

    @Test
    fun replacingTheQueueWithoutAStartSongStillPlaysEverySong() {
        val items = (0 until SIZE).map { MediaItem.fromUri("content://songs/$it") }
        player.setMediaItems(items, C.INDEX_UNSET, C.TIME_UNSET)
        assertEquals((0 until SIZE).toList(), playThrough().sorted())
    }

    @Test
    fun withoutShuffleSongsPlayInListOrder() {
        player.shuffleModeEnabled = false
        assertEquals((START until SIZE).toList(), playThrough())
    }

    @Test
    fun previousRestartsThenGoesBack() {
        player.seekToNext()
        val second = player.currentMediaItemIndex
        player.seekTo(10_000)

        player.seekToPrevious()
        assertEquals(second, player.currentMediaItemIndex)
        assertEquals(0, player.currentPosition)

        player.seekToPrevious()
        assertEquals(START, player.currentMediaItemIndex)
    }

    private companion object {
        const val SIZE = 50
        const val START = 7
    }
}
