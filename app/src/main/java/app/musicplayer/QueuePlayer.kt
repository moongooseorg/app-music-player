package app.musicplayer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import kotlin.random.Random

/**
 * Puts the current song first in the shuffle order. ExoPlayer otherwise places it at a random
 * point, so choosing a song could end playback after only a few others.
 */
@OptIn(UnstableApi::class)
class QueuePlayer(private val exoPlayer: ExoPlayer) : ForwardingPlayer(exoPlayer) {

    override fun setMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ) {
        super.setMediaItems(mediaItems, startIndex, startPositionMs)
        if (startIndex != C.INDEX_UNSET) reshuffle()
    }

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        if (shuffleModeEnabled && !exoPlayer.shuffleModeEnabled) reshuffle()
        super.setShuffleModeEnabled(shuffleModeEnabled)
    }

    private fun reshuffle() {
        val count = exoPlayer.mediaItemCount
        if (count == 0) return
        val first = exoPlayer.currentMediaItemIndex
        val order = listOf(first) + (0 until count).filter { it != first }.shuffled()
        exoPlayer.setShuffleOrder(DefaultShuffleOrder(order.toIntArray(), Random.nextLong()))
    }
}
