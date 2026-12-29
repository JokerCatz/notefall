package pro.ox1ab.notefall.practice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.ox1ab.notefall.play.Role
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Hands
import pro.ox1ab.notefall.song.Measure
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Track

class JudgeTest {
    private fun note(pitch: Int, startMs: Long, lengthMs: Long = 500, track: Int = 0) =
        Note(pitch, startMs * 1000, lengthMs * 1000, 90, track, startMs)

    /** Track 0 is the right hand, track 1 the left. */
    private fun arrangement(vararg notes: Note) = Arrangement(
        Song(
            480, listOf(Track(0, "", 0), Track(1, "", 0)), notes.sortedWith(compareBy({ it.startUs }, { it.pitch })),
            emptyList(), listOf(Measure(1, 0, 0)), emptyList(), emptyList(), emptyList(), 10_000_000,
        ),
        Hands(right = 0, left = 1),
    )

    private fun judge(vararg notes: Note, roles: Roles = Roles(), from: Long = 0, to: Long = 10_000_001) =
        Judge(arrangement(*notes), roles, from, to)

    @Test
    fun perfectWithin50ms() {
        val judge = judge(note(60, 1000), note(62, 2000))
        assertEquals(Hit.PERFECT, judge.keyDown(60, 950_000, 1.0))
        assertEquals(Hit.PERFECT, judge.keyDown(62, 2_050_000, 1.0))
        assertEquals(Mark.PERFECT, judge.mark(0))
        assertEquals(2, judge.stats.perfect)
    }

    @Test
    fun goodWithin300ms() {
        val judge = judge(note(60, 1000), note(62, 2000), note(64, 3000))
        assertEquals(Hit.GOOD, judge.keyDown(60, 700_000, 1.0))
        assertEquals(Hit.GOOD, judge.keyDown(62, 2_300_000, 1.0))
        assertEquals(Hit.WRONG, judge.keyDown(64, 2_699_999, 1.0))
        assertEquals(Mark.GOOD, judge.mark(1))
        assertEquals(Mark.PENDING, judge.mark(2))
    }

    @Test
    fun windowsScaleWithSpeed() {
        val judge = judge(note(60, 1000), note(62, 2000), note(64, 3000))
        assertEquals(Hit.GOOD, judge.keyDown(60, 900_000, 0.5))
        assertEquals(Hit.WRONG, judge.keyDown(62, 1_800_000, 0.5))
        assertEquals(Hit.PERFECT, judge.keyDown(64, 2_900_000, 2.0))
    }

    @Test
    fun theEarliestOfTwoNotesInTheWindowIsMatched() {
        val judge = judge(note(60, 1000, 100), note(60, 1200, 100))
        assertEquals(Hit.GOOD, judge.keyDown(60, 1_190_000, 1.0))
        assertEquals(Mark.GOOD, judge.mark(0))
        assertEquals(Mark.PENDING, judge.mark(1))
    }

    @Test
    fun wrongPitchCountsButDoesNotBlock() {
        val judge = judge(note(60, 1000))
        assertEquals(Hit.WRONG, judge.keyDown(61, 1_000_000, 1.0))
        assertEquals(1, judge.stats.wrong)
        assertEquals(1_000_000L, judge.waitLimit())
        assertEquals(Hit.PERFECT, judge.keyDown(60, 1_000_000, 1.0))
        assertNull(judge.waitLimit())
    }

    @Test
    fun missedAfterTheWindow() {
        val judge = judge(note(60, 1000))
        judge.advance(1_150_000, 0.5)
        assertEquals(Mark.PENDING, judge.mark(0))
        judge.advance(1_150_001, 0.5)
        assertEquals(Mark.MISSED, judge.mark(0))
        assertEquals(1, judge.stats.missed)
        assertNull(judge.waitLimit())
        assertEquals(Hit.WRONG, judge.keyDown(60, 1_150_001, 0.5))
    }

    @Test
    fun chordNeedsEveryNote() {
        val judge = judge(note(60, 1000), note(64, 1000), note(65, 2000))
        judge.keyDown(64, 1_000_000, 1.0)
        assertEquals(1_000_000L, judge.waitLimit())
        judge.keyDown(60, 1_000_000, 1.0)
        assertEquals(2_000_000L, judge.waitLimit())
    }

    @Test
    fun bothHandsOnOneKeyAreOnePress() {
        val judge = judge(note(60, 1000), note(60, 1000, track = 1))
        judge.keyDown(60, 1_000_000, 1.0)
        assertNull(judge.waitLimit())
        assertEquals(Mark.PERFECT, judge.mark(0))
        assertEquals(Mark.PERFECT, judge.mark(1))
        assertEquals(1, judge.stats.perfect)
    }

