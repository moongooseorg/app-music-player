package app.musicplayer.effects

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EffectsAudioProcessorTest {

    private val on = EffectSettings(enabled = true)
    private var settings = on
    private var gain = 1f

    private fun processor(rate: Int = RATE, channels: Int = 2) =
        EffectsAudioProcessor({ gain }) { settings }.apply {
            configure(AudioFormat(rate, channels, C.ENCODING_PCM_16BIT))
            flush()
        }

    private fun EffectsAudioProcessor.run(input: ShortArray): ShortArray {
        val result = ShortArray(input.size)
        var done = 0
        // A multiple of every channel count used here.
        input.asList().chunked(1_200).forEach { part ->
            val buffer = ByteBuffer.allocateDirect(part.size * 2).order(ByteOrder.nativeOrder())
            part.forEach(buffer::putShort)
            buffer.flip()
            queueInput(buffer)
            assertFalse(buffer.hasRemaining())
            val output = output.asShortBuffer()
            assertEquals(part.size, output.remaining())
            repeat(part.size) { result[done++] = output.get() }
        }
        return result
    }

    private fun tone(frequency: Int, level: Double, seconds: Double = 1.0, right: Double = level): ShortArray =
        ShortArray((RATE * seconds).toInt() * 2) {
            val channelLevel = if (it % 2 == 0) level else right
            (sin(2 * PI * frequency * (it / 2) / RATE) * channelLevel * 32_767).toInt().toShort()
        }

    private fun noise(size: Int) = Random(1).let { random -> ShortArray(size) { random.nextInt(-32_768, 32_768).toShort() } }

    /** Of the second half, once everything has settled. */
    private fun loudness(samples: ShortArray, channel: Int = 0): Double {
        val part = samples.drop(samples.size / 2).filterIndexed { i, _ -> i % 2 == channel }
        return sqrt(part.sumOf { it.toDouble() * it } / part.size) + 1e-9
    }

    private fun changeInDecibels(input: ShortArray): Double =
        20 * log10(loudness(processor().run(input)) / loudness(input))

    private fun control(id: String) = effectGroups.flatMap { it.controls }.single { it.id == id }

    private fun set(vararg values: Pair<String, Float>) {
        settings = values.fold(on) { all, (id, value) -> all.with(control(id), value) }
    }

    @Test
    fun soundIsUntouchedWhileOffOrNeutral() {
        val input = noise(48_000)
        assertArrayEquals(input, processor().run(input))
        set("eq_60" to 12f, "reverb" to 100f)
        settings = settings.copy(enabled = false)
        assertArrayEquals(input, processor().run(input))
    }

    @Test
    fun gainChangesTheVolumeWhileTheEffectsAreOff() {
        settings = EffectSettings()
        gain = 0.5f
        assertEquals(-6.0, changeInDecibels(tone(440, 0.5)), 0.1)
        gain = 2f
        assertEquals(6.0, changeInDecibels(tone(440, 0.2)), 0.1)
    }

    @Test
    fun withoutGainTheSoundSoonIsUntouchedAgain() {
        settings = EffectSettings()
        gain = 0.5f
        val processor = processor()
        val input = tone(440, 0.5)
        processor.run(input)
        gain = 1f
        processor.run(input)
        assertArrayEquals(input, processor.run(input))
    }

    @Test
    fun switchingOffMidSongFadesAndThenLeavesTheSoundUntouched() {
        val input = noise(48_000)
        set("reverb" to 80f)
        val processor = processor()
        assertFalse(input.contentEquals(processor.run(input)))
        settings = settings.copy(enabled = false)
        processor.run(input)
        assertArrayEquals(input, processor.run(input))
    }

    @Test
    fun equalizerChangesOnlyItsOwnRange() {
        set("eq_1000" to -12f)
        assertEquals(-12.0, changeInDecibels(tone(1_000, 0.5)), 0.3)
        assertEquals(0.0, changeInDecibels(tone(40, 0.5)), 0.5)

        // A boost is made up of turning everything else down.
        set("eq_60" to 12f)
        assertEquals(0.0, changeInDecibels(tone(60, 0.5)), 0.3)
        assertEquals(-12.0, changeInDecibels(tone(5_000, 0.5)), 0.5)
    }

    @Test
    fun filterMufflesToTheLeftAndThinsToTheRight() {
        set("filter" to -70f)
        assertTrue(changeInDecibels(tone(8_000, 0.5)) < -20)
        assertEquals(0.0, changeInDecibels(tone(100, 0.5)), 0.5)
        set("filter" to 70f)
        assertTrue(changeInDecibels(tone(100, 0.5)) < -20)
        assertEquals(0.0, changeInDecibels(tone(8_000, 0.5)), 0.5)
    }

    @Test
    fun levellingRaisesQuietSoundAndLowersLoudSound() {
        set("levelling" to 100f)
        assertTrue(changeInDecibels(tone(440, 0.03, seconds = 4.0)) > 6)
        assertTrue(changeInDecibels(tone(440, 0.9, seconds = 4.0)) < -6)
    }

    @Test
    fun echoRepeatsTheSoundAfterTheDelay() {
        set("echo" to 100f, "echo_delay" to 100f)
        val input = ShortArray(RATE)
        input[9_600] = 20_000
        val output = processor().run(input)
        val first = output.indices.filter { it > 9_600 }.maxBy { abs(output[it].toInt()) }
        assertEquals(9_600 + RATE / 10 * 2, first)
        assertEquals(13_000.0, output[first].toDouble(), 200.0)
    }

    @Test
    fun reverbRingsOnAfterTheSoundAndLongerInLargerRooms() {
        fun ringing(room: Float): Double {
            set("reverb" to 100f, "reverb_room" to room)
            return loudness(processor().run(tone(440, 0.5, 0.5) + ShortArray(RATE * 2)))
        }
        val (small, hall, cathedral) = listOf(ringing(0f), ringing(1f), ringing(2f))
        assertTrue("$small $hall $cathedral", small < hall && hall < cathedral && cathedral > 10)
    }

    @Test
    fun stereoCanBeMergedAndShifted() {
        val input = tone(440, 0.5, right = 0.0)
        set("stereo_width" to 0f)
        processor().run(input).let { assertEquals(loudness(it, 0), loudness(it, 1), 1.0) }
        set("balance" to 100f)
        assertEquals(0.0, loudness(processor().run(input), 0), 1.0)
    }

    @Test
    fun tremoloChangesTheVolumeOverTime() {
        set("tremolo" to 100f, "tremolo_speed" to 1f)
        val output = processor().run(tone(440, 0.5))
        fun peak(second: Double) = (second * RATE * 2).toInt().let { start ->
            (start until start + 960).maxOf { abs(output[it].toInt()) }
        }
        assertTrue(peak(0.25) < 1_000)
        assertTrue(peak(0.75) > 15_000)
    }

    @Test
    fun warmthKeepsAboutTheSameLoudness() {
        set("warmth" to 100f)
        assertEquals(0.0, changeInDecibels(tone(440, 0.3)), 4.0)
    }

    @Test
    fun unsupportedFormatsBypassTheEffects() {
        set("reverb" to 100f)
        val processor = processor()
        assertTrue(processor.isActive)

        val format = AudioFormat(RATE, 2, C.ENCODING_PCM_FLOAT)
        assertEquals(AudioFormat.NOT_SET, processor.configure(format))
        processor.flush()
        assertFalse(processor.isActive)
    }

    @Test
    fun worksAgainAfterBeingReset() {
        set("reverb" to 100f)
        val input = noise(4_800)
        val processor = processor()
        val before = processor.run(input)
        processor.reset()
        assertFalse(processor.isActive)

        processor.configure(AudioFormat(RATE, 2, C.ENCODING_PCM_16BIT))
        processor.flush()
        assertArrayEquals(before, processor.run(input))
    }

    /** Also covers effects added later. */
    @Test
    fun everyEffectWorksAtItsLimitsOnEveryKindOfSong() {
        val extremes = effectGroups.filterIsInstance<AudioEffect>().flatMap { effect ->
            listOf(false, true).map { highest ->
                effect.controls.fold(on) { all, control ->
                    all.with(
                        control,
                        when (control) {
                            is SliderControl ->
                                if (highest) control.range.endInclusive else control.range.start
                            is ChoiceControl -> if (highest) control.options.lastIndex.toFloat() else 0f
                        },
                    )
                }
            }
        }
        for (rate in listOf(8_000, 44_100, 192_000)) {
            for (channels in listOf(1, 2, 6)) {
                val input = noise(rate / 2 * channels)
                extremes.forEach {
                    settings = it
                    val output = processor(rate, channels).run(input)
                    assertTrue(output.takeLast(rate / 10).any { sample -> sample != 0.toShort() })
                }
            }
        }
    }

    @Test
    fun loudSoundIsLimitedInsteadOfClipped() {
        set("chorus" to 100f, "echo" to 100f, "reverb" to 100f, "stereo_width" to 200f)
        val output = processor().run(noise(RATE * 2))
        assertTrue(output.maxOf { abs(it.toInt()) } <= 32_768 * 0.991)
    }

    private companion object {
        const val RATE = 48_000
    }
}
