package pro.ox1ab.notefall.song

import org.junit.Assert.assertEquals
import org.junit.Test

class HandsTest {
    private class TestTrack(val name: String, val program: Int, val notes: List<Pair<Long, Int>>)

    /** Each part is a track; its notes are (start in ms, pitch), 400 ms long. */
    private fun song(vararg parts: TestTrack): Song {
        val tracks = parts.mapIndexed { i, p -> Track(i, p.name, p.program) }
        val notes = parts.flatMapIndexed { i, p ->
            p.notes.map { (ms, pitch) -> Note(pitch, ms * 1000, 400_000, 90, i, ms) }
        }.sortedWith(compareBy<Note> { it.startUs }.thenBy { it.pitch })
        return Song(
            480, tracks, notes, emptyList(), listOf(Measure(1, 0, 0)), emptyList(), emptyList(), emptyList(),
            notes.maxOfOrNull { it.startUs + it.durationUs } ?: 0,
        )
    }

    private fun part(name: String, vararg pitches: Int, program: Int = 0) =
        TestTrack(name, program, pitches.mapIndexed { i, pitch -> i * 500L to pitch })

    @Test
    fun namedTracksWin() {
        // The names say the opposite of the registers.
        val song = song(part("Flute", 90, 91, program = 73), part("LH", 72, 74), part("RH", 40, 41))
        assertEquals(Hands(right = 2, left = 1), inferHands(song))
    }

    @Test
    fun onlyRhLeavesLeftEmpty() {
        val song = song(part("Strings", 40, 43, program = 48), part("RH", 72, 74))
        assertEquals(Hands(right = 1, left = null), inferHands(song))
    }

    @Test
    fun twoPianoTracksHigherIsRight() {
        assertEquals(Hands(right = 1, left = 0), inferHands(song(part("", 40, 43), part("", 72, 74))))
        assertEquals(Hands(right = 0, left = 1), inferHands(song(part("", 72, 74), part("", 40, 43))))
    }

    @Test
    fun ensembleWithoutPianoPicksMelodyAndBass() {
        val chords = TestTrack(
            "Strings", 48,
            listOf(0L, 500L, 1000L, 1500L).flatMap { ms -> listOf(ms to 60, ms to 64, ms to 67) },
        )
        val song = song(chords, part("Bass Guitar", 36, 43, 41, 36, program = 33), part("Flute", 76, 79, 77, 76, program = 73))
        assertEquals(Hands(right = 2, left = 1), inferHands(song))
    }

    @Test
    fun singleTrackSplitsAtMiddleC() {
        val song = song(part("Piano", 59, 60, 72, 48))
        val arrangement = Arrangement(song, inferHands(song))
        assertEquals(listOf(Part.LEFT, Part.RIGHT, Part.RIGHT, Part.LEFT), arrangement.parts)
    }

    @Test
    fun thirdTrackIsBacking() {
        val song = song(part("RH", 72), part("LH", 48), part("Strings", 64, program = 48))
        val arrangement = Arrangement(song, inferHands(song))
        val partByPitch = song.notes.indices.associate { song.notes[it].pitch to arrangement.parts[it] }
        assertEquals(mapOf(72 to Part.RIGHT, 48 to Part.LEFT, 64 to Part.BACKING), partByPitch)
    }

    @Test
    fun firstIndexAtOrAfter() {
        val song = song(part("", 60, 62, 64))
        val arrangement = Arrangement(song, inferHands(song))
        assertEquals(0, arrangement.firstIndexAtOrAfter(-1))
        assertEquals(0, arrangement.firstIndexAtOrAfter(0))
        assertEquals(1, arrangement.firstIndexAtOrAfter(1))
        assertEquals(1, arrangement.firstIndexAtOrAfter(500_000))
        assertEquals(2, arrangement.firstIndexAtOrAfter(500_001))
        assertEquals(3, arrangement.firstIndexAtOrAfter(1_000_001))
    }

    @Test
    fun choosingAHandMovesThePreviousHolderToBacking() {
        assertEquals(Hands(2, 1), assignHand(Hands(0, 1), 2, Part.RIGHT))
        assertEquals(Hands(0, 2), assignHand(Hands(0, 1), 2, Part.LEFT))
    }

    @Test
    fun aTrackHoldsOneHandOnly() {
        assertEquals(Hands(null, 0), assignHand(Hands(0, 1), 0, Part.LEFT))
        assertEquals(Hands(1, null), assignHand(Hands(0, 1), 1, Part.RIGHT))
    }

    @Test
    fun choosingBackingFreesTheHand() {
        assertEquals(Hands(null, 1), assignHand(Hands(0, 1), 0, Part.BACKING))
        assertEquals(Hands(0, null), assignHand(Hands(0, 1), 1, Part.BACKING))
        assertEquals(Hands(0, 1), assignHand(Hands(0, 1), 2, Part.BACKING))
    }
}
