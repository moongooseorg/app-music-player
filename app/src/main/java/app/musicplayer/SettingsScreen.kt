package app.musicplayer

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.musicplayer.loudness.ScanState

@Composable
fun SettingsScreen(
    normalize: Boolean,
    throttleScan: Boolean,
    scan: ScanState,
    debugInfo: @Composable () -> SongDebugInfo?,
    onNormalize: (Boolean) -> Unit,
    onThrottleScan: (Boolean) -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    var debugging by rememberSaveable { mutableStateOf(false) }
    if (scan.scanning) KeepScreenOn()
    Scaffold(
        topBar = { TitleBar(stringResource(R.string.settings), onClose) },
        bottomBar = {
            if (scan.scanning || debugging) {
                Output {
                    if (scan.scanning) ScanProgress(scan)
                    if (debugging) DebugOutput(debugInfo(), scan.unreadable)
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            Card(Modifier.fillMaxWidth().padding(16.dp)) {
                ScanSection(scan, onStartScan, onStopScan)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                SwitchRow(R.string.throttle_scan, throttleScan, onThrottleScan, hint = R.string.throttle_scan_hint)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                // Cannot be switched on before there is anything to normalize, but can always be switched off.
                SwitchRow(R.string.normalize, normalize, onNormalize, enabled = normalize || scan.canNormalize)
            }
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
        if (!scan.scanning && scan.unreadable.isNotEmpty()) {
            val count = scan.unreadable.size
            Text(
                pluralStringResource(R.plurals.unreadable_count, count, count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun scanLabel(scan: ScanState): String = when {
    scan.isNeeded && scan.scannedBefore ->
        pluralStringResource(R.plurals.scan_new_songs, scan.remaining, scan.remaining)
    scan.isNeeded -> pluralStringResource(R.plurals.scan_songs, scan.remaining, scan.remaining)
    scan.checking -> stringResource(R.string.checking_songs)
    scan.processed == 0 -> stringResource(R.string.scan)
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

@Composable
private fun SwitchRow(
    @StringRes label: Int,
    on: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    @StringRes hint: Int? = null,
) {
    ListItem(
        modifier = Modifier
            .toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .alpha(if (enabled) 1f else 0.5f),
        headlineContent = { Text(stringResource(label)) },
        supportingContent = hint?.let { { Text(stringResource(it)) } },
        trailingContent = { Switch(checked = on, onCheckedChange = null, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** The one place at the bottom for everything there is to report, which is hidden otherwise. */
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
private fun ScanProgress(scan: ScanState) {
    val total = scan.processed + scan.remaining
    Text(stringResource(R.string.scan_progress, scan.processed, scan.remaining))
    LinearProgressIndicator(
        progress = { if (total == 0) 0f else scan.processed.toFloat() / total },
        modifier = Modifier.fillMaxWidth(),
    )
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
