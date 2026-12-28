package app.musicplayer.effects

import androidx.media3.common.PlaybackParameters
import app.musicplayer.R
import kotlin.math.pow
import kotlin.math.roundToInt

private val speed = SliderControl(
    "speed", R.string.effect_speed, 0.5f..2f, step = 0.05f, default = 1f,
) { getString(R.string.value_times, it) }

private val pitch = SliderControl(
    "pitch", R.string.effect_pitch, -12f..12f, step = 1f, default = 0f,
) { getString(R.string.value_semitones, it.roundToInt()) }

/** Left to the player itself, which also has to keep track of the position in the song. */
object SpeedAndPitch : EffectGroup(R.string.effect_speed_and_pitch, listOf(speed, pitch)) {

    fun playbackParameters(settings: EffectSettings): PlaybackParameters =
        if (settings.enabled) {
            PlaybackParameters(settings[speed], 2f.pow(settings[pitch] / 12))
        } else {
            PlaybackParameters.DEFAULT
        }
}
