package app.musicplayer.telemetry

/** Turns taps along to the beat into beats per minute. */
class TapTempo {
    private val taps = ArrayDeque<Long>()

    /** Returns null until there are enough taps in a row. A pause starts over. */
    fun tap(timeMs: Long): Float? {
        if (taps.isNotEmpty() && timeMs - taps.last() > PAUSE_MS) taps.clear()
        taps += timeMs
        if (taps.size > MOST) taps.removeFirst()
        val duration = taps.last() - taps.first()
        if (taps.size < FEWEST || duration == 0L) return null
        return 60_000f * (taps.size - 1) / duration
    }

    private companion object {
        /** Just longer than a beat at the slowest tempo. */
        const val PAUSE_MS = 3_100
        const val FEWEST = 4
        const val MOST = 16
    }
}
