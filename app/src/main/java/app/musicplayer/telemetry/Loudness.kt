package app.musicplayer.telemetry

import app.musicplayer.effects.decibelsToGain

/** How loud a whole song is, in LUFS, and the decibels of its [peak], where 0 is full scale. */
data class Loudness(val level: Float, val peak: Float) {

    /** The decibels that would make the song exactly as loud as the others. */
    val wantedChange: Float get() = TARGET - level

    /**
     * The decibels the song is changed by. Quiet songs with loud moments are raised less, as those
     * moments would be squashed by the limiter.
     */
    val change: Float get() = minOf(wantedChange, MAX_BOOST, MAX_OVERSHOOT - peak)

    /** What to multiply the song by. */
    val gain: Float get() = decibelsToGain(change)

    companion object {
        const val TARGET = -16f
        private const val MAX_BOOST = 12f
        private const val MAX_OVERSHOOT = 6f

        /** For songs without any sound to measure, which are left as they are. */
        val SILENT = Loudness(TARGET, 0f)
    }
}
