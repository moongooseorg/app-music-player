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
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.musicplayer.loudness.ScanState

@Composable
fun SettingsScreen(
    normalize: Boolean,
    scan: ScanState,
    onNormalize: (Boolean) -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    if (scan.scanning) KeepScreenOn()
    Scaffold(
        topBar = { TitleBar(stringResource(R.string.settings), onClose) },
        bottomBar = { ScanOutput(scan) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            ListItem(
                modifier = Modifier.toggleable(normalize, role = Role.Switch, onValueChange = onNormalize),
                headlineContent = { Text(stringResource(R.string.normalize)) },
                supportingContent = { Text(stringResource(R.string.normalize_hint)) },
                trailingContent = { Switch(checked = normalize, onCheckedChange = null) },
            )
            ScanButton(scan, onStartScan, onStopScan)
        }
    }
}

@Composable
private fun ScanButton(scan: ScanState, onStart: () -> Unit, onStop: () -> Unit) {
    var explaining by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (scan.scanning) {
                OutlinedButton(onStop) { Text(stringResource(R.string.stop_scan)) }
            } else {
                BadgedBox(badge = { if (scan.isNeeded) Badge() }) {
                    Button(onStart, enabled = scan.isNeeded) {
                        Text(stringResource(R.string.calculate_loudness))
                    }
                }
            }
            IconButton(onClick = { explaining = !explaining }) {
                Icon(painterResource(R.drawable.ic_info), stringResource(R.string.about_loudness))
            }
        }
        if (explaining) {
            Text(
                stringResource(R.string.loudness_explanation),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ScanOutput(scan: ScanState) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
                    pluralStringResource(R.plurals.songs_to_process, scan.remaining, scan.remaining),
                )
                else -> Text(stringResource(R.string.all_processed))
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
