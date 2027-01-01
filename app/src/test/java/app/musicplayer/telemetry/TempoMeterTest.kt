package app.musicplayer.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class TempoMeterTest {

    private fun measure(sound: FloatArray, rate: Int, channels: Int = 1): Float? =
        TempoMeter().apply {
            configure(rate, channels)
            // In uneven pieces, as decoders hand it on.
            sound.toList().chunked(4_608 * channels).forEach { add(it.toFloatArray(), it.size) }
        }.result()

    /** Kick and snare by turns, with hi-hats in between, over a chord and some noise. */
    private fun drums(bpm: (seconds: Double) -> Double, seconds: Int = 60, rate: Int = 44_100, volume: Float = 1f): FloatArray {
        val random = Random(1)
        var beat = 0.0
        return FloatArray(seconds * rate) {
            val time = it.toDouble() / rate
            val tempo = bpm(time)
            beat += tempo / 60 / rate
            val sinceBeat = beat % 1 * 60 / tempo
            val sinceHalf = beat % 0.5 * 60 / tempo
            val noise = random.nextDouble(-1.0, 1.0)
            val drum = if (beat.toInt() % 2 == 0) sin(2 * PI * 60 * sinceBeat) else noise * 0.6
            val chord = sin(2 * PI * 220 * time) + sin(2 * PI * 277 * time) + sin(2 * PI * 330 * time)
            val sound = drum * exp(-sinceBeat * 15) * 0.5 + noise * exp(-sinceHalf * 60) * 0.1 +
                chord * 0.05 + noise * 0.01
            (sound * volume).toFloat()
        }
    }

    @Test
    fun findsTheTempoOfDrums() {
        for (bpm in listOf(82.0, 95.5, 110.0, 120.0, 128.0, 140.0, 150.0)) {
            assertEquals(bpm.toFloat(), measure(drums({ bpm }), 44_100)!!, 0.3f)
        }
    }

    @Test
    fun extremeTemposMayBeHalvedOrDoubled() {
        for (bpm in listOf(60f, 70f, 174f, 190f)) {
            val found = measure(drums({ bpm.toDouble() }), 44_100)!!
            assertTrue("$found for $bpm", listOf(bpm / 2, bpm, bpm * 2).any { abs(found - it) < 0.5f })
        }
    }

    @Test
    fun sampleRateVolumeAndChannelsDoNotMatter() {
        for (rate in listOf(22_050, 48_000, 96_000)) {
            assertEquals("$rate Hz", 128f, measure(drums({ 128.0 }, 30, rate), rate)!!, 0.5f)
        }
        assertEquals(128f, measure(drums({ 128.0 }, volume = 0.05f), 44_100)!!, 0.5f)
        val stereo = drums({ 128.0 }, 30).flatMap { listOf(it, it) }.toFloatArray()
        assertEquals(128f, measure(stereo, 44_100, channels = 2)!!, 0.5f)
    }

    @Test
    fun aSlightlyDriftingTempoIsStillFound() {
        val found = measure(drums({ 118 + 4 * it / 60 }), 44_100)
        assertNotNull(found)
        assertEquals(120f, found!!, 3f)
    }

    @Test
    fun soundWithoutABeatHasNoTempo() {
        val random = Random(2)
        assertNull("silence", measure(FloatArray(44_100 * 30), 44_100))
        assertNull("noise", measure(FloatArray(44_100 * 60) { random.nextFloat() - 0.5f }, 44_100))
        assertNull("tone", measure(FloatArray(44_100 * 60) { sin(2 * PI * 220 * it / 44_100).toFloat() / 2 }, 44_100))
        assertNull("too short", measure(drums({ 120.0 }, seconds = 3), 44_100))
        assertNull("nothing", TempoMeter().apply { configure(44_100, 2) }.result())
    }
}
