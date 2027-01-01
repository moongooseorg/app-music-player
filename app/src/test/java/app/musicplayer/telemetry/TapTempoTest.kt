package app.musicplayer.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TapTempoTest {
    private val taps = TapTempo()

    @Test
    fun unevenTapsAreAveraged() {
        assertEquals(listOf(null, null, null), listOf(0L, 510L, 990L).map(taps::tap))
        assertEquals(120f, taps.tap(1_500)!!, 0.01f)
    }

    @Test
    fun aPauseStartsOver() {
        for (time in 0L..2_000L step 500) taps.tap(time)
        assertNull(taps.tap(10_000))
        taps.tap(11_000)
        taps.tap(12_000)
        assertEquals(60f, taps.tap(13_000)!!, 0.01f)
    }
}