    @Test
    fun heldKeyDoesNotCountForTheNextNote() {
        val judge = judge(note(60, 1000), note(60, 2000))
        judge.keyDown(60, 1_000_000, 1.0) // and stays down
        judge.advance(2_400_000, 1.0)
        assertEquals(Mark.MISSED, judge.mark(1))
    }

    @Test
    fun pianoAndMutedNotesNeverWait() {
        for (role in listOf(Role.PIANO, Role.MUTE)) {
            val judge = judge(note(60, 1000), note(48, 2000, track = 1), roles = Roles(right = role))
            assertEquals(2_000_000L, judge.waitLimit())
            judge.advance(1_900_000, 1.0)
            assertEquals(0, judge.stats.missed)
            assertEquals(Mark.PENDING, judge.mark(0))
        }
    }

    @Test
    fun notesOutsideTheRangeAreIgnored() {
        val judge = judge(note(60, 1000), note(62, 2000), note(64, 3000), from = 2_000_000, to = 3_000_000)
        assertEquals(2_000_000L, judge.waitLimit())
        judge.advance(9_000_000, 1.0)
        assertEquals(1, judge.stats.missed)
        assertNull(judge.waitLimit())
        assertEquals(Mark.PENDING, judge.mark(0))
        assertEquals(Mark.PENDING, judge.mark(2))
        assertEquals(Mark.PENDING, judge.mark(99))
    }

    @Test
    fun notesThePianoHasNoKeyForNeverWait() {
        assertNull(judge(note(20, 1000), note(109, 2000)).waitLimit())
    }

    @Test
    fun heldTimeIsCappedAtNoteLength() {
        val judge = judge(note(60, 1000, 500), note(62, 3000, 500))
        judge.keyDown(60, 1_000_000, 1.0)
        judge.keyUp(60, 1_200_000)
        assertEquals(200_000L, judge.stats.heldUs)
        judge.keyUp(60, 1_400_000) // released already
        judge.keyDown(62, 3_000_000, 1.0)
        judge.keyUp(62, 9_000_000)
        assertEquals(700_000L, judge.stats.heldUs)
    }

    @Test
    fun finishMissesWhatIsLeftAndReleasesKeys() {
        val judge = judge(note(60, 1000, 500), note(62, 1900))
        judge.keyDown(60, 1_000_000, 1.0)
        judge.finish(1_300_000)
        assertEquals(Stats(perfect = 1, good = 0, missed = 1, wrong = 0, heldUs = 300_000), judge.stats)
    }

    @Test
    fun scoreAndAccuracy() {
        val stats = Stats(perfect = 3, good = 2, missed = 1, wrong = 2, heldUs = 1_250_000)
        assertEquals(300 + 100 - 50 + 12, stats.score)
        assertEquals(5.0 / 8, stats.accuracy, 1e-9)
        assertEquals(1.0, Stats(0, 0, 0, 0, 0).accuracy, 0.0)
    }

    @Test
    fun resetStartsOverWithinTheNewRange() {
        val judge = judge(note(60, 1000), note(62, 2000), note(64, 3000))
        judge.keyDown(60, 1_000_000, 1.0)
        judge.keyDown(70, 1_000_000, 1.0)
        judge.reset(2_000_000, 3_000_000)
        assertEquals(Stats(0, 0, 0, 0, 0), judge.stats)
        assertEquals(Mark.PENDING, judge.mark(0))
        assertEquals(2_000_000L, judge.waitLimit())
        judge.keyUp(60, 2_000_000) // not down in this pass
        judge.finish(3_000_000)
        assertEquals(1, judge.stats.missed)
        judge.reset(0, 10_000_000)
        assertEquals(1_000_000L, judge.waitLimit())
    }

    @Test
    fun newPassesAreCheap() {
        val notes = Array(20_000) { note(21 + it % 88, it * 10L, 5) }
        val judge = judge(*notes, to = 300_000_000)
        val started = System.nanoTime()
        repeat(200) { judge.reset(it * 1000L, 300_000_000) }
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("$ms ms", ms < 500)
        assertEquals(200_000L, judge.waitLimit())
    }

    @Test
    fun noSelfNotesMeansNoLimit() {
        assertNull(judge(note(60, 1000), roles = Roles(right = Role.PIANO)).waitLimit())
        assertNull(judge().waitLimit())
    }

    @Test
    fun theNotesJustMissedAreReturnedOnce() {
        val judge = judge(note(60, 1000), note(62, 1000), note(64, 2000))
        assertEquals(emptyList<Int>(), judge.advance(1_300_000, 1.0))
        assertEquals(listOf(60, 62), judge.advance(1_300_001, 1.0))
        assertEquals(emptyList<Int>(), judge.advance(1_300_002, 1.0))
        assertEquals(listOf(64), judge.finish(2_100_000))
        assertEquals(emptyList<Int>(), judge.finish(2_100_000))
    }

}
