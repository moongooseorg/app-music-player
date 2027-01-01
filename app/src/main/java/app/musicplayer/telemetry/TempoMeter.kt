package app.musicplayer.telemetry

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Finds the beats per minute of a song. Notes and drum hits show as sudden rises of the volume in
 * some range of frequencies. The tempo is the one at which these rises repeat the most regularly.
 */
class TempoMeter {
    private var channels = 0

    /** Only lower frequencies are looked at, so several samples are merged into one. */
    private var merging = 1
    private var merged = 0
    private var sum = 0f

    private val recent = FloatArray(FRAME)
    private var position = 0
    private var hop = 1
    private var untilFrame = 0

    private val fft = Fft(FRAME)
    private val window = FloatArray(FRAME) { (0.5 - 0.5 * cos(2 * PI * it / FRAME)).toFloat() }
    private val real = FloatArray(FRAME)
    private val imaginary = FloatArray(FRAME)
    private var bands = IntArray(0)
    private var levels = FloatArray(BANDS)
    private var previousLevels = FloatArray(BANDS)

    /** How much the volume rises, at [risesPerSecond]. */
    private var rises = FloatArray(32_768)
    private var riseCount = 0
    private var risesPerSecond = 0.0

    /** Starts over, as the measurements before and after a change of format do not fit together. */
    fun configure(sampleRate: Int, channels: Int) {
        this.channels = channels
        merging = (sampleRate / 11_025.0).roundToInt().coerceAtLeast(1)
        val rate = sampleRate.toDouble() / merging
        hop = (rate / 100).roundToInt().coerceAtLeast(1)
        risesPerSecond = rate / hop
        val lowest = 40.0
        val highest = minOf(5_000.0, rate / 2)
        bands = IntArray(BANDS + 1)
        for (i in 0..BANDS) {
            val bin = (lowest * (highest / lowest).pow(i.toDouble() / BANDS) * FRAME / rate).toInt()
            bands[i] = if (i == 0) bin.coerceAtLeast(1) else maxOf(bin, bands[i - 1] + 1)
        }
        merged = 0
        sum = 0f
        position = 0
        untilFrame = FRAME
        riseCount = 0
    }

    /** Takes in the [count] first samples, which must be whole frames. */
    fun add(samples: FloatArray, count: Int) {
        var i = 0
        val scale = 1f / (merging * channels)
        while (i < count) {
            for (channel in 0 until channels) sum += samples[i++]
            if (++merged < merging) continue
            recent[position] = sum * scale
            position = (position + 1) % FRAME
            merged = 0
            sum = 0f
            if (--untilFrame == 0) {
                measureRise()
                untilFrame = hop
            }
        }
    }

    private fun measureRise() {
        for (i in 0 until FRAME) {
            real[i] = recent[(position + i) % FRAME] * window[i]
            imaginary[i] = 0f
        }
        fft.transform(real, imaginary)
        var rise = 0f
        for (band in 0 until BANDS) {
            var power = 0f
            for (bin in bands[band] until minOf(bands[band + 1], FRAME / 2)) {
                power += real[bin] * real[bin] + imaginary[bin] * imaginary[bin]
            }
            // Relative to the volume, much like hearing, but without picking up inaudible noise.
            levels[band] = ln(1e-2f + power)
            if (riseCount > 0) rise += maxOf(0f, levels[band] - previousLevels[band])
        }
        levels = previousLevels.also { previousLevels = levels }
        if (riseCount == rises.size) rises = rises.copyOf(riseCount * 2)
        rises[riseCount++] = rise / BANDS
    }

    /** Null when there is no clear beat. */
    fun result(): Float? {
        val regularity = regularity(withoutSlowChanges()) ?: return null
        fun repeats(beat: Double, count: Int) = (1..count).sumOf { regularity.at(beat * it) } / count

        val steps = (ln(FASTEST / SLOWEST) / STEP).toInt()
        val rough = (0..steps).map { SLOWEST * exp(it * STEP) }.maxByOrNull { bpm ->
            // Half and double the tempo are about as regular, so the more common ones are preferred.
            val octaves = ln(bpm / COMMON) / ln(2.0)
            repeats(beat(bpm), BEATS) * exp(-octaves * octaves / 2)
        }!!
        if (repeats(beat(rough), BEATS) < CLEAR) return null

        // Small differences add up over many beats, which makes them easier to tell apart.
        val beats = ((regularity.size - 1) / (beat(rough) * 1.02)).toInt().coerceAtLeast(1)
        return (-200..200).map { rough * (1 + it / 10_000.0) }
            .maxByOrNull { repeats(beat(it), beats) }!!.toFloat()
    }

    /** The time between beats, counted in [rises]. */
    private fun beat(bpm: Double) = 60 * risesPerSecond / bpm

    private fun FloatArray.at(index: Double): Double {
        val before = index.toInt()
        if (before + 1 >= size) return 0.0
        val part = index - before
        return this[before] * (1 - part) + this[before + 1] * part
    }

    /** Keeps only what stands out from the second around it. */
    private fun withoutSlowChanges(): FloatArray {
        val reach = (risesPerSecond / 2).toInt()
        val totals = DoubleArray(riseCount + 1)
        for (i in 0 until riseCount) totals[i + 1] = totals[i] + rises[i]
        return FloatArray(riseCount) {
            val from = maxOf(0, it - reach)
            val to = minOf(riseCount, it + reach + 1)
            maxOf(0f, rises[it] - ((totals[to] - totals[from]) / (to - from)).toFloat())
        }
    }

    /**
     * How much the song resembles itself after each delay, where 1 is exactly. Taken from parts of
     * about 20 seconds, so that the tempo may drift a little during the song.
     */
    private fun regularity(rises: FloatArray): FloatArray? {
        val length = minOf(PART, rises.size)
        if (length < SHORTEST) return null
        val result = FloatArray(length / 2)
        val fft = Fft(PART * 2)
        var parts = 0
        for (start in 0..rises.size - length step PART / 2) {
            val real = FloatArray(PART * 2)
            val imaginary = FloatArray(PART * 2)
            var mean = 0f
            for (i in 0 until length) mean += rises[start + i] / length
            for (i in 0 until length) real[i] = rises[start + i] - mean
            fft.transform(real, imaginary)
            for (i in real.indices) {
                real[i] = real[i] * real[i] + imaginary[i] * imaginary[i]
                imaginary[i] = 0f
            }
            // For such symmetric input, this is also the way back.
            fft.transform(real, imaginary)
            val whole = real[0]
            if (whole / real.size / length < SILENCE) continue
            for (i in result.indices) result[i] += real[i] / whole * length / (length - i)
            parts++
        }
        if (parts == 0) return null
        for (i in result.indices) result[i] /= parts
        return result
    }

    private companion object {
        const val FRAME = 512
        const val BANDS = 20
        const val PART = 2_048

        /** About six seconds. */
        const val SHORTEST = 600

        /** The variance below which there are no beats to speak of. */
        const val SILENCE = 1e-4f

        const val SLOWEST = 50.0
        const val FASTEST = 220.0
        const val COMMON = 120.0
        const val STEP = 0.0025
        const val BEATS = 4

        /** Noise stays well below this, and a drum machine is close to 1. */
        const val CLEAR = 0.1
    }
}
