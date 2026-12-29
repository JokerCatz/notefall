package pro.ox1ab.notefall.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.midi.LinkState
import pro.ox1ab.notefall.record.Recorder
import pro.ox1ab.notefall.record.Take
import pro.ox1ab.notefall.song.Song

private const val KEYBOARD_PART = 0.22f
private const val TOUCH_VELOCITY = 80
private const val LIMIT_CHECK_MS = 200L
private val RECORDING_RED = Color(0xFFD32F2F)

/** A take whose saving failed. It outlives the screen, until it is saved or given up. */
private object Unsaved {
    var song by mutableStateOf<Song?>(null)
}

/** What the free screen does with a performance: shows it rising and, when asked, records it. */
private class Performance(val context: Context) {
    val notes = RisingNotes()
    private val recorder = Recorder()

    /** When the recording began, on System.nanoTime; null when not recording. */
    var since by mutableStateOf<Long?>(null)
        private set

    /** The take just saved, until it is dismissed or another recording starts. */
    var saved by mutableStateOf<Take?>(null)

    /** From the piano, on the link's thread. */
    val fromPiano: MidiListener = { status, data1, data2, atNs ->
        val at = if (atNs == 0L) System.nanoTime() else atNs
        when (status and 0xF0) {
            0x90 -> if (data2 > 0) notes.press(data1, false, at) else notes.release(data1, false, at)
            0x80 -> notes.release(data1, false, at)
        }
        recorder.onMessage(status, data1, data2, at)
    }

    fun touch(pitch: Int, down: Boolean) {
        val at = System.nanoTime()
        if (down) notes.press(pitch, true, at) else notes.release(pitch, true, at)
        recorder.onMessage(if (down) 0x90 else 0x80, pitch, if (down) TOUCH_VELOCITY else 0, at)
    }

    fun linkLost() {
        notes.releaseAll(System.nanoTime())
        recorder.releaseAll()
    }

    fun start() {
        saved = null
        recorder.start()
        since = System.nanoTime()
    }

    val full: Boolean get() = recorder.full

    /** Ends the recording, if there is one, and saves what was played. */
    fun stop() {
        if (since == null) return
        val limit = recorder.full
        since = null
        val song = recorder.stop()
        if (limit) toast(context, R.string.record_limit)
        if (song != null) save(song)
    }

    fun save(song: Song) {
        saved = tryTakes(context, R.string.save_failed) { App.takes.save(song) }
        Unsaved.song = song.takeIf { saved == null }
    }
}

/** A keyboard that shows what is played on the piano and plays it from the screen, and records both. */
@Composable
fun FreeScreen() {
    val link = App.link
    val piano by App.held.collectAsState()
    var mine by remember { mutableStateOf(emptySet<Int>()) }
    val context = LocalContext.current.applicationContext
    val performance = remember { Performance(context) }

    /** For a stop the user did not ask for on this screen: the take must not vanish unseen. */
    fun stopAndTell() {
        val before = performance.saved
        performance.stop()
        performance.saved?.takeIf { it != before }?.let { toast(context, R.string.saved, it.name) }
    }
    DisposableEffect(performance) {
        App.addListener(performance.fromPiano)
        onDispose {
            App.removeListener(performance.fromPiano)
            stopAndTell()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { stopAndTell() }
    LaunchedEffect(link) {
        var was = link.state.value
        link.state.collect {
            if (was == LinkState.CONNECTED && it != LinkState.CONNECTED) performance.linkLost()
            was = it
        }
    }
    val since = performance.since
    LaunchedEffect(since) {
        if (since == null) return@LaunchedEffect
        while (!performance.full) delay(LIMIT_CHECK_MS)
        performance.stop()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight * KEYBOARD_PART
        // The play screen has no top bar, so its height is this one's and that together.
        val fallingHeight = playNoteAreaDp((maxHeight + TOP_BAR_HEIGHT).value, App.keyboardSize).dp
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = with(LocalDensity.current) { height.toPx() }
        val layout = remember(widthPx, heightPx) { KeyboardLayout(widthPx, heightPx) }
        Column(Modifier.fillMaxSize()) {
            RecordBar(performance)
            Rising(performance.notes, fallingHeight, Modifier.weight(1f).fillMaxWidth())
            Keyboard(layout, piano, mine, Modifier.fillMaxWidth().height(height)) { pitch, down ->
                mine = if (down) mine + pitch else mine - pitch
                if (down) link.send(0x90, pitch, TOUCH_VELOCITY) else link.send(0x80, pitch, 0)
                performance.touch(pitch, down)
            }
        }
    }
}

/** Record or Stop with the time, and what can be done with the take just saved. */
@Composable
private fun RecordBar(performance: Performance) {
    var renaming by remember { mutableStateOf<Take?>(null) }
    var deleting by remember { mutableStateOf<Take?>(null) }
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val since = performance.since
        val tall = Modifier.height(48.dp)
        if (since == null) {
            // Another take must not push out one still to be saved.
            OutlinedButton(performance::start, tall, enabled = Unsaved.song == null) { Text(stringResource(R.string.record)) }
        } else {
            val colours = ButtonDefaults.buttonColors(containerColor = RECORDING_RED, contentColor = Color.White)
            Button(performance::stop, tall, colors = colours) { Text(stringResource(R.string.stop)) }
            val seconds = everyFrame(since) { (System.nanoTime() - since) / 1_000_000_000 }
            Text(stringResource(R.string.recording_time, clock(seconds * 1_000_000)), color = Color(0xFFFF6B6B))
        }
        Unsaved.song?.let { song ->
            Text(stringResource(R.string.save_failed), Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { performance.save(song) }, tall) { Text(stringResource(R.string.retry)) }
            TextButton(onClick = { Unsaved.song = null }, tall) { Text(stringResource(R.string.discard)) }
        }
        performance.saved?.let { take ->
            Text(
                stringResource(R.string.saved, take.name),
                Modifier.weight(1f, fill = false).padding(start = 16.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(
                onClick = {
                    tryTakes(performance.context, R.string.unreadable) {
                        openedTake(App.takes.load(take), take.name)
                    }?.let(App::play)
                },
                tall,
            ) { Text(stringResource(R.string.play)) }
            TextButton(onClick = { renaming = take }, tall) { Text(stringResource(R.string.rename)) }
            TextButton(onClick = { deleting = take }, tall) { Text(stringResource(R.string.delete)) }
        }
    }
    renaming?.let {
        RenameTakeDialog(
            it,
            onDone = { renamed ->
                performance.saved = renamed
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let {
        DeleteTakeDialog(
            it,
            onDone = {
                performance.saved = null
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}
