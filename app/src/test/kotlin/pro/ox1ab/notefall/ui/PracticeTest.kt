package pro.ox1ab.notefall.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.ox1ab.notefall.play.Role
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.practice.Mark
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Hands
import pro.ox1ab.notefall.song.Measure
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Tempo
import pro.ox1ab.notefall.song.TimeSig
import pro.ox1ab.notefall.song.Track

class PracticeTest {
    private fun note(pitch: Int, startMs: Long, lengthMs: Long, track: Int = 0) =
        Note(pitch, startMs * 1000, lengthMs * 1000, 90, track, startMs)

    /** 3/4 at 120 bpm: bars of 1.5 s. */
    private fun arrangement(vararg notes: Note, hands: Hands = Hands(right = 0, left = 1)) = Arrangement(
        Song(
            480, listOf(Track(0, "", 0), Track(1, "", 0)), notes.toList(), emptyList(),
            (0..1).map { Measure(it + 1, it * 1_500_000L, it * 1440L) },
            listOf(Tempo(0, 500_000)), listOf(TimeSig(0, 3, 4)), emptyList(), 3_000_000,
        ),
        hands,
    )

    private val both = arrangement(note(60, 0, 400), note(48, 0, 400, 1))

    @Test
    fun countInCountsTheBeatsLeft() {
        val song = both.song
        assertEquals(3, countInBeats(song, 0, -1_500_000))
        assertEquals(3, countInBeats(song, 0, -1_000_001))
        assertEquals(2, countInBeats(song, 0, -1_000_000))
        assertEquals(1, countInBeats(song, 1_500_000, 1_200_000))
        assertNull(countInBeats(song, 1_500_000, 1_500_000))
        assertNull(countInBeats(song, 0, 10))
    }

    @Test
    fun aHandWithoutNotesIsMutedAndTheOthersKeepTheirRole() {
        assertEquals(Roles(), rolesFor(both, Roles()))
        val rightOnly = arrangement(note(60, 0, 400), note(62, 500, 400, 0), note(40, 0, 400, 1), hands = Hands(0, null))
        assertEquals(Roles(Role.SELF, Role.MUTE, Role.PIANO), rolesFor(rightOnly, Roles()))
    }

    @Test
    fun marksHaveTheirColours() {
        assertNull(markColour(Mark.PENDING))
        assertEquals(0xFF2EE05A.toInt(), markColour(Mark.PERFECT)!!.argb())
        assertEquals(0xFFB6E02E.toInt(), markColour(Mark.GOOD)!!.argb())
        assertEquals(0xFFFF4D4D.toInt(), markColour(Mark.MISSED)!!.argb())
    }

    private fun androidx.compose.ui.graphics.Color.argb() = (value shr 32).toInt()
}
