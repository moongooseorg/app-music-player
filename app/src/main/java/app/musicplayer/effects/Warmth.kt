package app.musicplayer.effects

import app.musicplayer.R
import kotlin.math.sqrt
import kotlin.math.tanh

private val amount = percentSlider("warmth")

/** Rounds off the peaks, as tape does. */
object Warmth : AudioEffect(R.string.effect_warmth, listOf(amount)) {

    override fun createProcessor(sampleRate: Int, channels: Int) = object : EffectProcessor {
        private val drive = Smoothed(sampleRate)

        override fun update(settings: EffectSettings) {
            drive.target = 0.2f + 3.8f * settings[amount] / 100
        }

        override fun process(samples: FloatArray, frames: Int) {
            var i = 0
            repeat(frames) {
                val drive = drive.next()
                // Quiet parts gain volume and loud ones lose some, for about the same loudness.
                val level = 1 / sqrt(drive * tanh(drive))
                repeat(channels) {
                    samples[i] = tanh(samples[i] * drive) * level
                    i++
                }
            }
        }
    }
}
