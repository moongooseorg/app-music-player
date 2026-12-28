package app.musicplayer.effects

import app.musicplayer.R
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

private val position = SliderControl(
    "filter", R.string.filter_position, -100f..100f, step = 1f, default = 0f,
) {
    val percent = abs(it).roundToInt()
    when {
        it < 0 -> getString(R.string.value_muffled, percent)
        it > 0 -> getString(R.string.value_thinned, percent)
        else -> getString(R.string.value_off)
    }
}

/** Muffles the sound to the left of the centre, and thins it to the right. */
object Filter : AudioEffect(R.string.effect_filter, listOf(position)) {

    override fun createProcessor(sampleRate: Int, channels: Int) = object : EffectProcessor {
        private val filter = Biquad(sampleRate, channels)

        override fun update(settings: EffectSettings) {
            val value = settings[position]
            val strength = abs(value) / 100
            // Pitch is heard in ratios, so equal steps multiply the frequency.
            if (value < 0) {
                filter.lowPass(20_000 * (200f / 20_000).pow(strength), Q)
            } else {
                filter.highPass(20 * (4_000f / 20).pow(strength), Q)
            }
        }

        override fun process(samples: FloatArray, frames: Int) {
            for (i in 0 until frames * channels) samples[i] = filter.process(samples[i], i % channels)
        }
    }

    /** The highest value without a bump at the edge of the filter. */
    private const val Q = 0.707
}
