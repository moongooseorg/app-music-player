package app.musicplayer.telemetry

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/**
 * Measures loudness as broadcasters do, by the standard ITU-R BS.1770. The sound is filtered to
 * match human hearing, and silent and much quieter passages do not count.
 */
class LoudnessMeter {
    private var channels = 0
    private var filters = emptyList<HearingFilter>()
    private var framesPerStep = 0

    private var stepFrames = 0
    private var stepEnergy = 0.0
    private var peak = 0f

    /** The power of each tenth of a second. */
    private var steps = DoubleArray(4_096)
    private var stepCount = 0

    fun configure(sampleRate: Int, channels: Int) {
        this.channels = channels
        filters = List(channels) { HearingFilter(sampleRate) }
        framesPerStep = sampleRate / 10
        stepFrames = 0
        stepEnergy = 0.0
    }

    /** Takes in the [count] first samples, which must be whole frames. */
    fun add(samples: FloatArray, count: Int) {
        var i = 0
        while (i < count) {
            for (channel in 0 until channels) {
                val sample = samples[i++]
                peak = maxOf(peak, abs(sample))
                val heard = filters[channel].process(sample.toDouble())
                stepEnergy += heard * heard
            }
            if (++stepFrames == framesPerStep) finishStep()
        }
    }

    private fun finishStep() {
        if (stepCount == steps.size) steps = steps.copyOf(stepCount * 2)
        // A mono song comes out of both speakers.
        val speakers = if (channels == 1) 2 else 1
        steps[stepCount++] = stepEnergy * speakers / framesPerStep
        stepFrames = 0
        stepEnergy = 0.0
    }

    fun result(): Loudness {
        val blocks = (0..stepCount - STEPS_PER_BLOCK).map { start ->
            (start until start + STEPS_PER_BLOCK).sumOf { steps[it] } / STEPS_PER_BLOCK
        }
        val audible = blocks.filter { it > power(SILENCE) }
        if (audible.isEmpty()) return Loudness.SILENT
        val threshold = audible.average() * QUIET_PASSAGE
        val level = level(audible.filter { it > threshold }.average())
        return Loudness(level.toFloat(), 20 * log10(peak))
    }

    private fun level(power: Double) = OFFSET + 10 * log10(power)
    private fun power(level: Double) = 10.0.pow((level - OFFSET) / 10)

    private companion object {
        const val STEPS_PER_BLOCK = 4
        const val OFFSET = -0.691
        const val SILENCE = -70.0

        /** Passages more than 10 dB below the rest. */
        const val QUIET_PASSAGE = 0.1
    }
}

/** Two filters in a row, with the formulas behind the coefficients that the standard lists. */
private class HearingFilter(sampleRate: Int) {
    private val head = tan(PI * 1681.974450955533 / sampleRate).let { k ->
        val q = 0.7071752369554196
        val high = 10.0.pow(3.999843853973347 / 20)
        val band = high.pow(0.4996667741545416)
        Section(
            high + band * k / q + k * k,
            2 * (k * k - high),
            high - band * k / q + k * k,
            k,
            q,
        )
    }
    private val lowCut = tan(PI * 38.13547087602444 / sampleRate).let { k ->
        val q = 0.5003270373238773
        // The standard leaves out the scaling of this filter's input side.
        val scale = 1 + k / q + k * k
        Section(scale, -2 * scale, scale, k, q)
    }

    fun process(sample: Double): Double = lowCut.process(head.process(sample))

    private class Section(b0: Double, b1: Double, b2: Double, k: Double, q: Double) {
        private val scale = 1 + k / q + k * k
        private val b0 = b0 / scale
        private val b1 = b1 / scale
        private val b2 = b2 / scale
        private val a1 = 2 * (k * k - 1) / scale
        private val a2 = (1 - k / q + k * k) / scale
        private var z1 = 0.0
        private var z2 = 0.0

        fun process(sample: Double): Double {
            val out = b0 * sample + z1
            z1 = b1 * sample - a1 * out + z2
            z2 = b2 * sample - a2 * out
            return out
        }
    }
}
