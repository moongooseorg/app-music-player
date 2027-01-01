package app.musicplayer

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Lists what is in a folder or playlist. Used both for playing music and for adding it to a
 * playlist, which differ in the actions beside each row and, for everything listed, in the path bar.
 * Once the folder with the song [songToReveal] is open, that song is scrolled to the middle.
 */
@Composable
fun FolderBrowser(
    contents: FolderContents,
    onOpenFolder: (FolderPath) -> Unit,
    barAction: @Composable () -> Unit,
    folderAction: @Composable (FolderPath) -> Unit,
    onOpenPlaylist: (String) -> Unit = {},
    playlistAction: @Composable (id: String, name: String) -> Unit = { _, _ -> },
    songToReveal: Long? = null,
    onSongRevealed: () -> Unit = {},
    folderDetail: @Composable (Folder) -> Unit = { SongCount(it.songCount) },
    footer: (@Composable () -> Unit)? = null,
    songRow: @Composable (Song) -> Unit,
) {
    val playlist = contents.playlist
    // Remembers how far each folder was scrolled, for when it is returned to.
    val scrollPositions = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        PathBar(contents, onOpenFolder, barAction)
        if (playlist != null && contents.songs.isEmpty()) {
            Message(R.string.playlist_empty)
            return@Column
        }
        val place = playlist?.let { "playlist:${it.id}" } ?: contents.path.joinToString("/")
        // The list loses its own clipping when another folder is opened, and then covers the path bar.
        Box(Modifier.fillMaxSize().clipToBounds()) {
            scrollPositions.SaveableStateProvider(place) {
                val list = rememberLazyListState()
                LaunchedEffect(songToReveal, contents) {
                    // A playlist may still be on screen while the song's folder is being opened.
                    if (songToReveal == null || playlist != null) return@LaunchedEffect
                    val index = contents.songs.indexOfFirst { it.id == songToReveal }
                    if (index < 0) return@LaunchedEffect
                    list.scrollToCenter(contents.playlists.size + contents.folders.size + index)
                    onSongRevealed()
                }
                LazyColumn(Modifier.fillMaxSize(), list) {
                    items(contents.playlists, key = { "playlist:${it.id}" }) {
                        PlaylistRow(it, onOpenPlaylist, playlistAction)
                    }
                    items(contents.folders, key = { "folder:${it.name}" }) {
                        FolderRow(it, onOpenFolder, folderDetail, folderAction)
                    }
                    items(contents.songs, key = Song::id) { songRow(it) }
                    footer?.let { item(key = "footer") { it() } }
                }
            }
        }
    }
}

/** Gets as close to the middle as the ends of the list allow. */
private suspend fun LazyListState.scrollToCenter(index: Int) {
    // The row's height is only known once it is on screen.
    scrollToItem(index)
    val row = layoutInfo.visibleItemsInfo.find { it.index == index } ?: return
    val middle = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
    scrollBy(row.offset + row.size / 2f - middle)
}

/** Shows where the open folder is. Tapping a name goes back to it. */
@Composable
private fun PathBar(
    contents: FolderContents,
    onOpenFolder: (FolderPath) -> Unit,
    action: @Composable () -> Unit,
) {
    val path = contents.path
    val scroll = rememberScrollState()
    LaunchedEffect(contents.path, contents.playlist?.id, scroll.maxValue) {
        scroll.scrollTo(scroll.maxValue)
    }

    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).horizontalScroll(scroll),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (depth in 0..path.size) {
                if (depth > 0) PathSeparator()
                TextButton({ onOpenFolder(path.take(depth)) }, colors = pathBarColors()) {
                    Text(folderName(path.take(depth)))
                }
            }
            contents.playlist?.let {
                PathSeparator()
                Text(
                    it.name,
                    Modifier.padding(horizontal = 12.dp),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        action()
    }
}

/** Acts on everything in the open folder or playlist, so [text] includes how many songs that is. */
@Composable
fun PathBarButton(
    @DrawableRes icon: Int,
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(onClick, enabled = enabled, colors = pathBarColors()) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp))
        Text(text, Modifier.padding(start = 6.dp), fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PathSeparator() = Text("›", color = MaterialTheme.colorScheme.onSecondaryContainer)

/** Readable on the tint of the path bar, unlike the usual colours of a text button. */
@Composable
private fun pathBarColors() = MaterialTheme.colorScheme.onSecondaryContainer.let {
    ButtonDefaults.textButtonColors(contentColor = it, disabledContentColor = it.copy(alpha = 0.5f))
}

@Composable
private fun FolderRow(
    folder: Folder,
    onOpen: (FolderPath) -> Unit,
    detail: @Composable (Folder) -> Unit,
    action: @Composable (FolderPath) -> Unit,
) {
    ListItem(
        modifier = Modifier.clickable { onOpen(folder.path) },
        leadingContent = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null) },
        headlineContent = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { detail(folder) },
        trailingContent = { action(folder.path) },
    )
}

@Composable
private fun PlaylistRow(
    playlist: PlaylistSummary,
    onOpen: (String) -> Unit,
    action: @Composable (id: String, name: String) -> Unit,
) {
    ListItem(
        modifier = Modifier.clickable { onOpen(playlist.id) },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            leadingIconColor = MaterialTheme.colorScheme.primary,
        ),
        leadingContent = {
            Icon(painterResource(R.drawable.ic_playlist), stringResource(R.string.playlist))
        },
        headlineContent = { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { SongCount(playlist.songCount) },
        trailingContent = { action(playlist.id, playlist.name) },
    )
}

@Composable
fun SongCount(count: Int) = Text(pluralStringResource(R.plurals.song_count, count, count))

@Composable
fun folderName(path: FolderPath) = path.lastOrNull() ?: stringResource(R.string.storage)
