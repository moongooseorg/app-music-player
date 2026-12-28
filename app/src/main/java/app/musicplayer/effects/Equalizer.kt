package app.musicplayer.effects

import app.musicplayer.R
import kotlin.math.roundToInt

object Equalizer : AudioEffect(R.string.effect_equalizer, bands.map(Band::control), equalizerPresets) {

    override fun createProcessor(sampleRate: Int, channels: Int) = object : EffectProcessor {
        // A band the song has no room for would only distort its highest notes.
        private val filters = bands.filter { it.frequency < sampleRate * 0.45f }
            .associateWith { Biquad(sampleRate, channels) }
        private val all = filters.values.toTypedArray()
        private val headroom = Smoothed(sampleRate)

        override fun update(settings: EffectSettings) {
            filters.forEach { (band, filter) ->
                filter.peak(band.frequency, BAND_Q, settings[band.control])
            }
            // Turned down by as much as the highest boost, so that loud songs do not distort.
            val boost = bands.maxOf { settings[it.control] }.coerceAtLeast(0f)
            headroom.target = decibelsToGain(-boost)
        }

        override fun process(samples: FloatArray, frames: Int) {
            var i = 0
            repeat(frames) {
                val gain = headroom.next()
                for (channel in 0 until channels) {
                    var sample = samples[i] * gain
                    for (filter in all) sample = filter.process(sample, channel)
                    samples[i++] = sample
                }
            }
        }
    }
}

private const val BAND_Q = 0.7

private class Band(val frequency: Float, id: String, label: Int) {
    val control = SliderControl(id, label, -12f..12f, step = 1f, default = 0f) {
        getString(R.string.value_decibels, it.roundToInt())
    }
}

private val bands = listOf(
    Band(60f, "eq_60", R.string.band_deep_bass),
    Band(250f, "eq_250", R.string.band_bass),
    Band(1_000f, "eq_1000", R.string.band_mids),
    Band(4_000f, "eq_4000", R.string.band_presence),
    Band(12_000f, "eq_12000", R.string.band_treble),
)

private val equalizerPresets = listOf(
    preset(R.string.preset_flat, 0, 0, 0, 0, 0),
    preset(R.string.preset_bass, 8, 5, 0, 0, 0),
    preset(R.string.preset_treble, 0, 0, 0, 4, 8),
    preset(R.string.preset_vocal, -3, -1, 3, 4, 0),
    preset(R.string.preset_loudness, 6, 3, -1, 2, 5),
)

/** One value in decibels for each band. */
private fun preset(name: Int, vararg gains: Int) =
    Preset(name, bands.map { it.control }.zip(gains.map(Int::toFloat)).toMap())
