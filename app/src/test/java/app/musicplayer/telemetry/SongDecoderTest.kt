package app.musicplayer.telemetry

import android.content.ContentUris
import android.media.MediaFormat
import android.provider.MediaStore.Audio.Media
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaExtractor
import org.robolectric.shadows.util.DataSource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** The fake phone's decoder hands on the sound as it is. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SongDecoderTest {

    private val app = RuntimeEnvironment.getApplication()

    private fun addTone(id: Long, level: Double) {
        val frames = RATE * 5
        val sound = ByteBuffer.allocate(frames * 4).order(ByteOrder.nativeOrder())
        repeat(frames) {
            val sample = (sin(2 * PI * 997 * it / RATE) * level * 32_767).toInt().toShort()
            sound.putShort(sample).putShort(sample)
        }
        val uri = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, id)
        ShadowMediaExtractor.addTrack(
            DataSource.toDataSource(app, uri, null),
            MediaFormat.createAudioFormat("audio/raw", RATE, 2),
            sound.array(),
        )
    }

    @Test
    fun measuresAWholeSong() {
        addTone(1, level = 0.1)
        val loudness = SongDecoder(app).measure(1) { }.loudness
        assertEquals(-20f, loudness.level, 0.1f)
        assertEquals(-20f, loudness.peak, 0.1f)
    }

    @Test
    fun canBeStoppedHalfway() {
        addTone(2, level = 0.1)
        var rounds = 0
        assertThrows(InterruptedException::class.java) {
            SongDecoder(app).measure(2) { if (++rounds == 3) throw InterruptedException() }
        }
        assertEquals(3, rounds)
    }

    private companion object {
        const val RATE = 48_000
    }
}
