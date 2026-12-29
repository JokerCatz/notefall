package pro.ox1ab.notefall.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Hands
import pro.ox1ab.notefall.song.Measure
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Track

class FallingTest {
    /** 100 px per second on a 400 px view: four seconds are on screen. */
    private val geometry = FallingGeometry(KeyboardLayout(880f, 100f), heightPx = 400f, pxPerSecond = 100f)

    private fun note(startUs: Long, durationUs: Long = 500_000, pitch: Int = 60, track: Int = 0) =
        Note(pitch, startUs, durationUs, 80, track, 0)

    private fun arrangement(vararg notes: Note) = arrangement(notes.toList())

    private fun arrangement(notes: List<Note>): Arrangement {
        val sorted = notes.sortedBy { it.startUs }
        val song = Song(
            ppq = 480,
            tracks = listOf(Track(0, "rh", 0), Track(1, "lh", 0)),
            notes = sorted,
            pedals = emptyList(),
            measures = listOf(Measure(1, 0, 0)),
            tempos = emptyList(),
            timeSigs = emptyList(),
            keySigs = emptyList(),
            durationUs = sorted.maxOfOrNull { it.startUs + it.durationUs } ?: 0,
        )
        return Arrangement(song, Hands(right = 0, left = 1))
    }

    @Test
    fun noteStartingNowTouchesTheBottom() {
        assertEquals(400f, geometry.bottom(note(2_000_000), 2_000_000), 0f)
    }

    @Test
    fun oneSecondAheadIsPxPerSecondHigher() {
        assertEquals(300f, geometry.bottom(note(3_000_000), 2_000_000), 0.001f)
        // During a count-in the position is below zero.
        assertEquals(300f, geometry.bottom(note(0), -1_000_000), 0.001f)
    }

    @Test
    fun topIsAboveBottomByDuration() {
        val note = note(3_000_000, durationUs = 1_500_000)
        assertEquals(150f, geometry.bottom(note, 2_000_000) - geometry.top(note, 2_000_000), 0.001f)
    }

    @Test
    fun visibleExcludesFarFutureAndLongPast() {
        val arr = arrangement(note(0), note(10_000_000), note(20_000_000))
        assertEquals(1..1, geometry.visible(arr, 9_000_000))
        assertTrue(geometry.visible(arr, 30_000_000).isEmpty())
        assertEquals(0..0, geometry.visible(arr, -2_000_000))
    }

    @Test
    fun visibleIncludesALongNoteStillSounding() {
        val arr = arrangement(note(0, durationUs = 60_000_000), note(1_000_000), note(100_000_000))
        val range = geometry.visible(arr, 50_000_000)
        assertTrue(0 in range)
        assertFalse(2 in range)
    }

    @Test
    fun visibleFollowsTheArrangementGiven() {
        geometry.visible(arrangement(note(0)), 0)
        val long = arrangement(note(0, durationUs = 60_000_000), note(100_000_000))
        assertTrue(0 in geometry.visible(long, 50_000_000))
    }

    @Test
    fun longestNoteIsLookedForOncePerArrangement() {
        val longest = LongestNote()
        val arr = arrangement(note(0, durationUs = 60_000_000), note(100_000_000))
        assertEquals(60_000_000L, longest.of(arr))
        assertEquals(500_000L, longest.of(arrangement(note(0))))
    }

    @Test
    fun visibleIsFastOnTwentyThousandNotes() {
        val arr = arrangement(List(20_000) { note(it * 100_000L, pitch = 21 + it % 88) })
        geometry.visible(arr, 0) // the longest note is looked for once
        var largest = 0
        val before = System.nanoTime()
        repeat(1_000) {
            val range = geometry.visible(arr, it * 2_000_000L)
            largest = maxOf(largest, range.last - range.first + 1)
        }
        val millis = (System.nanoTime() - before) / 1_000_000
        assertTrue("$millis ms", millis < 200)
        // Four seconds ahead and one note length back, at ten notes a second.
        assertTrue("$largest notes", largest in 1..50)
    }
}
