package app.musicplayer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Rounds each BPM, as the range is in whole numbers. */
fun songsWithBpm(songs: List<Song>, bpms: Map<Long, Float>, range: IntRange): List<Song> =
    songs.filter { song -> bpms[song.id]?.let { it.roundToInt() in range } == true }

/**
 * Browses and searches the library like the player, with checkboxes to fill a playlist. While a BPM
 * range is set, only the songs in it are listed and added, and no folders are linked.
 */
@Composable
fun MusicPicker(
    playlist: Playlist,
    songs: List<Song>,
    bpms: Map<Long, Float>?,
    onChange: ((Playlist) -> Playlist) -> Unit,
    onClose: () -> Unit,
) {
    val home = remember(songs) { homeFolder(songs) }
    var query by rememberSaveable { mutableStateOf("") }
    var openPath by rememberSaveable(stateSaver = listSaver({ it }, { it })) {
        mutableStateOf(home)
    }
    val path = remember(songs, openPath) { nearestFolderWithSongs(songs, openPath) }
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    var lowest by rememberSaveable { mutableStateOf("") }
    var highest by rememberSaveable { mutableStateOf("") }
    val from = lowest.toIntOrNull()
    val to = highest.toIntOrNull()
    val range = if (filterOpen && from != null && to != null && from <= to) from..to else null
    val filtering = range != null && bpms != null
    val listed = remember(songs, bpms, range) {
        if (range == null || bpms == null) songs else songsWithBpm(songs, bpms, range)
    }
    val contents = remember(listed, path) { folderContents(listed, path) }
    val searching = query.isNotBlank()
    // Null while the first results are being found.
    var results by remember { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(listed, query) {
        results = withContext(Dispatchers.Default) { searchSongs(listed, query) }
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
            bpm = if (filtering) bpms?.get(song.id) else null,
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
                BpmFilter(
                    open = filterOpen,
                    lowest = lowest,
                    highest = highest,
                    wrongOrder = from != null && to != null && from > to,
                    onToggle = {
                        filterOpen = !filterOpen
                        lowest = ""
                        highest = ""
                    },
                    onLowest = { lowest = it },
                    onHighest = { highest = it },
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
                filtering -> FolderBrowser(
                    contents = contents,
                    onOpenFolder = { openPath = it },
                    barAction = { AddMatchesButton(songsUnder(listed, path), playlist, onChange) },
                    folderAction = { MatchesCheckbox(it, songsUnder(listed, it), playlist, onChange) },
                    folderDetail = { folder ->
                        val total = songsUnder(songs, folder.path).size
                        Text(pluralStringResource(R.plurals.matches_of, total, folder.songCount, total))
                    },
                    footer = {
                        val inFolder = songsUnder(songs, path)
                        FilterNotes(contents.songCount, inFolder.count { it.id !in bpms.orEmpty() })
                    },
                    songRow = songRow,
                )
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

/** The directory to filter by is simply the one that is open. */
@Composable
private fun BpmFilter(
    open: Boolean,
    lowest: String,
    highest: String,
    wrongOrder: Boolean,
    onToggle: () -> Unit,
    onLowest: (String) -> Unit,
    onHighest: (String) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
        FilterChip(
            selected = open,
            onClick = onToggle,
            label = { Text(stringResource(R.string.filter_by_bpm)) },
            trailingIcon = if (open) {
                { Icon(painterResource(R.drawable.ic_clear), null, Modifier.size(FilterChipDefaults.IconSize)) }
            } else {
                null
            },
        )
        if (open) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BpmField(R.string.lowest_bpm, lowest, wrongOrder, ImeAction.Next, Modifier.weight(1f), onLowest)
                BpmField(R.string.highest_bpm, highest, wrongOrder, ImeAction.Done, Modifier.weight(1f), onHighest)
            }
        }
        if (wrongOrder) {
            Text(
                stringResource(R.string.bpm_order),
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun BpmField(
    label: Int,
    value: String,
    isError: Boolean,
    imeAction: ImeAction,
    modifier: Modifier,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    value = value,
    onValueChange = { input -> onChange(input.filter(Char::isDigit).take(3)) },
    modifier = modifier,
    label = { Text(stringResource(label)) },
    isError = isError,
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
)

@Composable
private fun FilterNotes(matches: Int, withoutBpm: Int) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (matches == 0) Text(stringResource(R.string.no_bpm_matches))
        if (withoutBpm > 0) {
            Text(
                pluralStringResource(R.plurals.without_bpm, withoutBpm, withoutBpm),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Adds every match in the open folder that is not in the playlist yet. */
@Composable
private fun AddMatchesButton(
    matches: List<Song>,
    playlist: Playlist,
    onChange: ((Playlist) -> Playlist) -> Unit,
) {
    val missing = matches.filterNot(playlist::includes)
    val added = missing.isEmpty() && matches.isNotEmpty()
    PathBarButton(
        icon = if (added) R.drawable.ic_check else R.drawable.ic_add,
        text = if (added) {
            stringResource(R.string.added_count, matches.size)
        } else {
            stringResource(R.string.add_count, missing.size)
        },
        enabled = missing.isNotEmpty(),
        onClick = { onChange { it.withSongs(missing) } },
    )
}

/** Ticks the matches in a folder, rather than linking everything in it. */
@Composable
private fun MatchesCheckbox(
    path: FolderPath,
    matches: List<Song>,
    playlist: Playlist,
    onChange: ((Playlist) -> Playlist) -> Unit,
) {
    val label = stringResource(R.string.include_folder, folderName(path))
    Checkbox(
        checked = matches.all(playlist::includes),
        onCheckedChange = { checked ->
            onChange { if (checked) it.withSongs(matches) else it.withoutSongs(matches) }
        },
        modifier = Modifier.semantics { contentDescription = label },
        // Songs in linked folders cannot be unticked one by one.
        enabled = !matches.all { playlist.includesFolder(it.folder) },
    )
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
    bpm: Float?,
    onCheckedChange: (Boolean) -> Unit,
) {
    SongRow(
        song,
        Modifier.toggleable(checked, enabled, Role.Checkbox, onCheckedChange),
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (bpm != null) Text(stringResource(R.string.value_bpm, bpm))
                // Lines up with the folder checkboxes, which have a touch area around them.
                Checkbox(checked, null, Modifier.padding(horizontal = 12.dp), enabled)
            }
        },
    )
}
