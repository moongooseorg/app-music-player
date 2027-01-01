package app.musicplayer

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    onManagePlaylists: () -> Unit,
    onOpenEffects: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val scan by viewModel.scan.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()

    val folder by viewModel.openFolder.collectAsStateWithLifecycle()
    val songToReveal by viewModel.songToReveal.collectAsStateWithLifecycle()
    val path = folder?.path.orEmpty()
    val inPlaylist = folder?.playlist != null
    val searching = query.isNotBlank()
    val focusManager = LocalFocusManager.current

    // Back leaves the search, then the playlist or folder, and only then closes the app.
    val belowHome = path.isNotEmpty() && path != homeFolder(songs.orEmpty())
    BackHandler(enabled = searching || inPlaylist || belowHome) {
        when {
            searching -> viewModel.search("")
            inPlaylist -> viewModel.openFolder(path)
            else -> viewModel.openFolder(path.dropLast(1))
        }
    }

    val songRow: @Composable (Song) -> Unit = { song ->
        SongRow(
            song,
            Modifier.clickable {
                focusManager.clearFocus()
                viewModel.play(song)
            },
            current = song.id == player.songId,
        )
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            Row(
                Modifier.statusBarsPadding().padding(horizontal = 4.dp).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MainMenu(scan.isNeeded, onManagePlaylists, onOpenSettings)
                SearchField(query, viewModel::search, Modifier.weight(1f).padding(horizontal = 4.dp))
            }
        },
        bottomBar = {
            PlayerControls(
                player,
                viewModel,
                onOpenEffects,
                onRevealSong = {
                    focusManager.clearFocus()
                    viewModel.revealCurrentSong()
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                songs == null -> Unit
                songs.isNullOrEmpty() -> Message(R.string.no_songs)
                searching && results.isEmpty() -> Message(R.string.no_matches)
                searching -> LazyColumn(Modifier.fillMaxSize()) {
                    items(results, key = Song::id) { songRow(it) }
                }
                else -> folder?.let {
                    FolderBrowser(
                        contents = it,
                        onOpenFolder = viewModel::openFolder,
                        barAction = {
                            PathBarButton(
                                R.drawable.ic_play,
                                stringResource(R.string.play_count, it.songCount),
                                enabled = it.songCount > 0,
                                onClick = viewModel::playOpen,
                            )
                        },
                        folderAction = { path ->
                            PlayButton(folderName(path)) { viewModel.playFolder(path) }
                        },
                        onOpenPlaylist = viewModel::openPlaylist,
                        playlistAction = { id, name ->
                            PlayButton(name) { viewModel.playPlaylist(id) }
                        },
                        songToReveal = songToReveal,
                        onSongRevealed = viewModel::songRevealed,
                        songRow = songRow,
                    )
                }
            }
        }
    }
}

/** The dots lead to the settings when there are songs to calculate the loudness of. */
@Composable
private fun MainMenu(scanNeeded: Boolean, onManagePlaylists: () -> Unit, onOpenSettings: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = if (scanNeeded) R.string.menu_scan_needed else R.string.menu
    Box {
        IconButton(onClick = { open = true }) {
            BadgedBox(badge = { if (scanNeeded) Badge() }) {
                Icon(painterResource(R.drawable.ic_menu), stringResource(label))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.manage_playlists)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_playlist), null) },
                onClick = {
                    open = false
                    onManagePlaylists()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.settings)) },
                leadingIcon = {
                    BadgedBox(badge = { if (scanNeeded) Badge() }) {
                        Icon(painterResource(R.drawable.ic_settings), null)
                    }
                },
                onClick = {
                    open = false
                    onOpenSettings()
                },
            )
        }
    }
}

@Composable
fun SearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = {
            Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        singleLine = true,
        trailingIcon = {
            if (query.isNotEmpty()) {
                ControlButton(R.drawable.ic_clear, R.string.clear_search) { onQueryChange("") }
            }
        },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Search,
        ),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
    )
}

@Composable
private fun PlayButton(name: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painterResource(R.drawable.ic_play),
            stringResource(R.string.play_folder, name),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

/** What tapping the row does is up to the [modifier]. */
@Composable
fun SongRow(
    song: Song,
    modifier: Modifier,
    current: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
) {
    ListItem(
        modifier = modifier,
        trailingContent = trailing,
        headlineContent = {
            Text(
                song.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (current) FontWeight.Bold else null,
                color = if (current) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        },
        supportingContent = {
            Text(
                song.artist ?: stringResource(R.string.unknown_artist),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

@Composable
private fun PlayerControls(
    player: PlayerState,
    viewModel: PlayerViewModel,
    onOpenEffects: () -> Unit,
    onRevealSong: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 12.dp),
        ) {
            Row(
                Modifier.clickable(
                    enabled = player.songId != null,
                    onClickLabel = stringResource(R.string.show_in_folder),
                    onClick = onRevealSong,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(
                        player.title ?: stringResource(R.string.nothing_playing),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        player.artist.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ControlButton(R.drawable.ic_equalizer, R.string.effects, onOpenEffects)
            }
            Column(Modifier.padding(horizontal = 8.dp)) {
                val progress by viewModel.progress.collectAsStateWithLifecycle()
                // Keyed by song, so a drag in progress is dropped when the song changes.
                key(player.songId) { SeekBar(progress, viewModel::seekTo) }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconToggleButton(
                    checked = player.shuffle,
                    onCheckedChange = { viewModel.toggleShuffle() },
                ) {
                    Icon(painterResource(R.drawable.ic_shuffle), stringResource(R.string.shuffle))
                }
                ControlButton(R.drawable.ic_previous, R.string.previous, viewModel::previous)
                FilledIconButton(onClick = viewModel::togglePlay, modifier = Modifier.size(64.dp)) {
                    Icon(
                        painterResource(if (player.showPause) R.drawable.ic_pause else R.drawable.ic_play),
                        stringResource(if (player.showPause) R.string.pause else R.string.play),
                        Modifier.size(32.dp),
                    )
                }
                ControlButton(R.drawable.ic_next, R.string.next, viewModel::next)
                IconToggleButton(
                    checked = player.repeatOne,
                    onCheckedChange = { viewModel.toggleRepeatOne() },
                ) {
                    Icon(
                        painterResource(R.drawable.ic_repeat_one),
                        stringResource(R.string.repeat_one),
                    )
                }
            }
        }
    }
}

@Composable
fun ControlButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick) {
        Icon(painterResource(icon), stringResource(label))
    }
}

@Composable
fun Message(@StringRes text: Int) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(text), textAlign = TextAlign.Center)
    }
}

@Composable
fun PermissionPrompt(onRequestPermission: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.permission_needed), textAlign = TextAlign.Center)
            Button(onClick = onRequestPermission) { Text(stringResource(R.string.grant_access)) }
        }
    }
}
