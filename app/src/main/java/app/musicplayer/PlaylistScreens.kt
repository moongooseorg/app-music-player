package app.musicplayer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Room to scroll the last row out from under the floating buttons. */
private fun listPadding(buttons: Int) = PaddingValues(bottom = 16.dp + 72.dp * buttons)

/** Creates, edits, renames and deletes playlists. */
@Composable
fun PlaylistManager(viewModel: PlayerViewModel, onClose: () -> Unit) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val library by viewModel.songs.collectAsStateWithLifecycle()
    val songs = library.orEmpty()
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var choosingBpm by rememberSaveable { mutableStateOf(false) }

    val editing = playlists?.find { it.id == editingId }
    when {
        editing == null && choosingBpm -> {
            val bpms by viewModel.bpms.collectAsStateWithLifecycle()
            BpmPlaylistScreen(
                songs = songs,
                bpms = bpms,
                takenNames = playlists.orEmpty().map(Playlist::name),
                onCreate = { name, found ->
                    editingId = viewModel.createPlaylist(name, found)
                    choosingBpm = false
                },
                onClose = { choosingBpm = false },
            )
        }
        editing == null -> PlaylistList(
            playlists = playlists,
            songs = songs,
            onCreate = { editingId = viewModel.createPlaylist(it) },
            onCreateByBpm = { choosingBpm = true },
            onEdit = { editingId = it },
            onRename = { id, name -> viewModel.changePlaylist(id) { it.copy(name = name) } },
            onDelete = viewModel::deletePlaylist,
            onClose = onClose,
        )
        picking -> MusicPicker(
            playlist = editing,
            songs = songs,
            onChange = { viewModel.changePlaylist(editing.id, it) },
            onClose = { picking = false },
        )
        else -> PlaylistEditor(
            playlist = editing,
            songs = songs,
            onChange = { viewModel.changePlaylist(editing.id, it) },
            onAdd = { picking = true },
            onClose = { editingId = null },
        )
    }
}

