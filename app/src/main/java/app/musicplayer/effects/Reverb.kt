package app.musicplayer.effects

import app.musicplayer.R
import kotlin.math.sqrt

/** [size] scales the distance between the walls, and [reflection] is how much they send back. */
private enum class Room(val label: Int, val size: Float, val reflection: Float, val damping: Float) {
    SMALL(R.string.room_small, 0.7f, 0.70f, 0.4f),
    HALL(R.string.room_hall, 1.0f, 0.86f, 0.25f),
    CATHEDRAL(R.string.room_cathedral, 1.5f, 0.93f, 0.2f),
}

private val amount = percentSlider("reverb")
private val room = ChoiceControl("reverb_room", R.string.reverb_room, Room.entries.map(Room::label), default = 1f)

object Reverb : AudioEffect(R.string.effect_reverb, listOf(amount, room)) {

    override fun isNeutral(settings: EffectSettings) = settings[amount] == 0f

    override fun createProcessor(sampleRate: Int, channels: Int) = object : EffectProcessor {
        private val strength = Smoothed(sampleRate)
        private var current: Room? = null
        private var tails = emptyArray<ReverbTail>()

        override fun update(settings: EffectSettings) {
            strength.target = settings[amount] / 100
            val chosen = Room.entries[settings[room].toInt()]
            if (chosen != current) {
                current = chosen
                tails = Array(channels) { ReverbTail(chosen, sampleRate, it) }
            }
        }

        override fun process(samples: FloatArray, frames: Int) {
            for (frame in 0 until frames) {
                val strength = strength.next()
                val start = frame * channels
                var sum = 0f
                for (i in start until start + channels) sum += samples[i]
                val input = sum / channels
                for (channel in 0 until channels) {
                    val tail = tails[channel].next(input)
                    val i = start + channel
                    samples[i] = samples[i] * (1 - 0.5f * strength) + tail * strength
                }
            }
        }
    }
}

/**
 * The Freeverb design: eight echoes side by side build up the tail, and four more in a row blur
 * them together. The delays are its well-known ones, in frames at 44.1 kHz.
 */
private class ReverbTail(room: Room, sampleRate: Int, channel: Int) {
    private val combs = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        .map { Comb(length(it, channel, sampleRate, room.size), room.reflection, room.damping) }
        .toTypedArray()
    private val blurs = intArrayOf(556, 441, 341, 225)
        .map { Blur(length(it, channel, sampleRate, 1f)) }
        .toTypedArray()

    /** Makes the tail about as loud as the sound itself, whatever the room. */
    private val level = sqrt((1 - room.reflection * room.reflection) / combs.size)

    /** Slightly different on each side, which makes the room sound wide. */
    private fun length(frames: Int, channel: Int, sampleRate: Int, size: Float) =
        ((frames * size + channel * 23) * sampleRate / 44_100).toInt().coerceAtLeast(1)

    fun next(input: Float): Float {
        var sum = 0f
        for (comb in combs) sum += comb.next(input)
        for (blur in blurs) sum = blur.next(sum)
        return sum * level
    }

    private class Comb(length: Int, private val reflection: Float, private val damping: Float) {
        private val buffer = FloatArray(length)
        private var index = 0
        private var damped = 0f

        fun next(input: Float): Float {
            val out = buffer[index]
            damped = out + (damped - out) * damping
            buffer[index] = input + damped * reflection
            if (++index == buffer.size) index = 0
            return out
        }
    }

    private class Blur(length: Int) {
        private val buffer = FloatArray(length)
        private var index = 0

        fun next(input: Float): Float {
            val delayed = buffer[index]
            buffer[index] = input + delayed * 0.5f
            if (++index == buffer.size) index = 0
            return delayed - input
        }
    }
}
