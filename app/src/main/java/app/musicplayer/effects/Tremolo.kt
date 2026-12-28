package app.musicplayer.effects

import app.musicplayer.R

private val amount = percentSlider("tremolo")
private val speed = speedSlider("tremolo_speed", 0.5f..12f, step = 0.5f, default = 5f)

/** Makes the volume waver. */
object Tremolo : AudioEffect(R.string.effect_tremolo, listOf(amount, speed)) {

    override fun isNeutral(settings: EffectSettings) = settings[amount] == 0f

    override fun createProcessor(sampleRate: Int, channels: Int) = object : EffectProcessor {
        private val oscillator = Oscillator(sampleRate)
        private val depth = Smoothed(sampleRate)

        override fun update(settings: EffectSettings) {
            depth.target = settings[amount] / 100
            oscillator.frequency = settings[speed]
        }

        override fun process(samples: FloatArray, frames: Int) {
            var i = 0
            repeat(frames) {
                val gain = 1 - depth.next() * (0.5f + 0.5f * oscillator.value())
                oscillator.advance()
                repeat(channels) { samples[i++] *= gain }
            }
        }
    }
}
