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
    private var sessions = emptyList<Set<Long>>()

    @Before
    fun setUp() {
        player = QueuePlayer(createExoPlayer(RuntimeEnvironment.getApplication())) { sessions }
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
    fun recentlyHeardSongsPlayLastUnlessChosen() {
        val items = (0 until SIZE).map { MediaItem.Builder().setMediaId("$it").setUri("content://songs/$it").build() }
        sessions = listOf((0L until 10L).toSet(), (10L until 20L).toSet())
        player.setMediaItems(items, START, 0)
        val order = playThrough()
        assertEquals(START, order.first())
        assertEquals((20 until SIZE).toSet(), order.subList(1, 31).toSet())
        assertEquals((10 until 20).toSet(), order.subList(31, 41).toSet())
        assertEquals((0 until 10).toSet() - START, order.subList(41, SIZE).toSet())

        player.setMediaItems(items, 0, 0)
        player.shuffleModeEnabled = false
        assertEquals((0 until SIZE).toList(), playThrough())
    }

    @Test
    fun jumpingToAShuffledSongLeavesTheRestOfTheOrderAsItWas() {
        val order = playThrough()
        for (chosen in listOf(order[30], order[2], order.last())) {
            player.seekToDefaultPosition(START)
            val before = playThrough()
            player.seekToDefaultPosition(START)
            player.seekTo(chosen, 0)
            assertEquals(listOf(chosen) + (before - START - chosen), playThrough())
        }
    }

    @Test
    fun jumpingBackToAPlayedSongContinuesWithWhatWasStillToCome() {
        val order = playThrough()
        player.seekToDefaultPosition(order[10])
        player.seekTo(order[4], 0)
        assertEquals(listOf(order[4]) + order.drop(11), playThrough())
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
