package app.musicplayer

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.musicplayer.telemetry.Overrides
import app.musicplayer.telemetry.TapTempo
import kotlin.math.roundToInt

/** Lets the user correct what was calculated for the current song, and follows it to the next. */
@Composable
fun MetricsScreen(
    metrics: CurrentMetrics?,
    normalize: Boolean,
    playbackSpeed: () -> Float,
    onProcess: (Song) -> Unit,
    onOverride: (Song, (Overrides) -> Overrides) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = { TitleBar(stringResource(R.string.adjust_title), onClose) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (metrics == null) {
                Text(stringResource(R.string.nothing_playing))
                return@Column
            }
            Column {
                Text(metrics.song.title, style = MaterialTheme.typography.titleLarge)
                Text(
                    metrics.song.artist ?: stringResource(R.string.unknown_artist),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (metrics.overrides == null) {
                Text(stringResource(metrics.state.label))
                return@Column
            }
            Button({ onProcess(metrics.song) }, Modifier.fillMaxWidth(), enabled = !metrics.processing) {
                val label = when {
                    metrics.processing -> R.string.processing_song
                    metrics.state == ScanResult.NOT_SCANNED -> R.string.process_song
                    else -> R.string.process_song_again
                }
                Text(stringResource(label))
            }
            key(metrics.song.id) {
                Adjustments(metrics, metrics.overrides, normalize, playbackSpeed) { onOverride(metrics.song, it) }
            }
        }
    }
}

/**
 * Keeps what is being entered by itself, as the [overrides] follow a moment later and would
 * otherwise undo quick changes.
 */
@Composable
private fun Adjustments(
    metrics: CurrentMetrics,
    overrides: Overrides,
    normalize: Boolean,
    playbackSpeed: () -> Float,
    onOverride: ((Overrides) -> Overrides) -> Unit,
) {
    var change by rememberSaveable { mutableStateOf(overrides.change) }
    var bpm by rememberSaveable { mutableStateOf(overrides.bpm?.let(::bpmInput).orEmpty()) }
    fun changeVolume(value: Float?) {
        change = value
        onOverride { it.copy(change = value) }
    }
    fun changeBpm(value: String) {
        bpm = value
        onOverride { it.copy(bpm = parseBpm(value)) }
    }

    VolumeCard(metrics, change, normalize, ::changeVolume)
    BpmCard(metrics, bpm, playbackSpeed, ::changeBpm)
    OutlinedButton(
        onClick = {
            changeVolume(null)
            changeBpm("")
        },
        modifier = Modifier.fillMaxWidth(),
        enabled = change != null || bpm.isNotEmpty(),
    ) {
        Text(stringResource(R.string.reset_metrics))
    }
}

@Composable
private fun VolumeCard(
    metrics: CurrentMetrics,
    override: Float?,
    normalize: Boolean,
    onChange: (Float?) -> Unit,
) {
    val calculated = metrics.calculated?.loudness?.change
    val value = override ?: calculated ?: 0f
    val label = stringResource(R.string.adjust_volume)
    val text = decibels(value)
    MetricCard(label, text, calculated?.let { decibels(it) } ?: stringResource(metrics.state.label)) {
        Slider(
            value = value.coerceIn(-Overrides.MAX_CHANGE, Overrides.MAX_CHANGE),
            onValueChange = {
                // In steps of half a decibel.
                val snapped = (it * 2).roundToInt() / 2f
                if (snapped != value) onChange(snapped)
            },
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = text
            },
            valueRange = -Overrides.MAX_CHANGE..Overrides.MAX_CHANGE,
        )
        if (override != null && override > (calculated ?: 0f)) {
            Text(
                stringResource(R.string.boost_warning),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (!normalize) Note(stringResource(R.string.needs_normalize))
        TextButton({ onChange(null) }, Modifier.align(Alignment.End), enabled = override != null) {
            Text(stringResource(R.string.reset_volume))
        }
    }
}

@Composable
private fun BpmCard(
    metrics: CurrentMetrics,
    input: String,
    playbackSpeed: () -> Float,
    onChange: (String) -> Unit,
) {
    val taps = remember { TapTempo() }
    val calculated = bpmText(metrics)
    val valid = parseBpm(input)
    val text = valid?.let { stringResource(R.string.value_bpm, it) } ?: calculated
    val wrong = input.isNotEmpty() && valid == null
    MetricCard(stringResource(R.string.adjust_bpm), text, calculated) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = onChange,
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.your_bpm)) },
                isError = wrong,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            )
            OutlinedButton({
                // The beat is heard faster or slower than it is while the speed is changed.
                val tapped = taps.tap(SystemClock.uptimeMillis())?.let { it / playbackSpeed() }
                if (tapped != null && tapped in Overrides.BPM_RANGE) onChange("${tapped.roundToInt()}")
            }) {
                Text(stringResource(R.string.tap_bpm))
            }
        }
        if (wrong) {
            Text(
                stringResource(
                    R.string.bpm_range,
                    Overrides.BPM_RANGE.start.toInt(),
                    Overrides.BPM_RANGE.endInclusive.toInt(),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        TextButton({ onChange("") }, Modifier.align(Alignment.End), enabled = input.isNotEmpty()) {
            Text(stringResource(R.string.reset_bpm))
        }
    }
}

@Composable
private fun MetricCard(
    title: String,
    value: String,
    calculated: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(value, style = MaterialTheme.typography.titleMedium)
            }
            Note(stringResource(R.string.calculated, calculated))
            content()
        }
    }
}

@Composable
private fun Note(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Some keyboards only offer a comma. */
private fun parseBpm(input: String): Float? =
    input.trim().replace(',', '.').toFloatOrNull()?.takeIf { it in Overrides.BPM_RANGE }

private fun bpmInput(bpm: Float): String = if (bpm % 1 == 0f) "${bpm.toInt()}" else "$bpm"
