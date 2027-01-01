package app.musicplayer.loudness

import android.content.Context
import app.musicplayer.FakePhone
import app.musicplayer.Song
import app.musicplayer.SongRepository
import app.musicplayer.idleMain
import app.musicplayer.waitUntil
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoudnessScannerTest {

    private lateinit var phone: FakePhone
    private lateinit var scanner: LoudnessScanner
    private lateinit var store: LoudnessStore
    private var scope = MainScope()
    private val measured: MutableList<Long> = Collections.synchronizedList(mutableListOf())

    /** Songs that take forever to decode. */
    @Volatile private var endless = emptySet<Long>()
    private val decoding: MutableSet<Long> = Collections.synchronizedSet(mutableSetOf())
    private val loud = Loudness(-10f, 0f)

    @Before
    fun setUp() {
        phone = FakePhone()
        store = LoudnessStore(phone.app)
        store.setNormalize(true)
        store.setThrottle(false)
        for (id in 1L..3L) phone.mediaStore.add(id, "Song $id")
        open()
    }

    @After
    fun tearDown() {
        scope.cancel()
        phone.service.destroy()
    }

    private fun open() {
        scope.cancel()
        scope = MainScope()
        scanner = LoudnessScanner(store, scope) { id, checkActive ->
            decoding += id
            try {
                while (id in endless) {
                    checkActive()
                    Thread.sleep(1)
                }
            } finally {
                decoding -= id
            }
            checkActive()
            measured += id
            if (id == 9L) throw IOException("Broken")
            loud
        }
    }

    private val state get() = scanner.state.value

    private fun check() {
        scanner.check(runBlocking { SongRepository(phone.app).loadSongs() })
        waitUntil("the library is checked") { !state.checking }
    }

    private fun scan() {
        scanner.start()
        waitUntil("the scan ends") { !state.scanning && !state.checking }
    }

    @Test
    fun findsUnprocessedSongsWithoutMeasuringThem() {
        check()
        assertEquals(ScanState(checking = false, processed = 0, remaining = 3), state)
        assertFalse(state.canNormalize)
        assertTrue(state.isNeeded)
        assertEquals(emptyList<Long>(), measured)
        assertEquals(1f, store.gain(1))
    }

    @Test
    fun onlyNewSongsAreMeasuredNextTime() {
        check()
        scan()
        assertEquals(listOf(1L, 2L, 3L), measured.sorted())
        assertFalse(state.isNeeded)
        assertEquals(loud.gain, store.gain(1))

        phone.mediaStore.add(4, "New")
        check()
        assertEquals(1, state.remaining)
        assertTrue(state.scannedBefore && state.canNormalize)
        measured.clear()
        scan()
        assertEquals(listOf(4L), measured)
    }

    @Test
    fun movedSongsKeepTheirLoudness() {
        check()
        scan()
        phone.mediaStore.move(1, newId = 20, folder = "Music/Sorted/")
        check()
        assertEquals(0, state.remaining)
        assertEquals(loud.gain, store.gain(20))
    }

    @Test
    fun unreadableSongsAreListedAndNotTriedAgain() {
        phone.mediaStore.add(9, "Broken")
        phone.mediaStore.add(10, "Missing", playable = false)
        check()
        scan()
        assertEquals(listOf(9L, 10L), state.unreadable.map(Song::id).sorted())
        assertEquals(0, state.remaining)
        assertEquals(1f, store.gain(9))
        measured.clear()
        scan()
        assertEquals(emptyList<Long>(), measured)
    }

    @Test
    fun aScanCutShortGoesOnWhenTheAppIsOpenedAgain() {
        endless = setOf(2)
        check()
        scanner.start()
        waitUntil("the other songs are measured") { state.scanning && state.remaining == 1 }
        scope.cancel()

        endless = emptySet()
        measured.clear()
        // Reads everything back from storage, as after a restart or an update.
        store = LoudnessStore(phone.app)
        open()
        check()
        waitUntil("the scan ends") { !state.scanning && !state.checking }
        assertEquals(listOf(2L), measured)
        assertEquals(0, state.remaining)
    }

    @Test
    fun aStoppedScanStaysStopped() {
        endless = setOf(1, 2, 3)
        check()
        scanner.start()
        waitUntil("the scan runs") { state.scanning && !state.checking }
        scanner.stop()
        waitUntil("the scan stops") { !state.scanning && !state.checking }
        check()
        assertFalse(state.scanning)
        assertTrue(state.isNeeded)
        assertFalse(state.scannedBefore)
        assertEquals(emptyList<Long>(), measured)
    }

    @Test
    fun aThrottledScanMeasuresOneSongAtATime() {
        endless = setOf(1, 2, 3)
        store.setThrottle(true)
        assertTrue(LoudnessStore(phone.app).throttle.value)
        check()
        scanner.start()
        for (remaining in 3 downTo 1) {
            waitUntil("a song is decoded") { state.remaining == remaining && decoding.size == 1 }
            // Gives a second song the chance to start, which it must not take.
            repeat(20) {
                idleMain()
                Thread.sleep(5)
                assertEquals(1, decoding.size)
            }
            endless = endless - decoding.toSet()
        }
        waitUntil("the scan ends") { !state.scanning && !state.checking }
        assertEquals(listOf(1L, 2L, 3L), measured.sorted())
    }

    @Test
    fun throttlingCanBeSwitchedOffDuringAScan() {
        // Phones with few processor cores never scan songs side by side.
        assumeTrue(Runtime.getRuntime().availableProcessors() >= 4)
        endless = setOf(1, 2, 3)
        store.setThrottle(true)
        check()
        scanner.start()
        waitUntil("a song is decoded") { decoding.size == 1 }
        store.setThrottle(false)
        waitUntil("more songs are decoded") { decoding.size >= 2 }
        endless = emptySet()
        waitUntil("the scan ends") { !state.scanning && !state.checking }
        assertEquals(listOf(1L, 2L, 3L), measured.sorted())
    }

    @Test
    fun normalizationIsOffUntilSwitchedOnAndIsRemembered() {
        phone.app.getSharedPreferences("loudness", Context.MODE_PRIVATE).edit().clear().commit()
        assertFalse(LoudnessStore(phone.app).normalize.value)

        check()
        scan()
        store.setNormalize(false)
        assertEquals(1f, store.gain(1))
        assertFalse(LoudnessStore(phone.app).normalize.value)
        store.setNormalize(true)
        assertEquals(loud.gain, store.gain(1))
        assertTrue(LoudnessStore(phone.app).normalize.value)
    }
}
