package app.musicplayer.effects

import app.musicplayer.R

/** Sounds like several players at once. */
object Chorus : SwirlEffect(
    R.string.effect_chorus, "chorus", defaultSpeed = 0.8f, delayMs = 20f, swingMs = 2.5f, feedback = 0f,
)

/** Sweeps through the sound like a passing jet. */
object Flanger : SwirlEffect(
    R.string.effect_flanger, "flanger", defaultSpeed = 0.3f, delayMs = 3f, swingMs = 2.5f, feedback = 0.6f,
)

/** Adds a copy of the sound whose delay keeps swinging by [swingMs] around [delayMs]. */
abstract class SwirlEffect private constructor(
    title: Int,
    private val amount: Control,
    private val speed: Control,
    private val delayMs: Float,
    private val swingMs: Float,
    private val feedback: Float,
) : AudioEffect(title, listOf(amount, speed)) {

    constructor(
        title: Int,
        id: String,
        defaultSpeed: Float,
        delayMs: Float,
        swingMs: Float,
        feedback: Float,
    ) : this(
        title,
        percentSlider(id),
        speedSlider("${id}_speed", 0.1f..3f, step = 0.1f, default = defaultSpeed),
        delayMs,
        swingMs,
        feedback,
    )

    override fun isNeutral(settings: EffectSettings) = settings[amount] == 0f

    override fun createProcessor(sampleRate: Int, channels: Int) = object : EffectProcessor {
        private val framesPerMs = sampleRate / 1_000f
        private val lines =
            Array(channels) { DelayLine(((delayMs + swingMs) * framesPerMs).toInt() + 2) }
        private val oscillator = Oscillator(sampleRate)
        private val strength = Smoothed(sampleRate)

        override fun update(settings: EffectSettings) {
            strength.target = settings[amount] / 100
            oscillator.frequency = settings[speed]
        }

        override fun process(samples: FloatArray, frames: Int) {
            var i = 0
            repeat(frames) {
                val strength = strength.next()
                for (channel in 0 until channels) {
                    // The channels swing a quarter turn apart, which spreads the sound out.
                    val swing = swingMs * oscillator.value(offset = channel * 0.25f)
                    val delay = ((delayMs + swing) * framesPerMs).coerceAtLeast(1f)
                    val copy = lines[channel].read(delay)
                    lines[channel].write(samples[i] + copy * feedback * strength)
                    samples[i] = (samples[i] + copy * 0.8f * strength) / (1 + 0.4f * strength)
                    i++
                }
                oscillator.advance()
            }
        }
    }
}

/** A slider in swings per second. */
fun speedSlider(id: String, range: ClosedFloatingPointRange<Float>, step: Float, default: Float) =
    SliderControl(id, R.string.effect_speed, range, step, default) {
        getString(R.string.value_per_second, it)
    }
