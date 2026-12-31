package app.musicplayer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import kotlin.random.Random

/**
 * Puts the current song first in the shuffle order. ExoPlayer otherwise places it at a random
 * point, so choosing a song could end playback after only a few others. The rest is shuffled with
 * the songs heard in recent [sessions] at the back.
 */
@OptIn(UnstableApi::class)
class QueuePlayer(
    private val exoPlayer: ExoPlayer,
    private val sessions: () -> List<Set<Long>>,
) : ForwardingPlayer(exoPlayer) {

    override fun setMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ) {
        super.setMediaItems(mediaItems, startIndex, startPositionMs)
        reshuffle()
    }

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        if (shuffleModeEnabled && !exoPlayer.shuffleModeEnabled) reshuffle()
        super.setShuffleModeEnabled(shuffleModeEnabled)
    }

    /**
     * Moves the chosen song to just after the current one in the shuffle order. Jumping ahead to
     * its own place would leave out every song in between.
     */
    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        val current = exoPlayer.currentMediaItemIndex
        val order = shuffledIndices()
        if (exoPlayer.shuffleModeEnabled && mediaItemIndex != current && mediaItemIndex in order) {
            val others = order - mediaItemIndex
            val next = others.indexOf(current) + 1
            val changed = others.take(next) + mediaItemIndex + others.drop(next)
            exoPlayer.setShuffleOrder(DefaultShuffleOrder(changed.toIntArray(), Random.nextLong()))
        }
        super.seekTo(mediaItemIndex, positionMs)
    }

    private fun shuffledIndices(): List<Int> {
        val timeline = exoPlayer.currentTimeline
        if (timeline.isEmpty) return emptyList()
        return generateSequence(timeline.getFirstWindowIndex(true)) { index ->
            timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
                .takeIf { it != C.INDEX_UNSET }
        }.toList()
    }

    private fun reshuffle() {
        val count = exoPlayer.mediaItemCount
        if (count == 0) return
        val first = exoPlayer.currentMediaItemIndex
        val others = (0 until count).filter { it != first }.shuffled()
            .recentlyHeardLast(sessions()) { exoPlayer.getMediaItemAt(it).mediaId.toLongOrNull() }
        val order = listOf(first) + others
        exoPlayer.setShuffleOrder(DefaultShuffleOrder(order.toIntArray(), Random.nextLong()))
    }
}
