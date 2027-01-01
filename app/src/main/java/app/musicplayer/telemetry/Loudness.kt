package app.musicplayer.telemetry

/** How loud a whole song is, in LUFS, and the decibels of its [peak], where 0 is full scale. */
data class Loudness(val level: Float, val peak: Float) {

    /** The decibels that would make the song exactly as loud as the [average] of all songs. */
    fun wantedChange(average: Float): Float = if (this == SILENT) 0f else average - level

    /**
     * The decibels the song is changed by. Quiet songs with loud moments are raised less, as those
     * moments would be squashed by the limiter.
     */
    fun change(average: Float): Float = minOf(wantedChange(average), MAX_BOOST, MAX_OVERSHOOT - peak)

    companion object {
        private const val MAX_BOOST = 12f
        private const val MAX_OVERSHOOT = 6f

        /** For songs without any sound to measure, which are left as they are. */
        val SILENT = Loudness(-16f, 0f)
    }
}
