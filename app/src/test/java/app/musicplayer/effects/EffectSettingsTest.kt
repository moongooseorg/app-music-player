package app.musicplayer.effects

import android.content.Context
import androidx.media3.common.PlaybackParameters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EffectSettingsTest {

    private val app = RuntimeEnvironment.getApplication()
    private val band = Equalizer.controls.first()

    private fun load() = EffectStore(app).settings.value

    @Test
    fun effectsStartSwitchedOff() = assertEquals(EffectSettings(enabled = false), load())

    @Test
    fun settingsAreRememberedAndCanBeReset() {
        val store = EffectStore(app)
        store.change { it.copy(enabled = true).with(band, 5f) }
        assertEquals(store.settings.value, load())
        assertEquals(5f, load()[band])

        store.change(EffectSettings::reset)
        assertEquals(EffectSettings(enabled = true), load())
    }

    @Test
    fun savedValuesThatNoLongerFitAreIgnored() {
        app.getSharedPreferences("effects", Context.MODE_PRIVATE).edit()
            .putFloat(band.id, 99f).putFloat("removed", 1f).putFloat("reverb_room", 7f).commit()
        assertEquals(EffectSettings(), load())
    }

    @Test
    fun everyControlHasItsOwnIdAndAValidDefault() {
        val controls = effectGroups.flatMap { it.controls }
        assertEquals(controls.size, controls.map { it.id }.toSet().size)
        controls.filterIsInstance<SliderControl>().forEach {
            assertEquals(it.id, it.default, it.snap(it.default))
            assertTrue(it.describe(app, it.default).isNotBlank())
        }
    }

    @Test
    fun presetsMatchUntilASliderMoves() {
        val bass = Equalizer.presets[1]
        assertTrue(EffectSettings().matches(Equalizer.presets[0]))
        val chosen = EffectSettings().with(bass)
        assertTrue(chosen.matches(bass))
        assertFalse(chosen.with(band, 1f).matches(bass))
    }

    @Test
    fun speedAndPitchOnlyApplyWhileOn() {
        val (speed, pitch) = SpeedAndPitch.controls
        val settings = EffectSettings(enabled = true).with(speed, 0.8f).with(pitch, -12f)
        assertEquals(PlaybackParameters(0.8f, 0.5f), SpeedAndPitch.playbackParameters(settings))
        assertEquals(
            PlaybackParameters.DEFAULT,
            SpeedAndPitch.playbackParameters(settings.copy(enabled = false)),
        )
    }
}
