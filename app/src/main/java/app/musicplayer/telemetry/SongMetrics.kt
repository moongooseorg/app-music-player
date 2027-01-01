package app.musicplayer.telemetry

/** What processing finds out about a song. [bpm] is null when it has no clear beat. */
data class SongMetrics(val loudness: Loudness, val bpm: Float?)

/** What the user says about a song instead, where null leaves it to the [SongMetrics]. */
data class Overrides(
    /** The change of the volume, in decibels. */
    val change: Float? = null,
    val bpm: Float? = null,
) {
    companion object {
        const val MAX_CHANGE = 12f
        val BPM_RANGE = 20f..300f
    }
}
