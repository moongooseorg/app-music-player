package app.musicplayer.telemetry

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.musicplayer.createExoPlayer
import app.musicplayer.waitUntil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioTrack
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Plays real sound, of which the samples of each song all have the same value. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SongAudioRendererTest {

    private val heard = ByteArrayOutputStream()
    private val listener = ShadowAudioTrack.OnAudioDataWrittenListener { _, data, _ ->
        synchronized(heard) { heard.write(data) }
    }
    @Volatile private var gains = mapOf(1L to 1f, 2L to 0.5f, 3L to 4f)
    private val player = createExoPlayer(RuntimeEnvironment.getApplication()) { gains[it] ?: 0f }

    init {
        ShadowAudioTrack.addAudioDataListener(listener)
    }

    @After
    fun tearDown() {
        player.release()
        ShadowAudioTrack.removeAudioDataListener(listener)
    }

    private fun song(id: Long, value: Int): MediaItem {
        val size = RATE * SECONDS * 2
        val wav = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray())
            putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(size)
            while (hasRemaining()) putShort(value.toShort())
        }.array()
        val file = File.createTempFile("song", ".wav").apply { deleteOnExit(); writeBytes(wav) }
        return MediaItem.Builder().setMediaId("$id").setUri(Uri.fromFile(file)).build()
    }

    private fun samples(): List<Int> = synchronized(heard) {
        val buffer = ByteBuffer.wrap(heard.toByteArray()).order(ByteOrder.nativeOrder()).asShortBuffer()
        List(buffer.remaining()) { buffer.get().toInt() }
    }

    private fun playToEnd() {
        player.play()
        waitUntil("the last song ends") { player.playbackState == Player.STATE_ENDED }
    }

    @Test
    fun volumeChangesExactlyBetweenSongs() {
        player.shuffleModeEnabled = false
        player.setMediaItems(listOf(song(1, 2_000), song(2, 4_000), song(3, 500)))
        player.prepare()
        playToEnd()

        val samples = samples()
        assertEquals(RATE * SECONDS * 3, samples.size)
        // The player fades each song in for 20 ms. The volume is right everywhere else.
        val wrong = samples.indices.filter { abs(samples[it] - 2_000) > 20 }
        assertTrue("$wrong", wrong.all { it % (RATE * SECONDS) < FADE })
    }

    @Test
    fun jumpingToAnotherSongUsesItsVolume() {
        player.shuffleModeEnabled = false
        player.setMediaItems(listOf(song(1, 2_000), song(2, 4_000), song(3, 500)))
        player.prepare()
        player.seekTo(2, 1_000)
        player.seekTo(2, 500)
        playToEnd()
        assertTrue(samples().isNotEmpty())
        assertTrue(samples().drop(FADE).all { abs(it - 2_000) <= 20 })

        synchronized(heard) { heard.reset() }
        player.seekTo(1, SECONDS * 1_000L - 500)
        waitUntil("the songs end again") { samples().size >= RATE * SECONDS }
        assertTrue(samples().take(RATE / 4).drop(FADE).all { abs(it - 2_000) <= 20 })
    }

    private fun settled() = samples().takeLast(RATE / 4)

    @Test
    fun startingAnotherQueueWhilePlayingUsesItsVolume() {
        player.setMediaItems(listOf(song(1, 2_000)))
        player.prepare()
        player.play()
        waitUntil("the first song plays") { samples().isNotEmpty() }
        player.setMediaItems(listOf(song(2, 4_000)))
        player.prepare()
        playToEnd()
        assertEquals(2_000, settled().last())

        player.setMediaItems(listOf(song(3, 500)), 0, 0)
        player.prepare()
        playToEnd()
        assertEquals(2_000, settled().last())
    }

    @Test
    fun aSongOnRepeatKeepsItsVolume() {
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.setMediaItems(listOf(song(3, 500)))
        player.prepare()
        player.play()
        waitUntil("the song has repeated") { samples().size > RATE * SECONDS * 2 }
        assertEquals(2_000, settled().last())
    }

    @Test
    fun changingTheGainIsHeardWithinTheSong() {
        gains = gains + (3L to 1f)
        player.setMediaItems(listOf(song(3, 500)))
        player.prepare()
        playToEnd()
        assertEquals(500, settled().last())
        gains = gains + (3L to 4f)
        player.seekTo(0, 0)
        waitUntil("the song ends again") { samples().size >= RATE * SECONDS * 2 }
        assertEquals(2_000, settled().last())
    }

    private companion object {
        const val RATE = 8_000
        const val SECONDS = 2
        const val FADE = RATE / 50
    }
}
