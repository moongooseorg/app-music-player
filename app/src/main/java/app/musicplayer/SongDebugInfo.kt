package app.musicplayer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.musicplayer.telemetry.Overrides
import app.musicplayer.telemetry.SongMetrics

enum class ScanResult(val label: Int) {
    CHECKING(R.string.checking_songs),
    NOT_SCANNED(R.string.debug_not_scanned),
    UNREADABLE(R.string.debug_unreadable),
    SCANNED(R.string.debug_scanned),
}

/** [overrides] is null when the song cannot be overridden, as its file was not identified. */
data class CurrentMetrics(
    val song: Song,
    val state: ScanResult,
    val calculated: SongMetrics?,
    /** The calculated change of the volume, in decibels. */
    val calculatedChange: Float?,
    val overrides: Overrides?,
    /** Whether this song is being processed by itself. */
    val processing: Boolean,
)

/** Everything that decides the volume of the current song. */
data class SongDebugInfo(
    val metrics: CurrentMetrics,
    /** The average loudness of all songs. */
    val average: Float?,
    val normalize: Boolean,
    /** In decibels, or null while the player is not processing this song. */
    val applied: Float?,
    val effects: Boolean,
)

@Composable
fun DebugOutput(info: SongDebugInfo?, unreadable: List<Song>) {
    Column(
        Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (info == null) Text(stringResource(R.string.nothing_playing)) else SongValues(info)
        if (unreadable.isNotEmpty()) {
            Text(stringResource(R.string.unreadable_songs), style = MaterialTheme.typography.titleSmall)
            unreadable.forEach { Text(it.path, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun SongValues(info: SongDebugInfo) {
    Value(R.string.debug_song, info.metrics.song.title)
    Value(R.string.debug_file, info.metrics.song.path)
    Value(R.string.debug_scan, stringResource(info.metrics.state.label))
    info.metrics.calculated?.loudness?.let {
        Value(R.string.debug_loudness, stringResource(R.string.value_lufs, it.level))
        info.average?.let { average -> Value(R.string.debug_average, stringResource(R.string.value_lufs, average)) }
        Value(R.string.debug_peak, decibels(it.peak))
        info.average?.let { average -> Value(R.string.debug_wanted, decibels(it.wantedChange(average))) }
        info.metrics.calculatedChange?.let { change -> Value(R.string.debug_allowed, decibels(change)) }
    }
    Value(R.string.debug_bpm, bpmText(info.metrics))
    info.metrics.overrides?.change?.let { Value(R.string.debug_your_volume, decibels(it)) }
    info.metrics.overrides?.bpm?.let { Value(R.string.debug_your_bpm, stringResource(R.string.value_bpm, it)) }
    Value(R.string.debug_normalize, onOrOff(info.normalize))
    Value(
        R.string.debug_applied,
        info.applied?.let { decibels(it) } ?: stringResource(R.string.debug_not_processing),
    )
    Value(R.string.effects, onOrOff(info.effects))
}

/** The calculated one. */
@Composable
fun bpmText(metrics: CurrentMetrics): String {
    val bpm = metrics.calculated?.bpm
    return when {
        bpm != null -> stringResource(R.string.value_bpm, bpm)
        metrics.state == ScanResult.SCANNED -> stringResource(R.string.no_clear_bpm)
        else -> stringResource(metrics.state.label)
    }
}

@Composable
fun decibels(value: Float) = stringResource(R.string.value_exact_decibels, value)

@Composable
private fun onOrOff(on: Boolean) = stringResource(if (on) R.string.value_on else R.string.value_off)

@Composable
private fun Value(label: Int, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.End,
        )
    }
}
