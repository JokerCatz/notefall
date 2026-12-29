package pro.ox1ab.notefall.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.KeySig
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Smf
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Tempo
import pro.ox1ab.notefall.song.TimeSig
import pro.ox1ab.notefall.song.Track
import pro.ox1ab.notefall.song.inferHands

/** Opens songs that exercise the staff view. Debug builds only. */
@Composable
fun StaffDemoButton() {
    DemoButton(R.string.open_staff_demo, R.string.staff_demo_title, ::sharpsDemo)
    DemoButton(R.string.open_flats_demo, R.string.flats_demo_title, ::flatsDemo)
}

@Composable
private fun DemoButton(@StringRes label: Int, @StringRes titleId: Int, bytes: () -> ByteArray) {
    val title = stringResource(titleId)
    Button(
        onClick = {
            val song = Smf.read(bytes())
            App.play(OpenSong(Arrangement(song, inferHands(song)), title))
        },
        Modifier.height(48.dp),
    ) { Text(stringResource(label)) }
}

/**
 * D major at 96 bpm with accidentals (sharps, naturals, a flat pitch) and both hands reaching far
 * into ledger lines.
 */
private fun sharpsDemo(): ByteArray = demoBytes(
    fifths = 2,
    quarterUs = 625_000,
    right = listOf(62, 66, 69, 72, 73, 68, 70, 74, 60, 61, 78, 84, 86, 88, 79, 65, 74, 57, 81, 91).map { listOf(it) },
    left = listOf(50, 57, 49, 48, 45, 44, 43, 38, 36, 33, 52, 60, 62, 64, 47, 41, 38, 26, 50, 38).map { listOf(it) },
)

/**
 * E flat major, quick enough for two bars to show at once: a B flat from the key, an A natural twice
 * in a bar, the A flat after it, a second, signs in a chord, and the next bar's A natural.
 */
private fun flatsDemo(): ByteArray = demoBytes(
    fifths = -3,
    quarterUs = 450_000,
    right = listOf(listOf(70), listOf(69), listOf(69), listOf(68), listOf(63, 65), listOf(61, 64), listOf(69), listOf(73)),
    left = listOf(listOf(51), listOf(45), listOf(45), listOf(46), listOf(48, 50), listOf(39), listOf(47, 49), listOf(51)),
)

/** A song with a chord of each hand on every beat; the right hand is the first track. */
private fun demoBytes(fifths: Int, quarterUs: Long, right: List<List<Int>>, left: List<List<Int>>): ByteArray {
    val ppq = 480
    val notes = listOf(right, left).flatMapIndexed { track, beats ->
        beats.flatMapIndexed { i, chord ->
            chord.map { Note(it, i * quarterUs, quarterUs * 9 / 10, 70, track, i * ppq.toLong()) }
        }
    }.sortedWith(compareBy<Note> { it.startUs }.thenBy { it.pitch })
    val song = Song(
        ppq = ppq,
        tracks = listOf(Track(0, "RH", 0), Track(1, "LH", 0)),
        notes = notes,
        pedals = emptyList(),
        measures = emptyList(), // not written: reading the file makes them
        tempos = listOf(Tempo(0, quarterUs.toInt())),
        timeSigs = listOf(TimeSig(0, 4, 4)),
        keySigs = listOf(KeySig(0, fifths, false)),
        durationUs = notes.maxOf { it.startUs + it.durationUs },
    )
    return Smf.write(song)
}
