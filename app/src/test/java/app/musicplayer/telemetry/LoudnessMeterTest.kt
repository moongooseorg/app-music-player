package app.musicplayer.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

class LoudnessMeterTest {

    private fun LoudnessMeter.tone(
        seconds: Double,
        decibels: Double,
        rate: Int = 48_000,
        channels: Int = 2,
        frequency: Double = 997.0,
    ) {
        val level = 10.0.pow(decibels / 20)
        val samples = FloatArray((seconds * rate).toInt() * channels) {
            (level * sin(2 * PI * frequency * (it / channels) / rate)).toFloat()
        }
        add(samples, samples.size)
    }

    private fun measure(rate: Int = 48_000, channels: Int = 2, song: LoudnessMeter.() -> Unit) =
        LoudnessMeter().apply { configure(rate, channels) }.apply(song).result()

    /** The reference signals of EBU Tech 3341: a stereo tone at -23 dB has a loudness of -23. */
    @Test
    fun matchesTheStandardAtEverySampleRate() {
        for (rate in listOf(22_050, 44_100, 48_000, 96_000)) {
            val loudness = measure(rate) { tone(20.0, -23.0, rate) }
            assertEquals("$rate Hz", -23f, loudness.level, 0.1f)
            assertEquals(-23f, loudness.peak, 0.1f)
        }
    }

    @Test
    fun quietPassagesDoNotCount() {
        val loudness = measure {
            tone(10.0, -36.0)
            tone(60.0, -23.0)
            tone(10.0, -36.0)
        }
        assertEquals(-23f, loudness.level, 0.1f)
    }

    @Test
    fun monoIsAsLoudAsTheSameSoundOnBothSides() {
        val loudness = measure(channels = 1) { tone(5.0, -23.0, channels = 1) }
        assertEquals(-23f, loudness.level, 0.1f)
    }

    @Test
    fun deepBassCountsForLess() {
        val loudness = measure { tone(5.0, -23.0, frequency = 30.0) }
        assertTrue("${loudness.level}", loudness.level < -26)
    }

    @Test
    fun songsWithoutSoundAreLeftAsTheyAre() {
        assertEquals(1f, measure { }.gain)
        assertEquals(1f, measure { add(FloatArray(96_000), 96_000) }.gain)
        assertEquals(1f, measure { tone(0.1, -10.0) }.gain)
    }

    private fun decibels(loudness: Loudness) = 20 * log10(loudness.gain)

    @Test
    fun gainBringsSongsToTheSameLoudnessWithinLimits() {
        assertEquals(-8f, decibels(Loudness(-8f, 0f)), 0.01f)
        assertEquals(5f, decibels(Loudness(-21f, -3f)), 0.01f)
        assertEquals(12f, decibels(Loudness(-50f, -30f)), 0.01f)
        assertEquals(6f, decibels(Loudness(-26f, 0f)), 0.01f)
    }
}
