package app.musicplayer.effects

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Passes the decoded song through the effects on its way to the speaker, after multiplying it by
 * [gain]. While neither changes anything, the audio is handed on untouched.
 */
@OptIn(UnstableApi::class)
class EffectsAudioProcessor(
    private val gain: () -> Float = { 1f },
    private val settings: () -> EffectSettings,
) : BaseAudioProcessor() {

    private var rack: EffectRack? = null
    private var samples = FloatArray(0)

    /** The player converts everything to 16 bits before it gets here. */
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush() {
        rack = if (isActive) {
            EffectRack(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        } else {
            null
        }
    }

    override fun onReset() {
        rack = null
        samples = FloatArray(0)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val output = replaceOutputBuffer(inputBuffer.remaining())
        val settings = settings()
        val gain = gain()
        val rack = rack
        if (rack == null || rack.isIdle(settings, gain)) {
            output.put(inputBuffer)
        } else {
            val count = inputBuffer.remaining() / Short.SIZE_BYTES
            if (samples.size < count) samples = FloatArray(count)
            for (i in 0 until count) samples[i] = inputBuffer.getShort() / FULL_SCALE
            rack.process(samples, count / inputAudioFormat.channelCount, settings, gain)
            for (i in 0 until count) output.putShort(toShort(samples[i]))
        }
        output.flip()
    }

    private fun toShort(sample: Float): Short {
        val scaled = sample * FULL_SCALE
        val rounded = (if (scaled < 0) scaled - 0.5f else scaled + 0.5f).toInt()
        return rounded.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }

    private companion object {
        const val FULL_SCALE = 32_768f
    }
}
