package pro.ox1ab.notefall.ui

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.ox1ab.notefall.play.Role
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Hands
import pro.ox1ab.notefall.song.Measure
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Tempo
import pro.ox1ab.notefall.song.TimeSig
import pro.ox1ab.notefall.song.Track

class AutoPlayerTest {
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

    /** Polls every 10 ms from [fromUs] to [toUs], keeping when each key went down or up. */
    private fun AutoPlayer.run(fromUs: Long, toUs: Long): List<Triple<Long, Int, Boolean>> =
        (fromUs..toUs step 10_000).flatMap { at -> poll(at).map { Triple(at, it.first, it.second) } }

    private val self = arrangement(note(60, 500, 500), note(60, 1000, 500), note(48, 500, 1000, 1))

    @Test
    fun autoPlayPressesTheSelfNotesNearTheirTimes() {
        val presses = AutoPlayer(self, Roles(), speed = 1.0, Random(1)).run(0, 2_000_000)
        val downs = presses.filter { it.third }
        assertEquals(listOf(48, 60, 60), downs.map { it.second }.sorted())
        for ((at, pitch) in downs.map { it.first to it.second }) {
            val start = if (pitch == 60 && at > 750_000) 1_000_000L else 500_000L
            assertTrue("$pitch at $at", at in start - 40_000..start + 50_000)
        }
        // Released before the same key is struck again.
        assertEquals(listOf(true, false, true, false), presses.filter { it.second == 60 }.map { it.third })
    }

    @Test
    fun autoPlayLeavesOtherPartsAlone() {
        val presses = AutoPlayer(self, Roles(left = Role.PIANO), 1.0, Random(1)).run(0, 2_000_000)
        assertEquals(setOf(60), presses.map { it.second }.toSet())
    }

    @Test
    fun autoPlayPressesWhenTimeStandsAtANote() {
        val player = AutoPlayer(self, Roles(), 1.0, Random(1))
        player.run(0, 440_000)
        val frozen = (1..3).flatMap { player.poll(500_000) }
        assertEquals(setOf(48 to true, 60 to true), frozen.toSet())
    }

    @Test
    fun autoPlayReleasesOnAJumpBackAndPlaysAgain() {
        val player = AutoPlayer(self, Roles(), 1.0, Random(1))
        player.run(0, 700_000)
        assertEquals(setOf(48 to false, 60 to false), player.poll(0).toSet())
        assertEquals(3, player.run(10_000, 2_000_000).count { it.third })
    }

    @Test
    fun autoPlaySkipsWhatAJumpForwardPassed() {
        val player = AutoPlayer(self, Roles(), 1.0, Random(1))
        player.poll(0)
        assertEquals(emptyList<Pair<Int, Boolean>>(), player.poll(1_900_000))
    }

    @Test
    fun autoPlayKeepsToTheNotesOfThePass() {
        // A pass from 600 ms that wraps at 1000 ms: neither the note before nor the one at the end.
        val player = AutoPlayer(self, Roles(), 1.0, Random(1))
        val presses = (0L..1_200_000L step 10_000).flatMap { player.poll(it, 600_000L until 1_000_000L) }
        assertEquals(emptyList<Pair<Int, Boolean>>(), presses)
    }

    @Test
    fun autoPlayReleaseAllLiftsTheKeys() {
        val player = AutoPlayer(self, Roles(), 1.0, Random(1))
        player.run(0, 700_000)
        assertEquals(setOf(48 to false, 60 to false), player.releaseAll().toSet())
        assertEquals(emptyList<Pair<Int, Boolean>>(), player.releaseAll())
    }
}
