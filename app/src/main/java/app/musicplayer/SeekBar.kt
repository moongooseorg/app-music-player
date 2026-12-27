package app.musicplayer

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/** Tap or drag to move through the song. The song only moves once the finger is lifted. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeekBar(progress: Progress, onSeek: (Long) -> Unit) {
    var draggedTo by remember { mutableStateOf<Float?>(null) }
    val interactionSource = remember { MutableInteractionSource() }
    val enabled = progress.durationMs > 0

    val position = draggedTo ?: progress.positionMs.toFloat()
    val elapsed = formatTime(position.toLong())
    val total = formatTime(progress.durationMs)
    val label = stringResource(R.string.song_position)
    val state = stringResource(R.string.position_of_duration, elapsed, total)

    Column {
        Slider(
            value = position,
            onValueChange = { draggedTo = it },
            onValueChangeFinished = {
                draggedTo?.let { onSeek(it.toLong()) }
                draggedTo = null
            },
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = state
            },
            enabled = enabled,
            valueRange = 0f..progress.durationMs.coerceAtLeast(1).toFloat(),
            interactionSource = interactionSource,
            thumb = {
                SliderDefaults.Thumb(
                    interactionSource = interactionSource,
                    enabled = enabled,
                    thumbSize = DpSize(16.dp, 16.dp),
                )
            },
            track = { sliderState ->
                SliderDefaults.Track(
                    sliderState = sliderState,
                    modifier = Modifier.height(4.dp),
                    enabled = enabled,
                    drawStopIndicator = null,
                    thumbTrackGapSize = 0.dp,
                )
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TimeText(elapsed)
            TimeText(total)
        }
    }
}

@Composable
private fun TimeText(time: String) {
    Text(
        time,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Formats as 3:07, or 1:02:07 from an hour up. */
fun formatTime(milliseconds: Long): String {
    val totalSeconds = milliseconds / 1_000
    val hours = totalSeconds / 3_600
    val minutes = totalSeconds / 60 % 60
    val seconds = (totalSeconds % 60).toString().padStart(2, '0')
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:$seconds"
    } else {
        "$minutes:$seconds"
    }
}
