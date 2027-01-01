package app.musicplayer.effects

import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink.DefaultAudioProcessorChain

/** The effects, followed by the player's own processors, which change the speed and pitch. */
@OptIn(UnstableApi::class)
class EffectsProcessorChain private constructor(
    private val effects: AudioProcessor,
    private val builtIn: DefaultAudioProcessorChain,
) : DefaultAudioSink.AudioProcessorChain by builtIn {

    constructor(gain: () -> Float = { 1f }, settings: () -> EffectSettings) :
        this(EffectsAudioProcessor(gain, settings), DefaultAudioProcessorChain())

    private val processors = arrayOf(effects, *builtIn.audioProcessors.map(::EndsOnce).toTypedArray())

    override fun getAudioProcessors(): Array<AudioProcessor> = processors
}

/**
 * Passes on only the first announcement that the audio has ended. Media3 repeats it to every
 * processor but the first, and at some speeds and pitches its own processor answers each one with
 * another bit of sound. Playback then hangs in an endless loop.
 */
@OptIn(UnstableApi::class)
private class EndsOnce(private val processor: AudioProcessor) : AudioProcessor by processor {
    private var ended = false

    override fun queueEndOfStream() {
        if (ended) return
        ended = true
        processor.queueEndOfStream()
    }

    override fun flush() {
        ended = false
        processor.flush()
    }

    override fun reset() {
        ended = false
        processor.reset()
    }

    /** Has a default, which Kotlin would otherwise use instead of the processor's own version. */
    override fun getDurationAfterProcessorApplied(durationUs: Long): Long =
        processor.getDurationAfterProcessorApplied(durationUs)
}
