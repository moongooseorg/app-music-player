package app.musicplayer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Rounds each BPM, as the range is in whole numbers. */
fun songsWithBpm(songs: List<Song>, bpms: Map<Long, Float>, range: IntRange): List<Song> =
    songs.filter { song -> bpms[song.id]?.let { it.roundToInt() in range } == true }

/** Fills a new playlist with the songs of a folder that are in a BPM range, listed as a preview. */
@Composable
fun BpmPlaylistScreen(
    songs: List<Song>,
    bpms: Map<Long, Float>?,
    takenNames: List<String>,
    onCreate: (name: String, songs: List<Song>) -> Unit,
    onClose: () -> Unit,
) {
    val home = remember(songs) { homeFolder(songs) }
    var openPath by rememberSaveable(stateSaver = listSaver({ it }, { it })) { mutableStateOf(home) }
    var nameInput by rememberSaveable { mutableStateOf("") }
    var lowest by rememberSaveable { mutableStateOf("") }
    var highest by rememberSaveable { mutableStateOf("") }

    val path = remember(songs, openPath) { nearestFolderWithSongs(songs, openPath) }
    val inFolder = remember(songs, path) { songsUnder(songs, path) }
    val from = lowest.toIntOrNull()
    val to = highest.toIntOrNull()
    val range = if (from != null && to != null && from <= to) from..to else null
    val wrongOrder = from != null && to != null && from > to
    val found = remember(inFolder, bpms, range) {
        if (range == null || bpms == null) emptyList() else songsWithBpm(inFolder, bpms, range)
    }
    val contents = remember(songs, path, found) { folderContents(songs, path).copy(songs = found) }

    val suggestedName = range?.let {
        stringResource(R.string.bpm_playlist_name, folderName(path), it.first, it.last)
    }.orEmpty()
    val name = nameInput.trim().ifEmpty { suggestedName }
    val taken = takenNames.any { it.equals(name, ignoreCase = true) }

    BackHandler {
        if (path.isNotEmpty() && path != home) openPath = path.dropLast(1) else onClose()
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TitleBar(stringResource(R.string.new_bpm_playlist), onClose) {
                TextButton({ onCreate(name, found) }, enabled = found.isNotEmpty() && !taken) {
                    Text(stringResource(R.string.create))
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BpmField(R.string.lowest_bpm, lowest, wrongOrder, Modifier.weight(1f)) { lowest = it }
                    BpmField(R.string.highest_bpm, highest, wrongOrder, Modifier.weight(1f)) { highest = it }
                }
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.playlist_name)) },
                    placeholder = { Text(suggestedName) },
                    singleLine = true,
                    isError = taken,
                    supportingText = if (taken) {
                        { Text(stringResource(R.string.name_taken)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                )
                Text(
                    when {
                        wrongOrder -> stringResource(R.string.bpm_order)
                        range == null || bpms == null -> stringResource(R.string.bpm_playlist_hint)
                        else -> summary(found.size, inFolder.count { it.id !in bpms })
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (wrongOrder) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            FolderBrowser(
                contents = contents,
                onOpenFolder = { openPath = it },
                barAction = {},
                folderAction = {},
                songRow = { song ->
                    SongRow(song, Modifier, trailing = {
                        bpms?.get(song.id)?.let { Text(stringResource(R.string.value_bpm, it)) }
                    })
                },
            )
        }
    }
}

@Composable
private fun summary(found: Int, withoutBpm: Int): String {
    val matches = pluralStringResource(R.plurals.bpm_matches, found, found)
    if (withoutBpm == 0) return matches
    return matches + " " + pluralStringResource(R.plurals.without_bpm, withoutBpm, withoutBpm)
}

@Composable
private fun BpmField(
    label: Int,
    value: String,
    isError: Boolean,
    modifier: Modifier,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    value = value,
    onValueChange = { input -> onChange(input.filter(Char::isDigit).take(3)) },
    modifier = modifier,
    label = { Text(stringResource(label)) },
    isError = isError,
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
)
