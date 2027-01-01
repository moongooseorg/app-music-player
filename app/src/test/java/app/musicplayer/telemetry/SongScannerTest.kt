package app.musicplayer.telemetry

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import app.musicplayer.FakePhone
import app.musicplayer.Song
import app.musicplayer.SongRepository
import app.musicplayer.effects.decibelsToGain
import app.musicplayer.idleMain
import app.musicplayer.waitUntil
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
class SongScannerTest {

    private lateinit var phone: FakePhone
    private lateinit var scanner: SongScanner
    private lateinit var store: MetricsStore
    private var scope = MainScope()
    private val measured: MutableList<Long> = Collections.synchronizedList(mutableListOf())

    /** Songs that take forever to decode. */
    @Volatile private var endless = emptySet<Long>()
    private val decoding: MutableSet<Long> = Collections.synchronizedSet(mutableSetOf())
    private val loud = Loudness(-10f, 0f)
    private val metrics = SongMetrics(loud, 128f)

    /** Of song 3, which brings the average of the three songs to -12. */
    private val quiet = SongMetrics(Loudness(-16f, -9f), 90f)
    private val loudGain = decibelsToGain(-2f)

    @Before
    fun setUp() {
        phone = FakePhone()
        store = MetricsStore(phone.app)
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
        scanner = SongScanner(store, scope) { id, checkActive ->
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
            if (id == 3L) quiet else metrics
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
        assertEquals(loudGain, store.gain(1))

        phone.mediaStore.add(4, "New")
        check()
        assertEquals(1, state.remaining)
        assertTrue(state.scannedBefore)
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
        assertEquals(loudGain, store.gain(20))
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
        store = MetricsStore(phone.app)
        open()
        check()
        waitUntil("the scan ends") { !state.scanning && !state.checking }
        assertEquals(listOf(2L), measured)
        assertEquals(0, state.remaining)
    }

    @Test
    fun aSingleSongCanBeProcessedAndProcessedAgain() {
        check()
        val song = runBlocking { SongRepository(phone.app).loadSongs() }.first { it.id == 2L }
        repeat(2) {
            scanner.processOnly(song)
            assertEquals(2L, scanner.single.value)
            waitUntil("the song is processed") { scanner.single.value == null }
        }
        assertEquals(listOf(2L, 2L), measured)
        assertEquals(metrics, store.metricsOf(2))
        assertEquals(2, state.remaining)
        assertFalse(state.scanning || state.scannedBefore)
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
        assertTrue(MetricsStore(phone.app).throttle.value)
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
    fun overridesWorkWithoutProcessingAndKeepTheCalculatedValues() {
        check()
        store.override(1) { it.copy(change = 3f) }
        store.override(1) { it.copy(bpm = 90f) }
        assertEquals(decibelsToGain(3f), store.gain(1))
        assertEquals(1f, store.gain(2))

        scan()
        assertEquals(metrics, store.metricsOf(1))
        assertEquals(Overrides(3f, 90f), store.overridesOf(1))
        assertEquals(decibelsToGain(3f), store.gain(1))

        // Reads everything back from storage, for a file that was moved.
        phone.mediaStore.move(1, newId = 20, folder = "Music/Sorted/")
        store = MetricsStore(phone.app)
        open()
        check()
        assertEquals(Overrides(3f, 90f), store.overridesOf(20))
        assertEquals(metrics, store.metricsOf(20))

        store.override(20) { Overrides() }
        assertEquals(loudGain, store.gain(20))
        store.setNormalize(false)
        store.override(20) { it.copy(change = 3f) }
        assertEquals(1f, store.gain(20))
    }

    @Test
    fun songsMeasuredBeforeThereWasABpmKeepTheirLoudnessAndAreProcessedAgain() {
        check()
        scan()
        assertTrue(state.scannedBefore)
        // Back to how the storage was before.
        SQLiteDatabase.openDatabase(phone.app.getDatabasePath("loudness.db").path, null, 0).use {
            it.execSQL("ALTER TABLE songs DROP COLUMN bpm")
            it.execSQL("ALTER TABLE songs DROP COLUMN processing")
            it.execSQL("DROP TABLE overrides")
            it.version = 1
        }
        store = MetricsStore(phone.app)
        open()
        check()
        assertEquals(SongMetrics(loud, null), store.metricsOf(1))
        assertEquals(loudGain, store.gain(1))
        assertEquals(3, state.remaining)
        assertFalse(state.scannedBefore)
        scan()
        assertEquals(metrics, store.metricsOf(1))
        assertEquals(0, state.remaining)
    }

    @Test
    fun everySongIsBroughtToTheAverageOfAllSongs() {
        check()
        assertNull(store.average.value)
        val third = runBlocking { SongRepository(phone.app).loadSongs() }.first { it.id == 3L }
        scanner.processOnly(third)
        waitUntil("the song is processed") { scanner.single.value == null }
        // There is nothing to compare it with yet.
        assertEquals(0f, store.changeOf(3))

        endless = setOf(2)
        scanner.start()
        waitUntil("another song is measured") { state.remaining == 1 }
        // The volume only changes once the scan is over.
        assertEquals(-16f, store.average.value)
        endless = emptySet()
        waitUntil("the scan ends") { !state.scanning && !state.checking }
        assertEquals(-12f, store.average.value)
        assertEquals(listOf(-2f, -2f, 4f), (1L..3L).map(store::changeOf))

        // The user's own changes do not count, and it is known again after a restart.
        store.override(1) { it.copy(change = 5f) }
        store = MetricsStore(phone.app)
        waitUntil("the metrics are loaded") { store.average.value != null }
        assertEquals(-12f, store.average.value)
    }

    @Test
    fun normalizationIsOffUntilSwitchedOnAndIsRemembered() {
        phone.app.getSharedPreferences("loudness", Context.MODE_PRIVATE).edit().clear().commit()
        assertFalse(MetricsStore(phone.app).normalize.value)

        check()
        scan()
        store.setNormalize(false)
        assertEquals(1f, store.gain(1))
        assertFalse(MetricsStore(phone.app).normalize.value)
        store.setNormalize(true)
        assertEquals(loudGain, store.gain(1))
        assertTrue(MetricsStore(phone.app).normalize.value)
    }
}
