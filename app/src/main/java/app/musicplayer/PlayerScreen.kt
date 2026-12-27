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
import androidx.compose.material3.Button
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
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
) {
    if (!hasPermission) {
        PermissionPrompt(onRequestPermission)
        return
    }

    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()

    val folder by viewModel.openFolder.collectAsStateWithLifecycle()
    val path = folder?.path.orEmpty()
    val searching = query.isNotBlank()

    // Back leaves the search, then climbs out of folders, and only then closes the app.
    BackHandler(enabled = searching || (path.isNotEmpty() && path != homeFolder(songs.orEmpty()))) {
        if (searching) viewModel.search("") else viewModel.openFolder(path.dropLast(1))
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = { SearchField(query, viewModel::search) },
        bottomBar = { PlayerControls(player, viewModel) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                songs == null -> Unit
                songs.isNullOrEmpty() -> Message(R.string.no_songs)
                searching && results.isEmpty() -> Message(R.string.no_matches)
                searching -> SongList(results, player.songId, viewModel::play)
                else -> folder?.let {
                    FolderBrowser(
                        contents = it,
                        currentSongId = player.songId,
                        onOpenFolder = viewModel::openFolder,
                        onPlayFolder = viewModel::playFolder,
                        onPlaySong = viewModel::play,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .statusBarsPadding()
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        placeholder = { Text(stringResource(R.string.search_hint)) },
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
private fun SongList(songs: List<Song>, currentId: Long?, onPlay: (Song) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(songs, key = Song::id) { song -> SongRow(song, song.id == currentId, onPlay) }
    }
}

@Composable
fun SongRow(song: Song, current: Boolean, onPlay: (Song) -> Unit) {
    val focusManager = LocalFocusManager.current
    ListItem(
        modifier = Modifier.clickable {
            focusManager.clearFocus()
            onPlay(song)
        },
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
private fun PlayerControls(player: PlayerState, viewModel: PlayerViewModel) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 12.dp),
        ) {
            Column(Modifier.padding(horizontal = 8.dp)) {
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
                ControlButton(R.drawable.ic_restart, R.string.restart, viewModel::restart)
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
private fun ControlButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick) {
        Icon(painterResource(icon), stringResource(label))
    }
}

@Composable
private fun Message(@StringRes text: Int) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(text), textAlign = TextAlign.Center)
    }
}

@Composable
private fun PermissionPrompt(onRequestPermission: () -> Unit) {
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
