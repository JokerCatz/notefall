package pro.ox1ab.notefall.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Hands
import pro.ox1ab.notefall.song.KeySig
import pro.ox1ab.notefall.song.Measure
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Part
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Tempo
import pro.ox1ab.notefall.song.TimeSig
import pro.ox1ab.notefall.song.Track

class StaffTest {
    @Test
    fun middleCIsStepZero() = assertEquals(StaffPos(0, null), Staff.pos(60, 0))

    @Test
    fun cSharpInCMajor() = assertEquals(StaffPos(0, Accidental.SHARP), Staff.pos(61, 0))

    @Test
    fun fSharpInGMajorNeedsNoSign() = assertEquals(StaffPos(3, null), Staff.pos(66, 1))

    @Test
    fun fNaturalInGMajor() = assertEquals(StaffPos(3, Accidental.NATURAL), Staff.pos(65, 1))

    @Test
    fun bFlatInFMajor() = assertEquals(StaffPos(6, null), Staff.pos(70, -1))

    @Test
    fun flatSpellingInFlatKeys() = assertEquals(StaffPos(1, Accidental.FLAT), Staff.pos(61, -1))

    @Test
    fun belowMiddleC() = assertEquals(StaffPos(-1, null), Staff.pos(59, 0))

    @Test
    fun eSharpInFSharpMajor() = assertEquals(StaffPos(2, null), Staff.pos(65, 6))

    @Test
    fun bSharpInCSharpMajor() = assertEquals(StaffPos(-1, null), Staff.pos(60, 7))

    @Test
    fun cFlatInGFlatMajor() = assertEquals(StaffPos(0, null), Staff.pos(59, -6))

    @Test
    fun fFlatInCFlatMajor() = assertEquals(StaffPos(3, null), Staff.pos(64, -7))

    @Test
    fun everyScaleDegreeIsUnsignedInItsKey() {
        for (fifths in -7..7) {
            val tonic = 60 + (fifths * 7).mod(12)
            for (degree in listOf(0, 2, 4, 5, 7, 9, 11)) {
                assertEquals("$fifths fifths, degree $degree", null, Staff.pos(tonic + degree, fifths).accidental)
            }
        }
    }

    @Test
    fun spellingGivesTheAlteration() {
        assertEquals(Spelling(3, 1), Staff.spell(66, 1))
        assertEquals(Spelling(-1, 1), Staff.spell(60, 7))
        assertEquals(Spelling(3, 0), Staff.spell(65, 1))
    }

    @Test
    fun ledgerForMiddleCOnBoth() {
        assertEquals(listOf(0), Staff.ledgerSteps(0, treble = true))
        assertEquals(listOf(0), Staff.ledgerSteps(0, treble = false))
    }

    @Test
    fun ledgerHighAbove() = assertEquals(listOf(12), Staff.ledgerSteps(13, treble = true))

    @Test
    fun ledgerFarOutsideEachStaff() {
        assertEquals(listOf(0, -2), Staff.ledgerSteps(-3, treble = true))
        assertEquals(listOf(0, 2), Staff.ledgerSteps(3, treble = false))
        assertEquals(listOf(-12, -14), Staff.ledgerSteps(-15, treble = false))
        assertEquals(emptyList<Int>(), Staff.ledgerSteps(1, treble = true))
        assertEquals(emptyList<Int>(), Staff.ledgerSteps(-11, treble = false))
    }

    @Test
    fun keySignatureOfDMajorTreble() = assertEquals(listOf(10, 7), Staff.keySignatureSteps(2, treble = true))

    @Test
    fun keySignatureInBassAndFlats() {
        assertEquals(listOf(-4, -7), Staff.keySignatureSteps(2, treble = false))
        assertEquals(listOf(6, 9, 5), Staff.keySignatureSteps(-3, treble = true))
        assertEquals(emptyList<Int>(), Staff.keySignatureSteps(0, treble = true))
    }

    @Test
    fun clefFollowsTheHand() {
        assertTrue(Staff.treble(Part.RIGHT, 30))
        assertTrue(!Staff.treble(Part.LEFT, 90))
        assertTrue(Staff.treble(Part.BACKING, 60))
        assertTrue(!Staff.treble(Part.BACKING, 59))
    }

    /** 100 px per second on a 1000 px view, the now line at 200: two seconds behind, eight ahead. */
    private val geometry = SheetGeometry(widthPx = 1000f, pxPerSecond = 100f)

    private fun note(startUs: Long, durationUs: Long = 500_000) = Note(60, startUs, durationUs, 80, 0, 0)

    private fun song(
        notes: List<Note>,
        tempos: List<Tempo> = emptyList(),
        timeSigs: List<TimeSig> = emptyList(),
        keySigs: List<KeySig> = emptyList(),
    ) = Song(480, listOf(Track(0, "rh", 0)), notes, emptyList(), listOf(Measure(1, 0, 0)), tempos, timeSigs, keySigs, 0)

    @Test
    fun noteAtNowSitsOnTheNowLine() = assertEquals(200f, geometry.x(3_000_000, 3_000_000), 0f)

    @Test
    fun laterNotesAreToTheRight() = assertEquals(300f, geometry.x(4_000_000, 3_000_000), 0.001f)

    @Test
    fun visibleIsBounded() {
        val arr = Arrangement(song(List(20_000) { note(it * 100_000L) }), Hands(0, null))
        val range = geometry.visible(arr, 1_000_000_000)
        assertTrue(10_000 in range)
        // Ten seconds across and one note length back, at ten notes a second, and a little more.
        assertTrue("${range.count()} notes", range.count() in 100..120)
    }

    @Test
    fun signaturesInEffect() {
        // 120 bpm, then 60 bpm from the second bar: tick 3840 is at 2 s + 4 s.
        val signatures = Signatures(
            song(
                emptyList(),
                tempos = listOf(Tempo(0, 500_000), Tempo(1920, 1_000_000)),
                timeSigs = listOf(TimeSig(0, 4, 4), TimeSig(3840, 3, 4)),
                keySigs = listOf(KeySig(0, 0, false), KeySig(1920, 2, false)),
            ),
        )
        assertEquals(0, signatures.fifthsAtTick(1919))
        assertEquals(2, signatures.fifthsAtTick(1920))
        assertEquals(0, signatures.fifthsAt(-1_000_000))
        assertEquals(2, signatures.fifthsAt(2_000_000))
        assertEquals(4, signatures.timeAt(5_999_999).numerator)
        assertEquals(3, signatures.timeAt(6_000_000).numerator)
    }

    @Test
    fun signaturesDefaultToCMajorCommonTime() {
        val signatures = Signatures(song(emptyList()))
        assertEquals(0, signatures.fifthsAtTick(100))
        assertEquals(0, signatures.fifthsAt(100))
        assertEquals(TimeSig(0, 4, 4), signatures.timeAt(100))
    }
}
