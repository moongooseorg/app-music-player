package app.musicplayer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun FolderBrowser(
    contents: FolderContents,
    currentSongId: Long?,
    onOpenFolder: (FolderPath) -> Unit,
    onPlayFolder: (FolderPath) -> Unit,
    onPlaySong: (Song) -> Unit,
) {
    // Remembers how far each folder was scrolled, for when it is returned to.
    val scrollPositions = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        PathBar(contents.path, onOpenFolder, onPlayFolder)
        scrollPositions.SaveableStateProvider(contents.path.joinToString("/")) {
            LazyColumn(Modifier.fillMaxSize()) {
                items(contents.folders, key = Folder::name) { folder ->
                    FolderRow(folder, onOpenFolder, onPlayFolder)
                }
                items(contents.songs, key = Song::id) { song ->
                    SongRow(song, song.id == currentSongId, onPlaySong)
                }
            }
        }
    }
}

/** Shows where the open folder is. Tapping a name goes back to it. */
@Composable
private fun PathBar(
    path: FolderPath,
    onOpenFolder: (FolderPath) -> Unit,
    onPlayFolder: (FolderPath) -> Unit,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }

    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).horizontalScroll(scroll),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (depth in 0..path.size) {
                if (depth > 0) Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { onOpenFolder(path.take(depth)) }) {
                    Text(folderName(path.take(depth)))
                }
            }
        }
        PlayFolderButton(path, onPlayFolder)
    }
}

@Composable
private fun FolderRow(
    folder: Folder,
    onOpenFolder: (FolderPath) -> Unit,
    onPlayFolder: (FolderPath) -> Unit,
) {
    ListItem(
        modifier = Modifier.clickable { onOpenFolder(folder.path) },
        leadingContent = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null) },
        headlineContent = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(pluralStringResource(R.plurals.song_count, folder.songCount, folder.songCount))
        },
        trailingContent = { PlayFolderButton(folder.path, onPlayFolder) },
    )
}

@Composable
private fun PlayFolderButton(path: FolderPath, onPlayFolder: (FolderPath) -> Unit) {
    IconButton(onClick = { onPlayFolder(path) }) {
        Icon(
            painterResource(R.drawable.ic_play),
            stringResource(R.string.play_folder, folderName(path)),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun folderName(path: FolderPath) = path.lastOrNull() ?: stringResource(R.string.storage)
