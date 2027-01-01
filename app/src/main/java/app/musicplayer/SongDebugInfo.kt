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
import app.musicplayer.loudness.Loudness

enum class ScanResult(val label: Int) {
    NOT_SCANNED(R.string.debug_not_scanned),
    UNREADABLE(R.string.debug_unreadable),
    SCANNED(R.string.debug_scanned),
}

/** Everything that decides the volume of the current [song]. */
data class SongDebugInfo(
    val song: Song,
    val scan: ScanResult,
    val loudness: Loudness?,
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
    Value(R.string.debug_song, info.song.title)
    Value(R.string.debug_file, info.song.path)
    Value(R.string.debug_scan, stringResource(info.scan.label))
    info.loudness?.let {
        Value(R.string.debug_loudness, stringResource(R.string.value_lufs, it.level))
        Value(R.string.debug_target, stringResource(R.string.value_lufs, Loudness.TARGET))
        Value(R.string.debug_peak, decibels(it.peak))
        Value(R.string.debug_wanted, decibels(it.wantedChange))
        Value(R.string.debug_allowed, decibels(it.change))
    }
    Value(R.string.debug_normalize, onOrOff(info.normalize))
    Value(
        R.string.debug_applied,
        info.applied?.let { decibels(it) } ?: stringResource(R.string.debug_not_processing),
    )
    Value(R.string.effects, onOrOff(info.effects))
}

@Composable
private fun decibels(value: Float) = stringResource(R.string.value_exact_decibels, value)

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
