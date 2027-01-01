package app.musicplayer

import android.content.ComponentName
import android.content.Intent
import android.provider.MediaStore
import android.view.KeyEvent
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackServiceTest {

    private lateinit var phone: FakePhone
    private lateinit var controller: MediaController
    private var destroyed = false

    @Before
    fun setUp() {
        phone = FakePhone()
        val token = SessionToken(phone.app, ComponentName(phone.app, PlaybackService::class.java))
        val future = MediaController.Builder(phone.app, token).buildAsync()
        waitUntil("the controller connects") { future.isDone }
        controller = future.get()
    }

    @After
    fun tearDown() {
        controller.release()
        if (!destroyed) phone.service.destroy()
        idleMain()
    }

    private fun queue(vararg ids: String, start: Int = 0) {
        controller.shuffleModeEnabled = false
        controller.setMediaItems(ids.map { MediaItem.Builder().setMediaId(it).build() }, start, 0)
        controller.prepare()
        controller.play()
    }

    private fun addSongs(count: Int) = repeat(count) { phone.mediaStore.add(it + 1L, "Song ${it + 1}") }

    /** Delivers a button press the way Android hands one over from a Bluetooth device. */
    private fun press(keyCode: Int) {
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON)
            .setComponent(ComponentName(phone.app, PlaybackService::class.java))
            .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        phone.service.get().onStartCommand(intent, 0, 1)
        idleMain()
    }

    private fun startThreeSongs(start: Int) {
        addSongs(3)
        queue("1", "2", "3", start = start)
        waitUntil("the song is playing") { phone.player.isPlaying }
    }

    @Test
    fun shuffleIsOnWhenServiceStarts() = assertTrue(controller.shuffleModeEnabled)

    @Test
    fun audioIsHandledAsMusic() {
        assertEquals(C.USAGE_MEDIA, phone.player.audioAttributes.usage)
        assertEquals(C.AUDIO_CONTENT_TYPE_MUSIC, phone.player.audioAttributes.contentType)
    }

    @Test
    fun playsTheFileBehindTheMediaId() {
        startThreeSongs(start = 1)
        assertEquals(
            "${MediaStore.Audio.Media.EXTERNAL_CONTENT_URI}/2",
            phone.player.currentMediaItem?.localConfiguration?.uri.toString(),
        )
    }

    @Test
    fun ignoresMediaIdsThatAreNotSongs() {
        addSongs(2)
        queue("1", "not-a-song", "2")
        waitUntil("the queue is set") { phone.player.mediaItemCount > 0 }
        assertEquals(
            listOf("1", "2"),
            (0 until phone.player.mediaItemCount).map { phone.player.getMediaItemAt(it).mediaId },
        )
    }

    @Test
    fun carNextButtonSkipsToNextSong() {
        startThreeSongs(start = 0)
        press(KeyEvent.KEYCODE_MEDIA_NEXT)
        waitUntil("the second song is current") { phone.player.currentMediaItemIndex == 1 }
    }

    @Test
    fun carPreviousButtonRestartsThenGoesBack() {
        startThreeSongs(start = 1)
        phone.player.seekTo(10_000)

        press(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        waitUntil("the song restarts") { phone.player.currentPosition < 3_000 }
        assertEquals(1, phone.player.currentMediaItemIndex)

        press(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        waitUntil("the first song is current") { phone.player.currentMediaItemIndex == 0 }
    }

    private val heard get() = phone.history.current.sessions

    @Test
    fun songsCountAsHeardAsSoonAsTheyPlayEvenWithoutShuffle() {
        startThreeSongs(start = 0)
        assertEquals(listOf(setOf(1L)), heard)

        press(KeyEvent.KEYCODE_MEDIA_NEXT)
        waitUntil("the second song counts as heard") { heard == listOf(setOf(1L, 2L)) }
    }

    @Test
    fun aSongThatFollowsByItselfCountsAsHeard() {
        startThreeSongs(start = 0)
        phone.player.seekTo(59_000)
        waitUntil("the second song counts as heard") { heard == listOf(setOf(1L, 2L)) }
    }

    @Test
    fun aSongPlayedForHalfItsDurationNoLongerCountsAsHeard() {
        phone.history.change { ListeningSessions(listOf(setOf(1, 9))) }
        startThreeSongs(start = 0)
        waitUntil("most of the first half has played") { phone.player.currentPosition >= 25_000 }
        assertTrue(heard.any { 1L in it })
        waitUntil("half the song has played") { phone.player.currentPosition >= 32_000 }
        assertTrue(heard.none { 1L in it })

        phone.player.pause()
        waitUntil("playback pauses") { !phone.player.isPlaying }
        phone.player.play()
        waitUntil("playback resumes") { phone.player.isPlaying }
        assertTrue(heard.none { 1L in it })

        press(KeyEvent.KEYCODE_MEDIA_NEXT)
        waitUntil("the second song counts as heard") { heard.first() == setOf(2L) }
        assertTrue(heard.none { 1L in it })
    }

    @Test
    fun jumpingAheadInASongDoesNotCountAsPlayingIt() {
        startThreeSongs(start = 0)
        phone.player.seekTo(40_000)
        waitUntil("the song plays on") { phone.player.currentPosition >= 45_000 }
        assertEquals(listOf(setOf(1L)), heard)
    }

    @Test
    fun songsThatNeverPlayDoNotCountAsHeard() {
        phone.mediaStore.add(1, "Broken", playable = false)
        phone.mediaStore.add(2, "Fine")
        queue("1", "2")
        waitUntil("the playable song plays") { phone.player.isPlaying }
        assertEquals(listOf(setOf(2L)), heard)
    }

    @Test
    fun aNewQueueContinuesTheSession() {
        startThreeSongs(start = 0)
        queue("3", "2")
        waitUntil("the new song counts as heard") { heard == listOf(setOf(1L, 3L)) }
    }

    @Test
    fun carPauseAndPlayButtonsWork() {
        startThreeSongs(start = 0)
        press(KeyEvent.KEYCODE_MEDIA_PAUSE)
        waitUntil("playback pauses") { !phone.player.playWhenReady }
        press(KeyEvent.KEYCODE_MEDIA_PLAY)
        waitUntil("playback resumes") { phone.player.playWhenReady }
    }

    @Test
    fun skipsSongThatCannotBePlayed() {
        phone.mediaStore.add(1, "Broken", playable = false)
        phone.mediaStore.add(2, "Fine")
        queue("1", "2")
        waitUntil("the playable song plays") {
            phone.player.currentMediaItemIndex == 1 && phone.player.isPlaying
        }
    }

    @Test
    fun stopsWhenTheLastSongCannotBePlayed() {
        phone.mediaStore.add(1, "Broken", playable = false)
        queue("1")
        waitUntil("playback fails") { phone.player.playerError != null }
        assertEquals(Player.STATE_IDLE, phone.player.playbackState)
    }

    @Test
    fun tappingTheNotificationOpensTheApp() {
        val intent = phone.service.get().sessions.single().sessionActivity
        assertNotNull(intent)
        assertEquals(
            MainActivity::class.java.name,
            shadowOf(intent).savedIntent.component?.className,
        )
    }

    @Test
    fun destroyingTheServiceEndsTheSession() {
        phone.service.destroy()
        destroyed = true
        waitUntil("the controller disconnects") { !controller.isConnected }
        assertFalse(controller.isPlaying)
    }
}
