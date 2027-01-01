package app.musicplayer

import app.musicplayer.ListeningSessions.Companion.MAX_SESSIONS
import app.musicplayer.ListeningSessions.Companion.SESSION_BREAK_MS
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ListeningHistoryTest {

    private fun order(songs: List<Long>, vararg newestFirst: Set<Long>) =
        songs.recentlyHeardLast(newestFirst.toList()) { it }

    @Test
    fun withoutHistoryTheOrderIsKept() {
        assertEquals(listOf(3L, 1L, 2L), order(listOf(3, 1, 2)))
        assertEquals(listOf(3L, 1L, 2L), order(listOf(3, 1, 2), emptySet()))
        assertEquals(emptyList<Long>(), order(emptyList(), setOf(1)))
    }

    @Test
    fun songsFromOneSessionMoveBackTogetherInTheirRandomOrder() =
        assertEquals(listOf(4L, 2L, 5L, 3L, 1L), order(listOf(5, 4, 3, 2, 1), setOf(1, 3, 5)))

    @Test
    fun theMostRecentSessionEndsUpLast() = assertEquals(
        // 5 and 6 were never heard.
        listOf(5L, 6L, 4L, 3L, 2L, 1L),
        order(listOf(1, 2, 3, 4, 5, 6), setOf(1), setOf(2), setOf(3), setOf(4)),
    )

    @Test
    fun aSongHeardInSeveralSessionsCountsByItsLatest() =
        assertEquals(listOf(3L, 2L, 1L), order(listOf(1, 2, 3), setOf(1), setOf(2), setOf(1, 3)))

    @Test
    fun olderSessionsDecideBetweenSongsOfTheSameSession() =
        assertEquals(listOf(2L, 1L), order(listOf(1, 2), setOf(1, 2), setOf(1)))

    @Test
    fun songsOutsideTheQueueAreIgnored() =
        assertEquals(listOf(2L, 1L), order(listOf(1, 2), setOf(1, 99)))

    @Test
    fun matchesMovingSongsOneSessionAtATime() {
        val random = Random(1)
        repeat(500) {
            val songs = (1L..30L).shuffled(random)
            val sessions = List(MAX_SESSIONS) { songs.filter { random.nextInt(4) == 0 }.toSet() }
            val expected = songs.toMutableList()
            for (heard in sessions.reversed()) {
                for (song in expected.toList()) {
                    if (song in heard) {
                        expected.remove(song)
                        expected.add(song)
                    }
                }
            }
            assertEquals(expected, songs.recentlyHeardLast(sessions) { it })
        }
    }

    @Test
    fun aSessionLastsUntilALongBreak() {
        val first = ListeningSessions().started(1, now = 0).stopped(60_000)
        val same = first.started(2, 60_000 + SESSION_BREAK_MS - 1)
        assertEquals(listOf(setOf(1L, 2L)), same.sessions)

        val next = first.started(2, 60_000 + SESSION_BREAK_MS)
        assertEquals(listOf(setOf(2L), setOf(1L)), next.sessions)
    }

    @Test
    fun aLongSongIsNotABreak() {
        val sessions = ListeningSessions().started(1, now = 0)
            .stopped(SESSION_BREAK_MS * 2)
            .started(2, SESSION_BREAK_MS * 2)
        assertEquals(listOf(setOf(1L, 2L)), sessions.sessions)
    }

    @Test
    fun onlyTheLastTenSessionsAreKept() {
        val sessions = (1L..12L).fold(ListeningSessions()) { all, id ->
            all.started(id, now = id * SESSION_BREAK_MS)
        }
        assertEquals((12L downTo 3L).map { setOf(it) }, sessions.sessions)
    }

    @Test
    fun theHistorySurvivesClosingTheApp() {
        val app = RuntimeEnvironment.getApplication()
        val history = ListeningHistory(app)
        assertEquals(ListeningSessions(), history.current)

        val sessions = ListeningSessions(listOf(setOf(1, 2), setOf(3)), lastPlayedAt = 5)
        history.change { sessions }
        assertEquals(sessions, ListeningHistory(app).current)
    }

    @Test
    fun anEnjoyedSongIsForgottenInEverySession() {
        val sessions = ListeningSessions(listOf(setOf(1, 2), setOf(1), setOf(3)), lastPlayedAt = 5)
        assertEquals(
            ListeningSessions(listOf(setOf(2), emptySet(), setOf(3)), lastPlayedAt = 5),
            sessions.enjoyed(1),
        )
    }

    @Test
    fun sessionsWithoutSkippedSongsSurviveClosingTheApp() {
        val app = RuntimeEnvironment.getApplication()
        val sessions = ListeningSessions(listOf(emptySet(), setOf(3)), lastPlayedAt = 5)
        ListeningHistory(app).change { sessions }
        assertEquals(sessions, ListeningHistory(app).current)
    }
}
