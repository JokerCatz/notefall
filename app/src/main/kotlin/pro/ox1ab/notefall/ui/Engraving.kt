package pro.ox1ab.notefall.ui

import kotlin.math.abs
import pro.ox1ab.notefall.practice.Judge
import pro.ox1ab.notefall.song.Arrangement

/** Notes of one staff starting this close together are written as a chord. */
private const val CHORD_US = 30_000L

/** Signs of a chord nearer than this many steps (a sixth or less) do not fit one above the other. */
private const val SIGN_CLEARANCE = 6

/** A chord with more signs than this has them all in one column: nothing could be read anyway. */
private const val MAX_SIGNS_PLACED = 12

/**
 * How each note of [arr] is written, by note index. Worked out once for the whole song, since what a
 * note shows depends on the notes before it.
 */
class Engraving(arr: Arrangement, signatures: Signatures) {
    private val notes = arr.song.notes

    val steps = IntArray(notes.size)
    val treble = BooleanArray(notes.size) { Staff.treble(arr.parts[it], notes[it].pitch) }

    /** The sign printed before the head, if any. */
    val accidentals = arrayOfNulls<Accidental>(notes.size)

    /** Heads drawn one head width to the right, clear of the note a step below. */
    val shifted = BooleanArray(notes.size)

    /** How many places further left than usual the sign stands. */
    val signColumns = IntArray(notes.size)

    init {
        spell(arr, signatures)
        arrangeChords(treble = true)
        arrangeChords(treble = false)
    }

    /** A sign stays in force on its staff and step until the bar line. */
    private fun spell(arr: Arrangement, signatures: Signatures) {
        val measures = arr.song.measures
        var measure = 0
        var key = 0
        // By step and staff, the alterations that differ from the key signature's since the bar line.
        val altered = HashMap<Int, Int>()
        for (i in notes.indices) {
            val note = notes[i]
            while (measure + 1 < measures.size && measures[measure + 1].startTick <= note.startTick) {
                measure++
                altered.clear()
            }
            val fifths = signatures.fifthsAtTick(note.startTick)
            if (fifths != key) {
                key = fifths
                altered.clear()
            }
            val spelling = Staff.spell(note.pitch, fifths)
            steps[i] = spelling.step
            val place = spelling.step * 2 + if (treble[i]) 1 else 0
            val inForce = altered[place] ?: Staff.keyAlter(spelling.step, fifths)
            if (spelling.alter != inForce) {
                accidentals[i] = Accidental.of(spelling.alter)
                altered[place] = spelling.alter
            }
        }
    }

    private fun arrangeChords(treble: Boolean) {
        val chord = ArrayList<Int>()
        for (i in notes.indices) {
            if (this.treble[i] != treble) continue
            if (chord.isNotEmpty() && notes[i].startUs - notes[chord[0]].startUs > CHORD_US) {
                arrange(chord)
                chord.clear()
            }
            chord += i
        }
        arrange(chord)
    }

    private fun arrange(chord: MutableList<Int>) {
        if (chord.size < 2) return
        chord.sortWith(compareBy<Int> { steps[it] }.thenBy { notes[it].pitch })
        for (n in 1 until chord.size) {
            val below = chord[n - 1]
            val i = chord[n]
            // In a cluster the heads alternate. One key written twice stays one head.
            shifted[i] = if (notes[i].pitch == notes[below].pitch) {
                shifted[below]
            } else {
                steps[i] - steps[below] <= 1 && !shifted[below]
            }
        }
        if (chord.count { accidentals[it] != null } > MAX_SIGNS_PLACED) return
        // From the top, each sign takes the nearest column that is free at its height.
        val placed = ArrayList<Int>()
        for (n in chord.indices.reversed()) {
            val i = chord[n]
            if (accidentals[i] == null) continue
            var column = 0
            while (placed.any { signColumns[it] == column && abs(steps[it] - steps[i]) < SIGN_CLEARANCE }) column++
            signColumns[i] = column
            placed += i
        }
    }
}

/**
 * The staff a key held on the piano at [nowUs] belongs on: that of the part with a note of [pitch]
 * among [candidates] (indices into `song.notes`) that is sounding then, or is due soon enough for the
 * key to count as it. Of several, the one starting nearest; null when there is none.
 */
fun heldTreble(arr: Arrangement, candidates: IntRange, pitch: Int, nowUs: Long): Boolean? {
    var found: Int? = null
    var distance = Long.MAX_VALUE
    for (i in candidates) {
        val note = arr.song.notes[i]
        if (note.pitch != pitch || nowUs < note.startUs - Judge.GOOD_US || nowUs >= note.startUs + note.durationUs) continue
        val from = abs(note.startUs - nowUs)
        if (from < distance) {
            found = i
            distance = from
        }
    }
    return found?.let { Staff.treble(arr.parts[it], pitch) }
}
