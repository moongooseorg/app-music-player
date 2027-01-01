package app.musicplayer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.musicplayer.loudness.ScanState

@Composable
fun SettingsScreen(
    normalize: Boolean,
    scan: ScanState,
    debugInfo: @Composable () -> SongDebugInfo?,
    onNormalize: (Boolean) -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    var debugging by rememberSaveable { mutableStateOf(false) }
    if (scan.scanning) KeepScreenOn()
    Scaffold(
        topBar = { TitleBar(stringResource(R.string.settings), onClose) },
        bottomBar = { Output { if (debugging) DebugOutput(debugInfo()) else ScanOutput(scan) } },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            ScanSection(scan, onStartScan, onStopScan)
            HorizontalDivider()
            NormalizeSwitch(normalize, scan.canNormalize, onNormalize)
            HorizontalDivider()
            OutlinedButton({ debugging = !debugging }, Modifier.fillMaxWidth().padding(16.dp)) {
                Text(stringResource(if (debugging) R.string.hide_debug else R.string.show_debug))
            }
        }
    }
}

@Composable
private fun ScanSection(scan: ScanState, onStart: () -> Unit, onStop: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.scan_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.scan_explanation),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (scan.isNeeded && scan.scannedBefore) NewSongsNotice(scan.remaining)
        if (scan.scanning) {
            OutlinedButton(onStop, Modifier.fillMaxWidth()) { Text(stringResource(R.string.stop_scan)) }
        } else {
            Button(onStart, Modifier.fillMaxWidth(), enabled = scan.isNeeded) { Text(scanLabel(scan)) }
        }
    }
}

@Composable
private fun scanLabel(scan: ScanState): String = when {
    scan.isNeeded && scan.scannedBefore ->
        pluralStringResource(R.plurals.scan_new_songs, scan.remaining, scan.remaining)
    scan.isNeeded -> pluralStringResource(R.plurals.scan_songs, scan.remaining, scan.remaining)
    scan.checking || scan.processed == 0 -> stringResource(R.string.scan)
    else -> stringResource(R.string.no_new_songs)
}

@Composable
private fun NewSongsNotice(count: Int) {
    Surface(
        Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Text(
            pluralStringResource(R.plurals.new_songs_found, count, count),
            Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** Cannot be switched on before there is anything to normalize, but can always be switched off. */
@Composable
private fun NormalizeSwitch(on: Boolean, available: Boolean, onChange: (Boolean) -> Unit) {
    val enabled = on || available
    val hint = if (enabled) R.string.normalize_hint else R.string.normalize_needs_scan
    ListItem(
        modifier = Modifier
            .toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .alpha(if (enabled) 1f else 0.5f),
        headlineContent = { Text(stringResource(R.string.normalize)) },
        supportingContent = { Text(stringResource(hint)) },
        trailingContent = { Switch(checked = on, onCheckedChange = null, enabled = enabled) },
    )
}

@Composable
private fun Output(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun ScanOutput(scan: ScanState) {
    val total = scan.processed + scan.remaining
    when {
        scan.checking -> {
            Text(stringResource(R.string.checking_songs))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        scan.scanning -> {
            Text(stringResource(R.string.scan_progress, scan.processed, scan.remaining))
            LinearProgressIndicator(
                progress = { if (total == 0) 1f else scan.processed.toFloat() / total },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        scan.remaining > 0 -> Text(
            pluralStringResource(R.plurals.songs_unscanned, scan.remaining, scan.remaining),
        )
        else -> Text(stringResource(R.string.all_scanned))
    }
    if (scan.unreadable.isNotEmpty()) {
        Text(
            stringResource(R.string.unreadable_songs),
            style = MaterialTheme.typography.titleSmall,
        )
        LazyColumn(Modifier.heightIn(max = 160.dp)) {
            items(scan.unreadable, key = Song::id) {
                Text(it.path, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** The phone would otherwise go to sleep during a long scan, which pauses it. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}
