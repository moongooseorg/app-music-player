package app.musicplayer.telemetry

import android.media.MediaCodec
import app.musicplayer.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [remaining] is 0 until the library has been checked. */
data class ScanState(
    val checking: Boolean = true,
    val scanning: Boolean = false,
    val processed: Int = 0,
    val remaining: Int = 0,
    val unreadable: List<Song> = emptyList(),
    /** Whether everything was scanned before, which means that what [remaining] counts is new. */
    val scannedBefore: Boolean = false,
) {
    val isNeeded: Boolean get() = remaining > 0 && !scanning
}

/**
 * Finds songs with unknown metrics and measures them when asked to. Stops along with the [scope],
 * which must use the main thread, and then goes on at the next [check].
 */
class SongScanner(
    private val store: MetricsStore,
    private val scope: CoroutineScope,
    private val measure: (songId: Long, checkActive: () -> Unit) -> SongMetrics,
) {
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private val _single = MutableStateFlow<Long?>(null)

    /** The song that is being processed by [processOnly]. */
    val single: StateFlow<Long?> = _single.asStateFlow()

    private var library = emptyList<Song>()
    private var job: Job? = null

    fun check(songs: List<Song>) {
        if (job?.isActive == true && songs == library) return
        library = songs
        restart()
    }

    fun start() {
        store.scanning = true
        restart()
    }

    fun stop() {
        store.scanning = false
        restart()
    }

    /** Leaves the rest of the library alone, and measures the song even if that was done before. */
    fun processOnly(song: Song) {
        if (_single.value != null) return
        _single.value = song.id
        scope.launch {
            try {
                process(song)
                store.updateAverage()
                // While the library is being checked, that is about to publish this as well.
                if (!_state.value.checking) publish(library)
            } finally {
                _single.value = null
            }
        }
    }

    private fun restart() {
        val previous = job
        val songs = library
        job = scope.launch {
            _state.value = _state.value.copy(checking = true, scanning = store.scanning)
            previous?.cancelAndJoin()
            store.identify(songs)
            // The scan before this one may have been stopped halfway.
            store.updateAverage()
            publish(songs)
            if (!store.scanning) return@launch
            scan(songs)
            store.updateAverage()
            store.scanning = false
            publish(songs)
        }
    }

    private suspend fun scan(songs: List<Song>) = coroutineScope {
        val running = MutableStateFlow(0)
        // Throttling can be switched during a scan, and then applies from the next song on.
        val canStart = combine(running, store.throttle) { count, throttle ->
            count < if (throttle) 1 else workers
        }
        for (song in songs.filter(::isWaiting)) {
            canStart.first { it }
            running.value++
            launch {
                // A copy of this song may have been measured in the meantime.
                if (!store.isProcessed(song)) process(song)
                publish(songs)
                running.value--
            }
        }
    }

    private suspend fun process(song: Song) {
        val metrics = try {
            withContext(Dispatchers.IO) { measure(song.id) { ensureActive() } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: MediaCodec.CodecException) {
            // The phone may only have been too busy, in which case the song stays unprocessed.
            if (e.isTransient || e.errorCode in busyErrors) return
            null
        } catch (_: Exception) {
            null
        }
        store.save(song, metrics)
    }

    private fun isWaiting(song: Song) = !store.isProcessed(song) && !store.isUnreadable(song)

    private fun publish(songs: List<Song>) {
        val remaining = songs.count(::isWaiting)
        if (songs.isNotEmpty() && remaining == 0) store.scannedBefore = true
        _state.value = ScanState(
            checking = false,
            scanning = store.scanning,
            processed = songs.size - remaining,
            remaining = remaining,
            unreadable = songs.filter(store::isUnreadable),
            scannedBefore = store.scannedBefore,
        )
    }

    private companion object {
        /** Leaves most of the phone free for playing music. */
        val workers = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        val busyErrors = setOf(
            MediaCodec.CodecException.ERROR_INSUFFICIENT_RESOURCE,
            MediaCodec.CodecException.ERROR_RECLAIMED,
        )
    }
}
