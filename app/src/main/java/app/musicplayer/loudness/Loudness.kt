package app.musicplayer.loudness

import app.musicplayer.effects.decibelsToGain

/** How loud a whole song is, in LUFS, and the decibels of its [peak], where 0 is full scale. */
data class Loudness(val level: Float, val peak: Float) {

    /**
     * What to multiply the song by to make it as loud as the others. Quiet songs with loud moments
     * are raised less, as those moments would be squashed by the limiter.
     */
    val gain: Float
        get() = decibelsToGain(minOf(TARGET - level, MAX_BOOST, MAX_OVERSHOOT - peak))

    companion object {
        private const val TARGET = -16f
        private const val MAX_BOOST = 12f
        private const val MAX_OVERSHOOT = 6f

        /** For songs without any sound to measure, which are left as they are. */
        val SILENT = Loudness(TARGET, 0f)
    }
}
