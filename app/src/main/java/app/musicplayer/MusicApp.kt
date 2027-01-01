package app.musicplayer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.effects.EffectsScreen

@Composable
fun MusicApp(
    viewModel: PlayerViewModel,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
) {
    var managingPlaylists by rememberSaveable { mutableStateOf(false) }
    var changingEffects by rememberSaveable { mutableStateOf(false) }
    var changingSettings by rememberSaveable { mutableStateOf(false) }
    // Keeps the player's scroll position while another screen is open.
    val screens = rememberSaveableStateHolder()
    when {
        !hasPermission -> PermissionPrompt(onRequestPermission)
        managingPlaylists -> PlaylistManager(viewModel, onClose = { managingPlaylists = false })
        changingEffects -> {
            val effects by viewModel.effects.collectAsStateWithLifecycle()
            EffectsScreen(effects, viewModel::changeEffects, onClose = { changingEffects = false })
        }
        changingSettings -> {
            val normalize by viewModel.normalize.collectAsStateWithLifecycle()
            val throttleScan by viewModel.throttleScan.collectAsStateWithLifecycle()
            val scan by viewModel.scan.collectAsStateWithLifecycle()
            SettingsScreen(
                normalize,
                throttleScan,
                scan,
                debugInfo = { viewModel.debugInfo.collectAsStateWithLifecycle().value },
                onNormalize = viewModel::setNormalize,
                onThrottleScan = viewModel::setThrottleScan,
                onStartScan = viewModel::startScan,
                onStopScan = viewModel::stopScan,
                onClose = { changingSettings = false },
            )
        }
        else -> screens.SaveableStateProvider("player") {
            PlayerScreen(
                viewModel,
                onManagePlaylists = { managingPlaylists = true },
                onOpenEffects = { changingEffects = true },
                onOpenSettings = { changingSettings = true },
            )
        }
    }
}
