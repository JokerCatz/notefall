package pro.ox1ab.notefall.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Hands
import pro.ox1ab.notefall.song.KeySig
import pro.ox1ab.notefall.song.Measure
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Track

class EngravingTest {
    /** A quarter note at [beat], in bars of four beats; track 0 is the right hand. */
    private fun note(beat: Int, pitch: Int, track: Int = 0, lateUs: Long = 0) =
        Note(pitch, beat * 500_000L + lateUs, 400_000, 80, track, beat * 480L)

    private fun engrave(vararg notes: Note, fifths: Int = 0): Engraving {
        val arr = arrangement(*notes, fifths = fifths)
        return Engraving(arr, Signatures(arr.song))
    }

    private fun arrangement(vararg notes: Note, fifths: Int = 0): Arrangement {
        val measures = List(4) { Measure(it + 1, it * 2_000_000L, it * 1920L) }
        val song = Song(
            480, listOf(Track(0, "rh", 0), Track(1, "lh", 0)), notes.toList(), emptyList(), measures,
            emptyList(), emptyList(), listOf(KeySig(0, fifths, false)), 8_000_000,
        )
        return Arrangement(song, Hands(right = 0, left = 1))
    }

    private fun signs(engraving: Engraving) = engraving.accidentals.toList()

    @Test
    fun sharpCarriesThroughTheBar() =
        assertEquals(listOf(Accidental.SHARP, null), signs(engrave(note(0, 61), note(1, 61))))

    @Test
    fun naturalCancelsWithinTheBar() = assertEquals(
        listOf(Accidental.SHARP, null, Accidental.NATURAL, null),
        signs(engrave(note(0, 61), note(1, 61), note(2, 60), note(3, 60))),
    )

    @Test
    fun barLineResetsToTheKey() = assertEquals(
        listOf(Accidental.SHARP, Accidental.SHARP, null),
        signs(engrave(note(0, 61), note(4, 61), note(8, 60))),
    )

    @Test
    fun otherOctaveIsIndependent() = assertEquals(
        // C sharp 4 leaves C5 natural without a sign, and C sharp 5 still needs one.
        listOf(Accidental.SHARP, null, Accidental.SHARP),
        signs(engrave(note(0, 61), note(1, 72), note(2, 73))),
    )

    @Test
    fun staffsAreIndependent() = assertEquals(
        listOf(Accidental.SHARP, Accidental.SHARP),
        signs(engrave(note(0, 61), note(1, 61, track = 1))),
    )

    @Test
    fun carriedSignInAKey() = assertEquals(
        // F major: B natural, B natural, then B flat needs its sign back.
        listOf(Accidental.NATURAL, null, Accidental.FLAT, null),
        signs(engrave(note(0, 71), note(1, 71), note(2, 70), note(3, 70), fifths = -1)),
    )

    @Test
    fun upperNoteOfASecondIsShifted() {
        val engraving = engrave(note(0, 60), note(0, 62, lateUs = 20_000), note(1, 64), note(1, 67))
        assertEquals(listOf(false, true, false, false), engraving.shifted.toList())
    }

    @Test
    fun clusterAlternatesAndStaffsDoNotMix() {
        val engraving = engrave(note(0, 59, track = 1), note(0, 60), note(0, 62), note(0, 64), note(1, 65))
        assertEquals(listOf(false, false, true, false, false), engraving.shifted.toList())
    }

    @Test
    fun notesApartInTimeAreNotAChord() {
        val engraving = engrave(note(0, 60), note(0, 62, lateUs = 40_000))
        assertEquals(listOf(false, false), engraving.shifted.toList())
    }

    @Test
    fun closeSignsOfAChordAreStaggered() {
        // From the top: C sharp 5 and the D sharp a seventh below fit one column; C sharp 4 does not.
        val engraving = engrave(note(0, 61), note(0, 63), note(0, 73))
        assertEquals(listOf(1, 0, 0), engraving.signColumns.toList())
    }

    @Test
    fun aDoubledNoteTakesTheShiftOfTheOneBelow() {
        val engraving = engrave(note(0, 60), note(0, 62), note(0, 62), note(0, 64))
        assertEquals(listOf(false, true, true, false), engraving.shifted.toList())
    }

    @Test
    fun aHugeClusterFallsBackToOneSignColumn() {
        val notes = Array(300) { note(0, 21 + it % 88) }
        val started = System.nanoTime()
        val engraving = engrave(*notes)
        assertTrue(System.nanoTime() - started < 1_000_000_000L)
        assertTrue(engraving.signColumns.all { it == 0 })
    }

    @Test
    fun aHeldKeyIsWrittenOnTheStaffOfItsNoteAtTheNowLine() {
        // A left-hand D4 from the second beat, and a right-hand A3 with it.
        val arr = arrangement(note(1, 62, track = 1), note(1, 57))
        val all = 0..1
        assertEquals(false, heldTreble(arr, all, 62, 500_000))
        assertEquals(false, heldTreble(arr, all, 62, 300_000)) // pressed early
        assertEquals(true, heldTreble(arr, all, 57, 600_000))
        assertEquals(null, heldTreble(arr, all, 62, 0))
        assertEquals(null, heldTreble(arr, all, 62, 900_000)) // over
        assertEquals(null, heldTreble(arr, all, 64, 500_000))
    }
}
