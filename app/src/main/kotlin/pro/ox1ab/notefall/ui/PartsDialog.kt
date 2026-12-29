package pro.ox1ab.notefall.ui

import androidx.compose.foundation.layout.Arrangement as Spacing
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Hands
import pro.ox1ab.notefall.song.Part
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.assignHand

private val NOTE_NAMES = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
private val PART_NAMES =
    listOf(Part.RIGHT to R.string.right_hand, Part.LEFT to R.string.left_hand, Part.BACKING to R.string.backing)

/** A pitch as a name, with middle C as C4. */
internal fun noteName(pitch: Int): String = "${NOTE_NAMES[pitch % 12]}${pitch / 12 - 1}"

/** [name] is null for a track that has none. */
internal data class TrackSummary(val index: Int, val name: String?, val notes: Int, val range: String)

internal fun trackSummaries(song: Song): List<TrackSummary> {
    val byTrack = song.notes.groupBy { it.track }
    return song.tracks.mapNotNull { track ->
        val notes = byTrack[track.index] ?: return@mapNotNull null
        TrackSummary(
            track.index,
            track.name.ifBlank { null },
            notes.size,
            "${noteName(notes.minOf { it.pitch })}–${noteName(notes.maxOf { it.pitch })}",
        )
    }
}

/** Parts: which track is the right hand, which the left, the rest being backing. */
@Composable
fun PartsDialog(arr: Arrangement, onDone: (Hands) -> Unit, onDismiss: () -> Unit) {
    val tracks = remember(arr) { trackSummaries(arr.song) }
    var hands by remember(arr) { mutableStateOf(arr.hands) }
    val choosable = tracks.size > 1
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.parts)) },
        text = {
            if (!choosable) {
                Text(stringResource(R.string.single_track))
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Spacing.spacedBy(4.dp)) {
                    for (track in tracks) {
                        TrackRow(track, partOf(hands, track.index)) { hands = assignHand(hands, track.index, it) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (choosable) onDone(hands) else onDismiss() }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = if (choosable) {
            { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
        } else {
            null
        },
    )
}

private fun partOf(hands: Hands, track: Int): Part = when (track) {
    hands.right -> Part.RIGHT
    hands.left -> Part.LEFT
    else -> Part.BACKING
}

@Composable
private fun TrackRow(track: TrackSummary, chosen: Part, onChoose: (Part) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Spacing.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(track.name ?: stringResource(R.string.track_fallback, track.index + 1), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                pluralStringResource(R.plurals.track_notes, track.notes, track.notes, track.range),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        for ((part, label) in PART_NAMES) {
            FilterChip(
                selected = chosen == part,
                onClick = { onChoose(part) },
                label = { Text(stringResource(label)) },
                modifier = Modifier.height(48.dp),
            )
        }
    }
}
