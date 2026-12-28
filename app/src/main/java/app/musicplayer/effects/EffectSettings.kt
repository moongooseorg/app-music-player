package app.musicplayer.effects

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Only controls that have been touched are in [values]. */
data class EffectSettings(
    val enabled: Boolean = false,
    private val values: Map<String, Float> = emptyMap(),
) {
    operator fun get(control: Control): Float = values[control.id] ?: control.default

    fun with(control: Control, value: Float) = copy(values = values + (control.id to value))

    fun with(preset: Preset) = copy(values = values + preset.values.mapKeys { it.key.id })

    fun matches(preset: Preset): Boolean = preset.values.all { (control, value) -> this[control] == value }

    /** Returns every control to neutral, without switching the effects off. */
    fun reset() = copy(values = emptyMap())

    internal fun saved(): Map<String, Float> = values
}

/** Remembers the settings, and shares them between the menu and the playback service. */
class EffectStore internal constructor(context: Context) {

    private val preferences = context.getSharedPreferences("effects", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<EffectSettings> = _settings.asStateFlow()

    fun change(change: (EffectSettings) -> EffectSettings) {
        val changed = change(_settings.value)
        _settings.value = changed
        preferences.edit {
            clear()
            putBoolean(ENABLED, changed.enabled)
            changed.saved().forEach { (id, value) -> putFloat(id, value) }
        }
    }

    /** Values that no longer fit their control, after an update of the app, are ignored. */
    private fun load(): EffectSettings {
        val saved = preferences.all
        val controls = effectGroups.flatMap { it.controls }
        return controls.fold(EffectSettings(enabled = saved[ENABLED] == true)) { settings, control ->
            val value = saved[control.id] as? Float
            if (value != null && control.accepts(value)) settings.with(control, value) else settings
        }
    }

    private fun Control.accepts(value: Float) = when (this) {
        is SliderControl -> value in range
        is ChoiceControl -> value.toInt() in options.indices
    }

    companion object {
        private const val ENABLED = "enabled"
        private var shared: EffectStore? = null

        @Synchronized
        fun get(context: Context): EffectStore =
            shared ?: EffectStore(context.applicationContext).also { shared = it }
    }
}
