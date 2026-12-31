package app.musicplayer

import android.content.Context
import androidx.core.content.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * The ids of the songs heard in each listening session, newest session first. A session ends once
 * nothing has played for [SESSION_BREAK_MS].
 */
data class ListeningSessions(
    val sessions: List<Set<Long>> = emptyList(),
    val lastPlayedAt: Long = 0,
) {
    /** A song counts as heard the moment it starts playing. */
    fun started(songId: Long, now: Long): ListeningSessions {
        val current = sessions.firstOrNull()
        val changed = if (current == null || now - lastPlayedAt >= SESSION_BREAK_MS) {
            listOf(setOf(songId)) + sessions
        } else {
            listOf(current + songId) + sessions.drop(1)
        }
        return ListeningSessions(changed.take(MAX_SESSIONS), now)
    }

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
        val sessions = preferences.getString(SESSIONS, null).orEmpty().split(';')
            .map { it.split(',').mapNotNull(String::toLongOrNull).toSet() }
            .filter(Set<Long>::isNotEmpty)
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

/** Adds each song to the history as it starts playing. */
class ListeningRecorder(
    private val player: Player,
    private val history: ListeningHistory,
) : Player.Listener {

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        val now = System.currentTimeMillis()
        if (isPlaying) recordStart(now) else history.change { it.stopped(now) }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (!player.isPlaying) return
        // One song ran on into the next, so there was no break, however long the first one was.
        val now = System.currentTimeMillis()
        history.change { it.stopped(now) }
        recordStart(now)
    }

    private fun recordStart(now: Long) {
        val songId = player.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        history.change { it.started(songId, now) }
    }
}
