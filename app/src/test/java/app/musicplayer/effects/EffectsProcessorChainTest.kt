package app.musicplayer.effects

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import com.google.common.collect.ImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EffectsProcessorChainTest {

    private val speed = SpeedAndPitch.controls[0] as SliderControl
    private val pitch = SpeedAndPitch.controls[1] as SliderControl

    private fun SliderControl.positions(): List<Float> {
        val steps = ((range.endInclusive - range.start) / step).roundToInt()
        return (0..steps).map { snap(range.start + it * step) }
    }

    private fun part(frames: Int) =
        ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder()).apply {
            repeat(frames) {
                val sample = (sin(2 * PI * 220 * it / RATE) * 12_000).toInt().toShort()
                putShort(sample).putShort(sample)
            }
            flip()
        }

    /** Moving a slider makes the player finish the current part of the song, then go on. */
    @Test
    fun everySpeedAndPitchCanBeLeftAgain() {
        var current = ""
        var failure: Throwable? = null
        // An endless loop cannot be interrupted, so it is left behind on a thread of its own.
        val worker = thread(isDaemon = true) {
            try {
                val chain = EffectsProcessorChain { EffectSettings(enabled = true) }
                val pipeline = AudioProcessingPipeline(ImmutableList.copyOf(chain.audioProcessors))
                pipeline.configure(AudioFormat(RATE, 2, C.ENCODING_PCM_16BIT))
                for (speedValue in speed.positions()) for (pitchValue in pitch.positions()) {
                    current = "speed $speedValue, pitch $pitchValue"
                    val settings = EffectSettings(enabled = true)
                        .with(speed, speedValue).with(pitch, pitchValue)
                    chain.applyPlaybackParameters(SpeedAndPitch.playbackParameters(settings))
                    pipeline.flush()
                    val frames = playToEnd(pipeline, part(FRAMES))
                    assertEquals(current, (FRAMES / speedValue).toDouble(), frames.toDouble(), 3.0)
                }
            } catch (e: Throwable) {
                failure = e
            }
        }
        worker.join(30_000)
        assertFalse("Playback hangs at $current", worker.isAlive)
        failure?.let { throw it }
    }

    /** Returns how many frames came out. */
    private fun playToEnd(pipeline: AudioProcessingPipeline, input: ByteBuffer): Int {
        var bytes = 0
        fun drain() {
            while (true) {
                val output = pipeline.output
                if (!output.hasRemaining()) return
                bytes += output.remaining()
                output.position(output.limit())
            }
        }
        while (input.hasRemaining()) {
            pipeline.queueInput(input)
            drain()
        }
        pipeline.queueEndOfStream()
        while (!pipeline.isEnded) drain()
        return bytes / 4
    }

    private companion object {
        const val RATE = 44_100
        const val FRAMES = 1_152
    }
}
