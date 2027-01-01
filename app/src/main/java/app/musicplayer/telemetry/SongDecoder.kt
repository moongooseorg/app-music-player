package app.musicplayer.telemetry

import android.content.ContentUris
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.provider.MediaStore.Audio.Media
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decodes a whole song, much faster than it plays, to measure its loudness and tempo. */
class SongDecoder(private val context: Context) {

    /**
     * [checkActive] is called regularly, and can throw to give up early. Throws some other exception
     * when the song cannot be decoded.
     */
    fun measure(songId: Long, checkActive: () -> Unit): SongMetrics {
        val extractor = MediaExtractor()
        try {
            val uri = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, songId)
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: throw IOException("No audio track")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                return decode(extractor, codec, format, checkActive)
            } finally {
                codec.release()
            }
        } finally {
            extractor.release()
        }
    }

    private fun decode(
        extractor: MediaExtractor,
        codec: MediaCodec,
        inputFormat: MediaFormat,
        checkActive: () -> Unit,
    ): SongMetrics {
        val loudness = LoudnessMeter()
        val tempo = TempoMeter()
        fun configure(pcm: Pcm) {
            loudness.configure(pcm.sampleRate, pcm.channels)
            tempo.configure(pcm.sampleRate, pcm.channels)
        }
        var pcm = Pcm(inputFormat).also(::configure)
        val info = MediaCodec.BufferInfo()
        var inputEnded = false
        var idleRounds = 0
        while (true) {
            checkActive()
            if (++idleRounds > MAX_IDLE_ROUNDS) throw IOException("The decoder hangs")
            if (!inputEnded) {
                val index = codec.dequeueInputBuffer(0)
                if (index >= 0) {
                    idleRounds = 0
                    val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                    inputEnded = size < 0
                    val flags = if (inputEnded) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                    codec.queueInputBuffer(index, 0, maxOf(size, 0), maxOf(extractor.sampleTime, 0), flags)
                    extractor.advance()
                }
            }
            val index = codec.dequeueOutputBuffer(info, OUTPUT_WAIT_US)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                idleRounds = 0
                val changed = Pcm(codec.outputFormat)
                if (changed != pcm) {
                    pcm = changed
                    configure(pcm)
                }
            } else if (index >= 0) {
                idleRounds = 0
                if (info.size > 0) {
                    val buffer = codec.getOutputBuffer(index)!!
                    buffer.position(info.offset).limit(info.offset + info.size)
                    val count = pcm.read(buffer)
                    loudness.add(samples, count)
                    tempo.add(samples, count)
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    return SongMetrics(loudness.result(), tempo.result())
                }
            }
        }
    }

    private var samples = FloatArray(0)

    /** Puts the sound into [samples], and returns how many there are. */
    private fun Pcm.read(buffer: ByteBuffer): Int {
        buffer.order(ByteOrder.nativeOrder())
        val bytesPerSample = if (isFloat) Float.SIZE_BYTES else Short.SIZE_BYTES
        val count = buffer.remaining() / (bytesPerSample * channels) * channels
        if (samples.size < count) samples = FloatArray(count)
        if (isFloat) {
            buffer.asFloatBuffer().get(samples, 0, count)
        } else {
            for (i in 0 until count) samples[i] = buffer.getShort() / 32_768f
        }
        return count
    }

    private data class Pcm(val sampleRate: Int, val channels: Int, val isFloat: Boolean) {
        constructor(format: MediaFormat) : this(
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
            when (format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)) {
                AudioFormat.ENCODING_PCM_16BIT -> false
                AudioFormat.ENCODING_PCM_FLOAT -> true
                else -> throw IOException("Unknown sample format")
            },
        )
    }

    private companion object {
        const val OUTPUT_WAIT_US = 10_000L

        /** About ten seconds. */
        const val MAX_IDLE_ROUNDS = 1_000
    }
}
