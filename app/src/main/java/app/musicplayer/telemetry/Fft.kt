package app.musicplayer.telemetry

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Splits [size] samples, a power of two, into their frequencies. */
internal class Fft(val size: Int) {
    private val cosines = FloatArray(size / 2) { cos(2 * PI * it / size).toFloat() }
    private val sines = FloatArray(size / 2) { -sin(2 * PI * it / size).toFloat() }

    /** Replaces the numbers, which are complex, by the result. */
    fun transform(real: FloatArray, imaginary: FloatArray) {
        var j = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                real[i] = real[j].also { real[j] = real[i] }
                imaginary[i] = imaginary[j].also { imaginary[j] = imaginary[i] }
            }
        }
        var half = 1
        while (half < size) {
            val stride = size / (half * 2)
            for (start in 0 until size step half * 2) {
                for (k in 0 until half) {
                    val a = start + k
                    val b = a + half
                    val c = cosines[k * stride]
                    val s = sines[k * stride]
                    val re = real[b] * c - imaginary[b] * s
                    val im = real[b] * s + imaginary[b] * c
                    real[b] = real[a] - re
                    imaginary[b] = imaginary[a] - im
                    real[a] += re
                    imaginary[a] += im
                }
            }
            half *= 2
        }
    }
}
