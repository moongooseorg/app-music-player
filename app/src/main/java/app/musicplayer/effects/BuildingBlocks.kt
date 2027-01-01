package app.musicplayer.effects

import app.musicplayer.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// Parts shared by the effects.

fun decibelsToGain(decibels: Float): Float = 10f.pow(decibels / 20)

/** How far to move towards a target on each frame, to get most of the way there in [seconds]. */
fun smoothingFactor(seconds: Float, sampleRate: Int): Float = 1 - exp(-1 / (seconds * sampleRate))

/** A slider from 0 to 100%, where 0 is off. */
fun percentSlider(id: String, label: Int = R.string.effect_amount) =
    SliderControl(id, label, 0f..100f, step = 1f, default = 0f) {
        getString(R.string.value_percent, it.roundToInt())
    }

/** A value that glides to its [target], since a sudden change would click. Starts at the first one. */
class Smoothed(sampleRate: Int, seconds: Float = 0.02f) {
    private val factor = smoothingFactor(seconds, sampleRate)
    private var current = Float.NaN

    var target = 0f
        set(value) {
            field = value
            if (current.isNaN()) current = value
        }

    /** Whether what is left to go would not be heard. */
    val isSettled: Boolean get() = abs(target - current) < 0.0001f

    /** To be called once per frame. */
    fun next(): Float {
        current += (target - current) * factor
        return current
    }
}

/** The last [maxFrames] samples of one channel. */
class DelayLine(maxFrames: Int) {
    private val samples = FloatArray(maxFrames + 2)
    private var next = 0

    fun write(sample: Float) {
        samples[next] = sample
        if (++next == samples.size) next = 0
    }

    /** The sample written [delay] frames ago, where 1 is the latest. It may lie between two. */
    fun read(delay: Float): Float {
        val whole = delay.toInt()
        val fraction = delay - whole
        return at(whole) * (1 - fraction) + at(whole + 1) * fraction
    }

    private fun at(delay: Int): Float {
        val index = next - delay
        return samples[if (index < 0) index + samples.size else index]
    }
}

/** A steady swing between -1 and 1. */
class Oscillator(private val sampleRate: Int) {
    private var phase = 0.0
    var frequency = 1f

    fun advance() {
        phase = (phase + frequency / sampleRate) % 1.0
    }

    /** [offset] is a part of a full swing, from 0 to 1. */
    fun value(offset: Float = 0f): Float = sin(2 * PI * (phase + offset)).toFloat()
}

/** The standard second-order filter, with the formulas of the Audio EQ Cookbook. */
class Biquad(private val sampleRate: Int, channels: Int) {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private val z1 = DoubleArray(channels)
    private val z2 = DoubleArray(channels)

    /** Raises or lowers the sound around [frequency]. */
    fun peak(frequency: Float, q: Double, decibels: Float) = design(frequency, q) { cos, alpha ->
        val a = 10.0.pow(decibels / 40.0)
        set(1 + alpha * a, -2 * cos, 1 - alpha * a, 1 + alpha / a, -2 * cos, 1 - alpha / a)
    }

    /** Keeps what is below [frequency]. */
    fun lowPass(frequency: Float, q: Double) = design(frequency, q) { cos, alpha ->
        set((1 - cos) / 2, 1 - cos, (1 - cos) / 2, 1 + alpha, -2 * cos, 1 - alpha)
    }

    /** Keeps what is above [frequency]. */
    fun highPass(frequency: Float, q: Double) = design(frequency, q) { cos, alpha ->
        set((1 + cos) / 2, -(1 + cos), (1 + cos) / 2, 1 + alpha, -2 * cos, 1 - alpha)
    }

    /** Filters only work below half the sample rate. */
    private inline fun design(frequency: Float, q: Double, set: (cos: Double, alpha: Double) -> Unit) {
        val angle = 2 * PI * minOf(frequency.toDouble(), sampleRate * 0.45) / sampleRate
        set(cos(angle), sin(angle) / (2 * q))
    }

    private fun set(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) {
        this.b0 = b0 / a0
        this.b1 = b1 / a0
        this.b2 = b2 / a0
        this.a1 = a1 / a0
        this.a2 = a2 / a0
    }

    fun process(sample: Float, channel: Int): Float {
        val out = b0 * sample + z1[channel]
        z1[channel] = b1 * sample - a1 * out + z2[channel]
        z2[channel] = b2 * sample - a2 * out
        return out.toFloat()
    }
}
