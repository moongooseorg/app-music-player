package app.musicplayer.effects

import app.musicplayer.R
import kotlin.math.pow

private val amount = percentSlider("levelling")

/** Turns quiet parts up and loud parts down. */
object VolumeLevelling : AudioEffect(R.string.effect_levelling, listOf(amount)) {

    /** The loudness everything is moved towards, about that of a typical song. */
    private val targetPower = decibelsToGain(-16f).pow(2)

    /** Anything quieter is taken for silence or hiss, which should not be turned up. */
    private val silencePower = decibelsToGain(-55f).pow(2)
    private const val MAX_GAIN = 4f
    private const val FRAMES_PER_UPDATE = 64

    override fun createProcessor(sampleRate: Int, channels: Int) = object : EffectProcessor {
        private val rise = smoothingFactor(0.05f, sampleRate)
        private val fall = smoothingFactor(0.8f, sampleRate)
        private val gain = Smoothed(sampleRate).apply { target = 1f }
        private var power = targetPower
        private var strength = 0f
        private var framesUntilUpdate = 0

        override fun update(settings: EffectSettings) {
            strength = 0.8f * settings[amount] / 100
        }

        override fun process(samples: FloatArray, frames: Int) {
            for (frame in 0 until frames) {
                val indices = frame * channels until (frame + 1) * channels
                var sum = 0f
                for (i in indices) sum += samples[i] * samples[i]
                val now = sum / channels
                power += (now - power) * if (now > power) rise else fall
                if (--framesUntilUpdate < 0) {
                    framesUntilUpdate = FRAMES_PER_UPDATE
                    if (power > silencePower) {
                        gain.target = (targetPower / power).pow(strength / 2).coerceAtMost(MAX_GAIN)
                    }
                }
                val gain = gain.next()
                for (i in indices) samples[i] *= gain
            }
        }
    }
}
