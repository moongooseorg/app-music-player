package app.musicplayer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Browses and searches the library like the player, with checkboxes to fill a playlist. */
@Composable
fun MusicPicker(
    playlist: Playlist,
    songs: List<Song>,
    onChange: ((Playlist) -> Playlist) -> Unit,
    onClose: () -> Unit,
) {
    val home = remember(songs) { homeFolder(songs) }
    var query by rememberSaveable { mutableStateOf("") }
    var openPath by rememberSaveable(stateSaver = listSaver({ it }, { it })) {
        mutableStateOf(home)
    }
    val path = remember(songs, openPath) { nearestFolderWithSongs(songs, openPath) }
    val contents = remember(songs, path) { folderContents(songs, path) }
    val searching = query.isNotBlank()
    // Null while the first results are being found.
    var results by remember { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(songs, query) {
        results = withContext(Dispatchers.Default) { searchSongs(songs, query) }
    }

    BackHandler {
        when {
            searching -> query = ""
            path.isNotEmpty() && path != home -> openPath = path.dropLast(1)
            else -> onClose()
        }
    }

    val songRow: @Composable (Song) -> Unit = { song ->
        SongCheckRow(
            song = song,
            checked = playlist.includes(song),
            enabled = !playlist.includesFolder(song.folder),
            onCheckedChange = { checked ->
                onChange { if (checked) it.withSong(song.path) else it.withoutSong(song.path) }
            },
        )
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            Column {
                TitleBar(stringResource(R.string.add_to, playlist.name), onClose) {
                    TextButton(onClick = onClose) { Text(stringResource(R.string.done)) }
                }
                SearchField(
                    query,
                    onQueryChange = { query = it },
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                songs.isEmpty() -> Message(R.string.no_songs)
                searching && results?.isEmpty() == true -> Message(R.string.no_matches)
                searching -> LazyColumn(Modifier.fillMaxSize()) {
                    items(results.orEmpty(), key = Song::id) { songRow(it) }
                }
                else -> FolderBrowser(
                    contents = contents,
                    onOpenFolder = { openPath = it },
                    barAction = { AddFolderButton(contents, playlist, onChange) },
                    folderAction = { FolderCheckbox(it, playlist, onChange) },
                    songRow = songRow,
                )
            }
        }
    }
}

/** Turns into "Added" once the open folder is linked. Tapping it then removes the folder again. */
@Composable
private fun AddFolderButton(
    contents: FolderContents,
    playlist: Playlist,
    onChange: ((Playlist) -> Playlist) -> Unit,
) {
    val path = contents.path
    val added = playlist.includesFolder(path)
    PathBarButton(
        icon = if (added) R.drawable.ic_check else R.drawable.ic_add,
        text = stringResource(
            if (added) R.string.added_count else R.string.add_count,
            contents.songCount,
        ),
        enabled = !added || path in playlist.folders,
        onClick = { onChange { if (added) it.withoutFolder(path) else it.withFolder(path) } },
    )
}

/** Greyed out when a folder further up is linked, since that already includes this one. */
@Composable
private fun FolderCheckbox(
    path: FolderPath,
    playlist: Playlist,
    onChange: ((Playlist) -> Playlist) -> Unit,
) {
    val label = stringResource(R.string.include_folder, folderName(path))
    Checkbox(
        checked = playlist.includesFolder(path),
        onCheckedChange = { checked ->
            onChange { if (checked) it.withFolder(path) else it.withoutFolder(path) }
        },
        modifier = Modifier.semantics { contentDescription = label },
        enabled = path in playlist.folders || !playlist.includesFolder(path),
    )
}

@Composable
private fun SongCheckRow(
    song: Song,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    SongRow(
        song,
        Modifier.toggleable(checked, enabled, Role.Checkbox, onCheckedChange),
        trailing = {
            // Lines up with the folder checkboxes, which have a touch area around them.
            Checkbox(checked, null, Modifier.padding(horizontal = 12.dp), enabled)
        },
    )
}