@Composable
private fun PlaylistList(
    playlists: List<Playlist>?,
    songs: List<Song>,
    onCreate: (String) -> Unit,
    onCreateByBpm: () -> Unit,
    onEdit: (String) -> Unit,
    onRename: (id: String, name: String) -> Unit,
    onDelete: (String) -> Unit,
    onClose: () -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var renamingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    val all = playlists.orEmpty()
    val renaming = all.find { it.id == renamingId }
    if (creating) {
        NameScreen(
            title = R.string.new_playlist,
            initialName = "",
            takenNames = all.map(Playlist::name),
            onSave = { creating = false; onCreate(it) },
            onClose = { creating = false },
        )
        return
    }
    if (renaming != null) {
        NameScreen(
            title = R.string.rename_playlist,
            initialName = renaming.name,
            takenNames = (all - renaming).map(Playlist::name),
            onSave = { renamingId = null; onRename(renaming.id, it) },
            onClose = { renamingId = null },
        )
        return
    }
    BackHandler(onBack = onClose)

    Scaffold(
        topBar = { TitleBar(stringResource(R.string.playlists), onClose) },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AddButton(R.string.new_bpm_playlist, onCreateByBpm)
                AddButton(R.string.new_playlist) { creating = true }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (playlists?.isEmpty() == true) Message(R.string.no_playlists)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding(buttons = 2)) {
                items(all, key = Playlist::id) { playlist ->
                    val count = remember(songs, playlist) { songsIn(songs, playlist).size }
                    ListItem(
                        modifier = Modifier.clickable { onEdit(playlist.id) },
                        headlineContent = { SingleLine(playlist.name) },
                        supportingContent = { SongCount(count) },
                        trailingContent = {
                            Row {
                                NamedButton(R.drawable.ic_edit, R.string.rename_item, playlist.name) {
                                    renamingId = playlist.id
                                }
                                NamedButton(R.drawable.ic_delete, R.string.delete_item, playlist.name) {
                                    deletingId = playlist.id
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    all.find { it.id == deletingId }?.let { playlist ->
        DeleteDialog(
            playlist.name,
            onConfirm = { deletingId = null; onDelete(playlist.id) },
            onDismiss = { deletingId = null },
        )
    }
}

/** Shows what was added to the playlist: linked folders first, then single songs. */
@Composable
private fun PlaylistEditor(
    playlist: Playlist,
    songs: List<Song>,
    onChange: ((Playlist) -> Playlist) -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit,
) {
    val folders = remember(playlist, songs) {
        playlist.folders.map { Folder(it, songsUnder(songs, it).size) }
            .sortedBy { it.path.joinToString("/").lowercase() }
    }
    val added = remember(playlist, songs) {
        val byPath = songs.associateBy(Song::path)
        playlist.songs.map { AddedSong(it, byPath[it]) }.sortedBy { it.title.lowercase() }
    }
    BackHandler(onBack = onClose)

    Scaffold(
        topBar = { TitleBar(playlist.name, onClose) },
        floatingActionButton = { AddButton(R.string.add_music, onAdd) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (folders.isEmpty() && added.isEmpty()) Message(R.string.playlist_empty)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding(buttons = 1)) {
                items(folders, key = { "folder:${it.path.joinToString("/")}" }) { folder ->
                    val name = folderName(folder.path)
                    ListItem(
                        leadingContent = { Icon(painterResource(R.drawable.ic_folder), null) },
                        headlineContent = { SingleLine(name) },
                        supportingContent = { SongCount(folder.songCount) },
                        trailingContent = {
                            NamedButton(R.drawable.ic_clear, R.string.remove_item, name) {
                                onChange { it.withoutFolder(folder.path) }
                            }
                        },
                    )
                }
                items(added, key = { "song:${it.path}" }) { item ->
                    ListItem(
                        headlineContent = { SingleLine(item.title) },
                        supportingContent = {
                            SingleLine(
                                when {
                                    item.song == null -> stringResource(R.string.song_missing)
                                    else -> item.song.artist ?: stringResource(R.string.unknown_artist)
                                },
                            )
                        },
                        trailingContent = {
                            NamedButton(R.drawable.ic_clear, R.string.remove_item, item.title) {
                                onChange { it.withoutSong(item.path) }
                            }
                        },
                    )
                }
            }
        }
    }
}

/** [song] is null when the file has been moved, renamed or deleted. */
private class AddedSong(val path: String, val song: Song?) {
    val title = song?.title ?: path.substringAfterLast('/')
}

@Composable
private fun NameScreen(
    title: Int,
    initialName: String,
    takenNames: List<String>,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
) {
    var input by rememberSaveable { mutableStateOf(initialName) }
    val name = input.trim()
    val taken = takenNames.any { it.equals(name, ignoreCase = true) }
    val valid = name.isNotEmpty() && !taken
    val focus = remember { FocusRequester() }
    BackHandler(onBack = onClose)

    Scaffold(
        topBar = {
            TitleBar(stringResource(title), onClose) {
                TextButton(onClick = { onSave(name) }, enabled = valid) {
                    Text(stringResource(R.string.save))
                }
            }
        },
    ) { padding ->
        // In here, because the text field does not exist yet when the code around it runs.
        LaunchedEffect(Unit) { focus.requestFocus() }
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier
                .padding(padding)
                .fillMaxWidth()
                .padding(16.dp)
                .focusRequester(focus),
            label = { Text(stringResource(R.string.playlist_name)) },
            singleLine = true,
            isError = taken,
            supportingText = { if (taken) Text(stringResource(R.string.name_taken)) },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { if (valid) onSave(name) }),
        )
    }
}

@Composable
private fun DeleteDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_question, name)) },
        text = { Text(stringResource(R.string.delete_explanation)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TitleBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { SingleLine(title) },
        navigationIcon = { ControlButton(R.drawable.ic_back, R.string.back, onBack) },
        actions = actions,
    )
}

@Composable
private fun AddButton(label: Int, onClick: () -> Unit) {
    // The version with separate text and icon parameters hides the text from screen readers.
    ExtendedFloatingActionButton(onClick = onClick) {
        Icon(painterResource(R.drawable.ic_add), contentDescription = null)
        Text(stringResource(label), Modifier.padding(start = 12.dp))
    }
}

/** A button whose label names the row it belongs to, for screen readers. */
@Composable
private fun NamedButton(icon: Int, label: Int, name: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painterResource(icon),
            stringResource(label, name),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SingleLine(text: String) =
    Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
