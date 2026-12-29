package pro.ox1ab.notefall.ui

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Test

private const val SECOND = 1_000_000_000L

class RisingNotesTest {
    private val notes = RisingNotes()
    private val out = ArrayList<RisingBar>()

    private fun at(seconds: Long): List<RisingBar> {
        notes.read(seconds * SECOND, out)
        return out.toList()
    }

    @Test
    fun aHeldNoteStaysOpenAndAReleasedOneEnds() {
        notes.press(60, mine = false, atNs = SECOND)
        notes.press(60, mine = false, atNs = SECOND + 1) // the second channel of one press
        assertEquals(listOf(RisingBar(60, false, SECOND, null)), at(2))
        notes.release(60, mine = false, atNs = 3 * SECOND)
        notes.release(60, mine = false, atNs = 4 * SECOND)
        assertEquals(listOf(RisingBar(60, false, SECOND, 3 * SECOND)), at(4))
    }

    @Test
    fun barsOlderThanSixSecondsAreDropped() {
        notes.press(60, mine = false, atNs = 0)
        notes.press(62, mine = true, atNs = 0)
        notes.release(62, mine = true, atNs = SECOND)
        assertEquals(2, at(7).size)
        assertEquals(listOf(60), at(8).map { it.pitch }) // the held one stays
    }

    @Test
    fun theSameKeyTouchedAndPlayedIsTwoBars() {
        notes.press(60, mine = false, atNs = 0)
        notes.press(60, mine = true, atNs = 0)
        notes.release(60, mine = true, atNs = SECOND)
        assertEquals(listOf(null, SECOND), at(1).map { it.endNs })
        notes.releaseAll(2 * SECOND)
        assertEquals(listOf(2 * SECOND, SECOND), at(2).map { it.endNs })
    }

    @Test
    fun theNumberOfBarsIsBounded() {
        for (i in 0 until 5000) {
            notes.press(60, mine = false, atNs = i.toLong())
            notes.release(60, mine = false, atNs = i.toLong())
        }
        assertEquals(1000, at(1).size)
    }

    @Test
    fun thereIsSomethingToDrawUntilTheLastBarIsForgotten() {
        assertFalse(notes.hasBars)
        notes.press(60, mine = false, atNs = 0)
        notes.release(60, mine = false, atNs = SECOND)
        assertTrue(notes.hasBars)
        at(8)
        assertFalse(notes.hasBars)
    }
}
