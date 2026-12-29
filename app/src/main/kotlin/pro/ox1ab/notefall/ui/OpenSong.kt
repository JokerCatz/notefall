package pro.ox1ab.notefall.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.library.Entry
import pro.ox1ab.notefall.library.Library
import pro.ox1ab.notefall.library.MAX_SONG_BYTES
import pro.ox1ab.notefall.library.SongTooLargeException
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Hands
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Smf
import pro.ox1ab.notefall.song.SmfException
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Tempo
import pro.ox1ab.notefall.song.TimeSig
import pro.ox1ab.notefall.song.Track
import pro.ox1ab.notefall.song.inferHands

/**
 * The song on the play screen. [roles] are who plays what when it opens; [key] is the library
 * entry's, null for any other song.
 */
class OpenSong(arr: Arrangement, val title: String, val roles: Roles = Roles(), val key: String? = null) {
    /** Compose state: it changes when the hands are chosen anew. */
    var arr by mutableStateOf(arr)
        private set

    fun rearrange(hands: Hands) {
        arr = Arrangement(arr.song, hands)
    }
}

/** More would hold up the main thread when the Session is made. */
private const val MAX_NOTES = 200_000
private val MIDI_TYPES = arrayOf("audio/midi", "audio/x-midi", "application/octet-stream")
/** What went wrong with a file, as string resources. */
data class Problem(@param:StringRes val title: Int, @param:StringRes val message: Int?)

sealed interface Loaded {
    class Ok(val song: OpenSong) : Loaded

    class Failed(val problem: Problem) : Loaded
}

/** Picks a MIDI file and opens it on the play screen. */
@Composable
fun OpenFileButton() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<Problem?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (val loaded = withContext(Dispatchers.IO) { load(context, uri) }) {
                is Loaded.Ok -> App.play(loaded.song)
                is Loaded.Failed -> problem = loaded.problem
            }
        }
    }
    Button(onClick = { picker.launch(MIDI_TYPES) }, Modifier.height(48.dp)) { Text(stringResource(R.string.open_file)) }
    problem?.let { ProblemDialog(it) { problem = null } }
}

@Composable
fun ProblemDialog(problem: Problem, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(problem.title)) },
        text = problem.message?.let { message -> { Text(stringResource(message)) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}

/** Reads and prepares a song of the library. Call it off the main thread. */
fun loadEntry(library: Library, entry: Entry): Loaded = try {
    parseSong(library.bytes(entry), entry.title.ifEmpty { entry.id }, key = entry.key)
} catch (e: SongTooLargeException) {
    tooLarge()
} catch (e: IOException) {
    Loaded.Failed(Problem(R.string.unreadable, R.string.not_found))
} catch (e: OutOfMemoryError) {
    tooLarge()
}

/** Opens the built-in scale, for trying the app without a file. Debug builds only. */
@Composable
fun DemoSongButton() {
    val title = stringResource(R.string.demo_song_title)
    Button(
        onClick = {
            val song = Smf.read(demoSongBytes())
            App.play(OpenSong(Arrangement(song, inferHands(song)), title))
        },
        Modifier.height(48.dp),
    ) { Text(stringResource(R.string.open_demo_song)) }
}

/** Reads and prepares a file; all of it off the main thread. */
private fun load(context: Context, uri: Uri): Loaded = try {
    var name: String? = null
    var size = 0L
    val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    context.contentResolver.query(uri, columns, null, null, null)?.use {
        if (it.moveToFirst()) {
            name = it.getString(0)
            size = it.getLong(1) // 0 when unknown: the read below is bounded too
        }
    }
    val bytes = if (size > MAX_SONG_BYTES) {
        null
    } else {
        val input = checkNotNull(context.contentResolver.openInputStream(uri))
        input.use { readAtMost(it, MAX_SONG_BYTES) }
    }
    if (bytes == null) tooLarge() else parseSong(bytes, titleOf(name ?: uri.lastPathSegment.orEmpty()))
} catch (e: OutOfMemoryError) {
    tooLarge()
} catch (e: Exception) { // the provider behind the file can fail in any way
    // Only the kind: the uri and the message carry the file's name.
    Log.w("OpenSong", "could not read a file: ${e.javaClass.simpleName}")
    Loaded.Failed(Problem(R.string.unreadable, R.string.cannot_open))
}

/** The song in [bytes], ready for the play screen, or what is wrong with it. */
fun parseSong(bytes: ByteArray, title: String, maxNotes: Int = MAX_NOTES, key: String? = null): Loaded = try {
    val song = Smf.read(bytes)
    when {
        song.notes.isEmpty() -> Loaded.Failed(Problem(R.string.no_notes, null))
        song.notes.size > maxNotes -> tooLarge()
        else -> Loaded.Ok(OpenSong(Arrangement(song, inferHands(song)), title, key = key))
    }
} catch (e: SmfException) {
    Loaded.Failed(Problem(R.string.unreadable, R.string.not_midi))
} catch (e: OutOfMemoryError) {
    tooLarge()
}

private fun tooLarge() = Loaded.Failed(Problem(R.string.unreadable, R.string.too_large))

/** All of [input], or null when it is more than [limit] bytes; never holds much more than that. */
fun readAtMost(input: InputStream, limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) return out.toByteArray()
        if (out.size() + count > limit) return null
        out.write(buffer, 0, count)
    }
}

/** A file's display name without its extension. */
fun titleOf(name: String): String = name.substringBeforeLast('.').ifEmpty { name }

/** A C major scale over two octaves and back, in both hands an octave apart, at 120 bpm. */
fun demoSongBytes(): ByteArray {
    val ppq = 480
    val quarterUs = 500_000L
    val up = listOf(0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24)
    val scale = up + up.reversed().drop(1)
    val notes = scale.flatMapIndexed { i, step ->
        listOf(48, 60).mapIndexed { hand, base ->
            val track = 1 - hand // the right hand is the first track
            Note(base + step, i * quarterUs, quarterUs * 9 / 10, 70, track, i * ppq.toLong())
        }
    }
    val song = Song(
        ppq = ppq,
        tracks = listOf(Track(0, "RH", 0), Track(1, "LH", 0)),
        notes = notes,
        pedals = emptyList(),
        measures = emptyList(), // not written: reading the file makes them
        tempos = listOf(Tempo(0, quarterUs.toInt())),
        timeSigs = listOf(TimeSig(0, 4, 4)),
        keySigs = emptyList(),
        durationUs = notes.maxOf { it.startUs + it.durationUs },
    )
    return Smf.write(song)
}
