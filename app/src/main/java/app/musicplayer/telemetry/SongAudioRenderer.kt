package app.musicplayer.telemetry

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import java.nio.ByteBuffer

/**
 * Tells which song each bit of sound belongs to, right before handing it on. Songs are processed
 * ahead of being heard, so the player's current song changes too late for this.
 */
@OptIn(UnstableApi::class)
class SongAudioRenderer(
    context: Context,
    codecs: MediaCodecAdapter.Factory,
    selector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    sink: AudioSink,
    private val onSong: (songId: Long?) -> Unit,
) : MediaCodecAudioRenderer(
    context, codecs, selector, enableDecoderFallback, eventHandler, eventListener, sink,
) {
    private class Upcoming(val songId: Long?, val startUs: Long)

    private val upcoming = ArrayDeque<Upcoming>()
    private var started = false

    override fun onStreamChanged(
        formats: Array<out Format>,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaPeriodId,
    ) {
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
        upcoming += Upcoming(songId(mediaPeriodId), startPositionUs)
    }

    private fun songId(period: MediaPeriodId): Long? {
        val index = timeline.getIndexOfPeriod(period.periodUid)
        if (index < 0) return null
        val window = timeline.getPeriod(index, Timeline.Period()).windowIndex
        return timeline.getWindow(window, Timeline.Window()).mediaItem.mediaId.toLongOrNull()
    }

    override fun processOutputBuffer(
        positionUs: Long,
        elapsedRealtimeUs: Long,
        codec: MediaCodecAdapter?,
        buffer: ByteBuffer?,
        bufferIndex: Int,
        bufferFlags: Int,
        sampleCount: Int,
        bufferPresentationTimeUs: Long,
        isDecodeOnlyBuffer: Boolean,
        isLastBuffer: Boolean,
        format: Format,
    ): Boolean {
        // The first song may start anywhere, as jumping back in it does not announce it again.
        while (upcoming.isNotEmpty() && (!started || upcoming.first().startUs <= bufferPresentationTimeUs)) {
            started = true
            onSong(upcoming.removeFirst().songId)
        }
        return super.processOutputBuffer(
            positionUs, elapsedRealtimeUs, codec, buffer, bufferIndex, bufferFlags, sampleCount,
            bufferPresentationTimeUs, isDecodeOnlyBuffer, isLastBuffer, format,
        )
    }

    override fun onDisabled() {
        upcoming.clear()
        started = false
        super.onDisabled()
    }
}
