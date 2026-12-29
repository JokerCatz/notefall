package pro.ox1ab.notefall.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.record.Take

/** The recordings: the takes, newest first. [onOpen] gets the one tapped, ready for the play screen. */
@Composable
fun TakesList(modifier: Modifier = Modifier, onOpen: (OpenSong) -> Unit) {
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var takes by remember { mutableStateOf<List<Take>?>(null) }
    LaunchedEffect(version) { takes = withContext(Dispatchers.IO) { App.takes.list() } }
    var renaming by remember { mutableStateOf<Take?>(null) }
    var deleting by remember { mutableStateOf<Take?>(null) }
    var unreadable by remember { mutableStateOf(false) }

    fun open(take: Take) {
        scope.launch {
            val song = withContext(Dispatchers.IO) {
                try {
                    openedTake(App.takes.load(take), take.name)
                } catch (e: Exception) {
                    null
                }
            }
            if (song != null && song.arr.song.notes.isNotEmpty()) onOpen(song) else unreadable = true
        }
    }

    Column(modifier.widthIn(max = 640.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.my_recordings), style = MaterialTheme.typography.titleMedium)
        if (takes?.isEmpty() == true) {
            Text(stringResource(R.string.no_recordings), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(takes.orEmpty(), key = { it.name }) { take ->
                Row(
                    Modifier.fillMaxWidth().height(56.dp).clickable { open(take) }.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(take.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(clock(take.durationUs), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { renaming = take }, Modifier.height(48.dp)) { Text(stringResource(R.string.rename)) }
                    TextButton(onClick = { deleting = take }, Modifier.height(48.dp)) { Text(stringResource(R.string.delete)) }
                }
                HorizontalDivider()
            }
        }
    }

    renaming?.let {
        RenameTakeDialog(
            it,
            onDone = {
                renaming = null
                version++
            },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let {
        DeleteTakeDialog(
            it,
            onDone = {
                deleting = null
                version++
            },
            onDismiss = { deleting = null },
        )
    }
    if (unreadable) {
        AlertDialog(
            onDismissRequest = { unreadable = false },
            title = { Text(stringResource(R.string.unreadable)) },
            confirmButton = { TextButton(onClick = { unreadable = false }) { Text(stringResource(R.string.ok)) } },
        )
    }
}
