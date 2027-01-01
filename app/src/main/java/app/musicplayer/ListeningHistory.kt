package app.musicplayer

import android.content.Context
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The ids of the songs heard in each listening session, newest session first. Songs of which at least
 * half was played are left out, so that they keep coming up. A session ends once nothing has played
 * for [SESSION_BREAK_MS].
 */
data class ListeningSessions(
    val sessions: List<Set<Long>> = emptyList(),
    val lastPlayedAt: Long = 0,
) {
    /** A song counts as heard the moment it starts playing, until it is [enjoyed]. */
    fun started(songId: Long, now: Long): ListeningSessions {
        val resumed = resumed(now)
        val current = resumed.sessions.first() + songId
        return resumed.copy(sessions = listOf(current) + resumed.sessions.drop(1))
    }

    /** Playback goes on, in a new session if there was a long break. */
    fun resumed(now: Long): ListeningSessions {
        val isNew = sessions.isEmpty() || now - lastPlayedAt >= SESSION_BREAK_MS
        val changed = if (isNew) listOf(emptySet<Long>()) + sessions else sessions
        return ListeningSessions(changed.take(MAX_SESSIONS), now)
    }

    /** Forgets that the song was heard, now and in earlier sessions. */
    fun enjoyed(songId: Long) = copy(sessions = sessions.map { it - songId })

    fun stopped(now: Long) = copy(lastPlayedAt = now)

    companion object {
        const val MAX_SESSIONS = 10
        const val SESSION_BREAK_MS = 4 * 60 * 60 * 1000L
    }
}

/**
 * Moves songs heard in a session to the back, from the oldest session to the newest. Those heard
 * most recently therefore end up last. Songs that are not told apart by this keep their order.
 */
fun <T> List<T>.recentlyHeardLast(sessions: List<Set<Long>>, songId: (T) -> Long?): List<T> =
    sessions.foldRight(this) { heard, order ->
        val (recent, others) = order.partition { songId(it) in heard }
        others + recent
    }

/** Remembers the sessions, and shares them between the app and the playback service. */
class ListeningHistory internal constructor(context: Context) {

    private val preferences = context.getSharedPreferences("listening", Context.MODE_PRIVATE)

    var current: ListeningSessions = load()
        private set

    fun change(change: (ListeningSessions) -> ListeningSessions) {
        current = change(current)
        preferences.edit {
            putString(SESSIONS, current.sessions.joinToString(";") { it.joinToString(",") })
            putLong(LAST_PLAYED, current.lastPlayedAt)
        }
    }

    private fun load(): ListeningSessions {
        val saved = preferences.getString(SESSIONS, null).orEmpty()
        // Sessions without skipped songs are kept, as they still show when a break was.
        val sessions = (if (saved.isEmpty()) emptyList() else saved.split(';'))
            .map { it.split(',').mapNotNull(String::toLongOrNull).toSet() }
        return ListeningSessions(sessions, preferences.getLong(LAST_PLAYED, 0))
    }

    companion object {
        private const val SESSIONS = "sessions"
        private const val LAST_PLAYED = "last_played"
        private var shared: ListeningHistory? = null

        @Synchronized
        fun get(context: Context): ListeningHistory =
            shared ?: ListeningHistory(context.applicationContext).also { shared = it }
    }
}

/**
 * Adds each song to the history as it starts playing, and takes it out again once half of it has
 * been played. What stays in the history are the songs that were skipped.
 */
class ListeningRecorder(
    private val player: Player,
    private val history: ListeningHistory,
    private val scope: CoroutineScope,
) : Player.Listener {

    /** How much of the current song has been played, leaving out the parts that were jumped over. */
    private var playedMs = 0L
    private var countedToMs = 0L
    private var durationMs = C.TIME_UNSET
    private var enjoyed = false
    private var countedSongId: Long? = null
    private var counting: Job? = null

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        val now = System.currentTimeMillis()
        counting?.cancel()
        if (isPlaying) {
            recordStart(now)
            countedToMs = player.currentPosition
            counting = scope.launch {
                while (true) {
                    delay(COUNT_INTERVAL_MS)
                    count()
                }
            }
        } else {
            count()
            history.change { it.stopped(now) }
        }
    }

    /** Comes before the transition when the song changes, so this still counts for the old one. */
    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        countTo(oldPosition.positionMs)
        countedToMs = newPosition.positionMs
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // A song on repeat has already had its chance to be skipped.
        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
            playedMs = 0
            countedToMs = player.currentPosition
            durationMs = C.TIME_UNSET
            enjoyed = false
            countedSongId = mediaItem?.mediaId?.toLongOrNull()
        }
        if (!player.isPlaying) return
        // One song ran on into the next, so there was no break, however long the first one was.
        val now = System.currentTimeMillis()
        history.change { it.stopped(now) }
        recordStart(now)
    }

    private fun count() {
        durationMs = player.duration
        countTo(player.currentPosition)
    }

    private fun countTo(positionMs: Long) {
        playedMs += (positionMs - countedToMs).coerceAtLeast(0)
        countedToMs = positionMs
        if (enjoyed || durationMs == C.TIME_UNSET || playedMs * 2 < durationMs) return
        val songId = countedSongId ?: return
        enjoyed = true
        history.change { it.enjoyed(songId) }
    }

    private fun recordStart(now: Long) {
        val songId = countedSongId ?: return
        history.change { if (enjoyed) it.resumed(now) else it.started(songId, now) }
    }

    private companion object {
        const val COUNT_INTERVAL_MS = 1_000L
    }
}
