package app.musicplayer.effects

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.musicplayer.R
import app.musicplayer.TitleBar

@Composable
fun EffectsScreen(
    settings: EffectSettings,
    onChange: ((EffectSettings) -> EffectSettings) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    Scaffold(
        topBar = {
            TitleBar(stringResource(R.string.effects), onClose) {
                TextButton({ onChange(EffectSettings::reset) }, enabled = settings.enabled) {
                    Text(stringResource(R.string.reset))
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Stays in place above the list.
            OnOffSwitch(settings.enabled) { on -> onChange { it.copy(enabled = on) } }
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                effectGroups.forEach { GroupCard(it, settings, onChange) }
            }
        }
    }
}

@Composable
private fun OnOffSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange),
        headlineContent = { Text(stringResource(R.string.effects_on)) },
        supportingContent = { Text(stringResource(R.string.effects_battery_hint)) },
        trailingContent = { Switch(checked = on, onCheckedChange = null) },
    )
}

@Composable
private fun GroupCard(
    group: EffectGroup,
    settings: EffectSettings,
    onChange: ((EffectSettings) -> EffectSettings) -> Unit,
) {
    val title = stringResource(group.title)
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (group.presets.isNotEmpty()) {
                val current = group.presets.indexOfFirst(settings::matches)
                val names = group.presets.map { it.name }
                Chips(
                    // Custom is only listed while it applies, as there is nothing to choose.
                    options = if (current < 0) names + R.string.preset_custom else names,
                    selected = if (current < 0) names.size else current,
                    enabled = settings.enabled,
                    onSelect = { index ->
                        group.presets.getOrNull(index)?.let { preset -> onChange { it.with(preset) } }
                    },
                )
            }
            group.controls.forEach { control ->
                val onValue = { value: Float -> onChange { it.with(control, value) } }
                when (control) {
                    is SliderControl ->
                        LabelledSlider(control, title, settings[control], settings.enabled, onValue)
                    is ChoiceControl -> {
                        Text(stringResource(control.label), style = MaterialTheme.typography.bodyMedium)
                        Chips(control.options, settings[control].toInt(), settings.enabled) {
                            onValue(it.toFloat())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabelledSlider(
    control: SliderControl,
    groupTitle: String,
    value: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
) {
    val label = stringResource(control.label)
    val text = control.describe(LocalContext.current, value)
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
        Slider(
            value = value,
            onValueChange = {
                val snapped = control.snap(it)
                if (snapped != value) onChange(snapped)
            },
            modifier = Modifier.semantics {
                // Several groups have an amount, so the group is named as well.
                contentDescription = "$groupTitle, $label"
                stateDescription = text
            },
            enabled = enabled,
            valueRange = control.range,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(options: List<Int>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { index, option ->
            FilterChip(
                selected = index == selected,
                onClick = { onSelect(index) },
                label = { Text(stringResource(option)) },
                enabled = enabled,
            )
        }
    }
}
