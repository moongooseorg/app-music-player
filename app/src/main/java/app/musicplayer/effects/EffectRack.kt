package app.musicplayer.effects

import kotlin.math.abs

/** Runs the effects that are in use, one after the other, on one stream of audio. */
class EffectRack(sampleRate: Int, private val channels: Int) {

    private val slots = effectGroups.filterIsInstance<AudioEffect>()
        .map { EffectSlot(it, sampleRate, channels) }
    private val limiter = Limiter(sampleRate, channels)
    private val volume = Smoothed(sampleRate)

    /** Whether the sound would come out exactly as it went in. */
    fun isIdle(settings: EffectSettings, gain: Float): Boolean {
        volume.target = gain
        return gain == 1f && volume.isSettled && slots.all { it.isIdle(settings) }
    }

    fun process(samples: FloatArray, frames: Int, settings: EffectSettings, gain: Float) {
        volume.target = gain
        for (frame in 0 until frames) {
            val now = volume.next()
            for (i in frame * channels until (frame + 1) * channels) samples[i] *= now
        }
        slots.forEach { it.process(samples, frames, settings) }
        limiter.process(samples, frames)
    }
}

/** Fades its effect in and out, since switching at once would click. */
private class EffectSlot(
    private val effect: AudioEffect,
    private val sampleRate: Int,
    private val channels: Int,
) {
    /** Null while the effect is not in use. */
    private var processor: EffectProcessor? = null
    private var applied: EffectSettings? = null
    private var original = FloatArray(0)

    /** From 0 for the original sound to 1 for the effect. */
    private var mix = 0f
    private val mixStep = 1f / (FADE_SECONDS * sampleRate)

    private fun isWanted(settings: EffectSettings) = settings.enabled && !effect.isNeutral(settings)

    fun isIdle(settings: EffectSettings) = processor == null && !isWanted(settings)

    fun process(samples: FloatArray, frames: Int, settings: EffectSettings) {
        if (isIdle(settings)) return
        val running = processor
            ?: effect.createProcessor(sampleRate, channels).also { processor = it }
        if (settings != applied) {
            running.update(settings)
            applied = settings
        }

        val target = if (isWanted(settings)) 1f else 0f
        if (mix == target) {
            running.process(samples, frames)
            return
        }
        val size = frames * channels
        if (original.size < size) original = FloatArray(size)
        samples.copyInto(original, endIndex = size)
        running.process(samples, frames)
        val step = if (target > mix) mixStep else -mixStep
        for (frame in 0 until frames) {
            mix = (mix + step).coerceIn(0f, 1f)
            for (i in frame * channels until (frame + 1) * channels) {
                samples[i] = original[i] + (samples[i] - original[i]) * mix
            }
        }
        if (mix == 0f) {
            processor = null
            applied = null
        }
    }

    private companion object {
        const val FADE_SECONDS = 0.02f
    }
}

/** Briefly turns the sound down wherever the effects made it too loud, which would distort. */
private class Limiter(sampleRate: Int, private val channels: Int) {
    private var gain = 1f
    private val release = smoothingFactor(0.2f, sampleRate)

    fun process(samples: FloatArray, frames: Int) {
        for (frame in 0 until frames) {
            val indices = frame * channels until (frame + 1) * channels
            var peak = 0f
            for (i in indices) peak = maxOf(peak, abs(samples[i]))
            val allowed = if (peak > CEILING) CEILING / peak else 1f
            gain = minOf(allowed, gain + (1f - gain) * release)
            for (i in indices) samples[i] *= gain
        }
    }

    private companion object {
        const val CEILING = 0.99f
    }
}
