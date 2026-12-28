package app.musicplayer.effects

import app.musicplayer.R
import kotlin.math.roundToInt

private const val MAX_DELAY_MS = 1_000f

private val amount = percentSlider("echo")
private val delay = SliderControl(
    "echo_delay", R.string.echo_delay, 50f..MAX_DELAY_MS, step = 10f, default = 300f,
) { getString(R.string.value_milliseconds, it.roundToInt()) }

object Echo : AudioEffect(R.string.effect_echo, listOf(amount, delay)) {

    override fun isNeutral(settings: EffectSettings) = settings[amount] == 0f

    override fun createProcessor(sampleRate: Int, channels: Int) = object : EffectProcessor {
        private val framesPerMs = sampleRate / 1_000f
        private val lines = Array(channels) { DelayLine((MAX_DELAY_MS * framesPerMs).toInt() + 1) }
        private val strength = Smoothed(sampleRate)
        private val distance = Smoothed(sampleRate, seconds = 0.1f)

        override fun update(settings: EffectSettings) {
            // Each echo is repeated at this strength, so it has to stay well below 1.
            strength.target = 0.65f * settings[amount] / 100
            distance.target = settings[delay] * framesPerMs
        }

        override fun process(samples: FloatArray, frames: Int) {
            var i = 0
            repeat(frames) {
                val strength = strength.next()
                val distance = distance.next()
                for (line in lines) {
                    val echo = line.read(distance) * strength
                    line.write(samples[i] + echo)
                    samples[i++] += echo
                }
            }
        }
    }
}
