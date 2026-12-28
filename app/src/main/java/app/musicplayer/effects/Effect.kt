package app.musicplayer.effects

import android.content.Context
import androidx.annotation.StringRes
import kotlin.math.roundToInt

/** Something the listener can set. The [id] is used to save it, so it must be unique and never change. */
sealed interface Control {
    val id: String

    @get:StringRes
    val label: Int
    val default: Float
}

/** [describe] turns the value into text, such as "+3 dB". */
class SliderControl(
    override val id: String,
    @StringRes override val label: Int,
    val range: ClosedFloatingPointRange<Float>,
    val step: Float,
    override val default: Float,
    val describe: Context.(Float) -> String,
) : Control {
    fun snap(value: Float): Float = ((value / step).roundToInt() * step).coerceIn(range)
}

/** The value is the position of the chosen option. */
class ChoiceControl(
    override val id: String,
    @StringRes override val label: Int,
    val options: List<Int>,
    override val default: Float = 0f,
) : Control

/** Values for all of a group's controls, applied with one tap. */
class Preset(@StringRes val name: Int, val values: Map<Control, Float>)

/** A titled section of the menu, which is built entirely from what is declared here. */
abstract class EffectGroup(
    @StringRes val title: Int,
    val controls: List<Control>,
    val presets: List<Preset> = emptyList(),
)

/**
 * A section that changes the sound itself. To add one, extend this class in a file of its own and
 * list it in [effectGroups]. The menu, saving, resetting and click-free switching then follow.
 */
abstract class AudioEffect(
    title: Int,
    controls: List<Control>,
    presets: List<Preset> = emptyList(),
) : EffectGroup(title, controls, presets) {

    /** Whether these settings leave the sound as it is. The effect then does not run at all. */
    open fun isNeutral(settings: EffectSettings): Boolean =
        controls.all { settings[it] == it.default }

    abstract fun createProcessor(sampleRate: Int, channels: Int): EffectProcessor
}

/** Runs one effect on one stream of audio. It is discarded, with any echoes it holds, on a seek. */
interface EffectProcessor {
    /** Called before the first [process], and again whenever the settings change. */
    fun update(settings: EffectSettings)

    /**
     * Changes the samples in place. They range from -1 to 1, and each frame holds one sample per
     * channel. Going past that range is fine, as a limiter follows the last effect.
     */
    fun process(samples: FloatArray, frames: Int)
}
