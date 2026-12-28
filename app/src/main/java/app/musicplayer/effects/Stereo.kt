package app.musicplayer.effects

import app.musicplayer.R
import kotlin.math.abs
import kotlin.math.roundToInt

private val width = SliderControl(
    "stereo_width", R.string.stereo_width, 0f..200f, step = 5f, default = 100f,
) { if (it == 0f) getString(R.string.value_mono) else getString(R.string.value_percent, it.roundToInt()) }

private val balance = SliderControl(
    "balance", R.string.stereo_balance, -100f..100f, step = 5f, default = 0f,
) {
    val percent = abs(it).roundToInt()
    when {
        it < 0 -> getString(R.string.value_left, percent)
        it > 0 -> getString(R.string.value_right, percent)
        else -> getString(R.string.value_centre)
    }
}

/** Does nothing to songs that are not in stereo. */
object Stereo : AudioEffect(R.string.effect_stereo, listOf(width, balance)) {

    override fun createProcessor(sampleRate: Int, channels: Int) = object : EffectProcessor {
        private val spread = Smoothed(sampleRate)
        private val left = Smoothed(sampleRate)
        private val right = Smoothed(sampleRate)

        override fun update(settings: EffectSettings) {
            spread.target = settings[width] / 100
            left.target = 1 - settings[balance].coerceAtLeast(0f) / 100
            right.target = 1 + settings[balance].coerceAtMost(0f) / 100
        }

        override fun process(samples: FloatArray, frames: Int) {
            if (channels != 2) return
            for (i in 0 until frames * 2 step 2) {
                val middle = (samples[i] + samples[i + 1]) / 2
                val side = (samples[i] - samples[i + 1]) / 2 * spread.next()
                samples[i] = (middle + side) * left.next()
                samples[i + 1] = (middle - side) * right.next()
            }
        }
    }
}
