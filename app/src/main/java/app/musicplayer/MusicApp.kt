package app.musicplayer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue

@Composable
fun MusicApp(
    viewModel: PlayerViewModel,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
) {
    var managingPlaylists by rememberSaveable { mutableStateOf(false) }
    // Keeps the player's scroll position while the playlists are being managed.
    val screens = rememberSaveableStateHolder()
    when {
        !hasPermission -> PermissionPrompt(onRequestPermission)
        managingPlaylists -> PlaylistManager(viewModel, onClose = { managingPlaylists = false })
        else -> screens.SaveableStateProvider("player") {
            PlayerScreen(viewModel, onManagePlaylists = { managingPlaylists = true })
        }
    }
}
