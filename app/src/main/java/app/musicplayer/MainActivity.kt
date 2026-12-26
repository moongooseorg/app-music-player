package app.musicplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

class MainActivity : ComponentActivity() {

    private val viewModel: PlayerViewModel by viewModels()
    private var hasPermission by mutableStateOf(false)

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                refresh()
            } else if (!shouldShowRequestPermissionRationale(PERMISSION)) {
                // Android no longer shows the prompt, so settings is the only way to grant it.
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null),
                    ),
                )
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val colors = if (isSystemInDarkTheme()) {
                dynamicDarkColorScheme(context)
            } else {
                dynamicLightColorScheme(context)
            }
            MaterialTheme(colorScheme = colors) {
                PlayerScreen(
                    viewModel = viewModel,
                    hasPermission = hasPermission,
                    onRequestPermission = { permissionRequest.launch(PERMISSION) },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        refresh()
    }

    /** Runs on every return to the app, so newly copied songs appear. */
    private fun refresh() {
        hasPermission = checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) viewModel.loadSongs()
    }

    private companion object {
        const val PERMISSION = Manifest.permission.READ_MEDIA_AUDIO
    }
}
