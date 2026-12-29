package pro.ox1ab.notefall.play

import org.junit.Assert.assertEquals
import org.junit.Test
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Hands
import pro.ox1ab.notefall.song.Measure
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Part
import pro.ox1ab.notefall.song.Pedal
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Track

class EventsTest {
    private val pianoRight = Roles(right = Role.PIANO)

    /** Track 0 is the right hand, 1 the left, 2 the backing. */
    private fun note(pitch: Int, startMs: Long, endMs: Long, track: Int = 0, velocity: Int = 90) =
        Note(pitch, startMs * 1000, (endMs - startMs) * 1000, velocity, track, startMs)

    private fun arrangement(vararg notes: Note, pedals: List<Pedal> = emptyList()): Arrangement {
        val sorted = notes.sortedWith(compareBy<Note> { it.startUs }.thenBy { it.pitch })
        val song = Song(
            480, (0..2).map { Track(it, "", 0) }, sorted, pedals, listOf(Measure(1, 0, 0)),
            emptyList(), emptyList(), emptyList(), sorted.maxOfOrNull { it.startUs + it.durationUs } ?: 0,
        )
        return Arrangement(song, Hands(right = 0, left = 1))
    }

    private fun on(ms: Long, pitch: Int, velocity: Int = 90) = MidiEvent(ms * 1000, 0x90, pitch, velocity)

    private fun off(ms: Long, pitch: Int) = MidiEvent(ms * 1000, 0x80, pitch, 0)

    private fun pedal(ms: Long, down: Boolean) = MidiEvent(ms * 1000, 0xB0, 64, if (down) 127 else 0)

    // A third track keeps the arrangement from splitting a single track at middle C.
    private fun threeParts(pedals: List<Pedal> = emptyList()) = arrangement(
        note(72, 0, 100, track = 0),
        note(48, 200, 300, track = 1),
        note(64, 400, 500, track = 2),
        pedals = pedals,
    )

    @Test
    fun defaultRoles() {
        val roles = Roles()
        assertEquals(Role.SELF, roles.of(Part.RIGHT))
        assertEquals(Role.SELF, roles.of(Part.LEFT))
        assertEquals(Role.PIANO, roles.of(Part.BACKING))
    }

    @Test
    fun onlyPianoPartsSound() {
        val roles = Roles(right = Role.SELF, left = Role.PIANO, backing = Role.MUTE)
        assertEquals(listOf(on(200, 48), off(300, 48)), pianoEvents(threeParts(), roles))
    }

    @Test
    fun allSelfGivesNothing() {
        val arr = threeParts(listOf(Pedal(0, true), Pedal(400_000, false)))
        assertEquals(emptyList<MidiEvent>(), pianoEvents(arr, Roles(Role.SELF, Role.SELF, Role.SELF)))
    }

    @Test
    fun pedalOnlyWhenAHandIsPiano() {
        val arr = threeParts(listOf(Pedal(50_000, true), Pedal(450_000, false)))
        assertEquals(listOf(on(400, 64), off(500, 64)), pianoEvents(arr, Roles()))
        for (roles in listOf(Roles(right = Role.PIANO, backing = Role.MUTE), Roles(left = Role.PIANO, backing = Role.MUTE))) {
            val pedals = pianoEvents(arr, roles).filter { it.status == 0xB0 }
            assertEquals(listOf(pedal(50, true), pedal(450, false)), pedals)
        }
    }

    @Test
    fun overlappingSamePitch() {
        val arr = arrangement(note(60, 0, 1000), note(60, 500, 2000))
        assertEquals(listOf(on(0, 60), off(500, 60), on(500, 60), off(2000, 60)), pianoEvents(arr, pianoRight))
    }

    @Test
    fun secondNoteEndingInsideTheFirst() {
        val arr = arrangement(note(60, 0, 2000), note(60, 500, 1000))
        assertEquals(listOf(on(0, 60), off(500, 60), on(500, 60), off(2000, 60)), pianoEvents(arr, pianoRight))
    }

    @Test
    fun threeOverlappingSamePitch() {
        val arr = arrangement(note(60, 0, 3000), note(60, 500, 1000), note(60, 1500, 2000))
        assertEquals(
            listOf(on(0, 60), off(500, 60), on(500, 60), off(1500, 60), on(1500, 60), off(3000, 60)),
            pianoEvents(arr, pianoRight),
        )
    }

    @Test
    fun sameStartSamePitchStrikesOnce() {
        val arr = arrangement(note(60, 0, 500, velocity = 40), note(60, 0, 1000, velocity = 80))
        assertEquals(listOf(on(0, 60, 80), off(1000, 60)), pianoEvents(arr, pianoRight))
    }

    @Test
    fun zeroLengthNoteIsOnThenOff() {
        val arr = arrangement(note(60, 100, 100))
        assertEquals(listOf(on(100, 60), off(100, 60)), pianoEvents(arr, pianoRight))
    }

    @Test
    fun velocityIsAtLeastOne() {
        val arr = arrangement(note(60, 0, 100, velocity = 0))
        assertEquals(listOf(on(0, 60, 1), off(100, 60)), pianoEvents(arr, pianoRight))
    }

    @Test
    fun dropsOutOfRangePitch() {
        val arr = arrangement(note(20, 0, 100), note(21, 0, 100), note(108, 0, 100), note(109, 0, 100))
        // One track splits at middle C, so both hands play.
        val events = pianoEvents(arr, Roles(right = Role.PIANO, left = Role.PIANO))
        assertEquals(listOf(on(0, 21), on(0, 108), off(100, 21), off(100, 108)), events)
    }

    @Test
    fun offBeforeOnAtSameTime() {
        // The pitch that ends is higher than the one that starts, so pitch order alone would not do.
        val arr = arrangement(note(72, 0, 500), note(60, 500, 1000, track = 1), pedals = listOf(Pedal(500_000, true)))
        assertEquals(
            listOf(on(0, 72), off(500, 72), pedal(500, true), on(500, 60), off(1000, 60)),
            pianoEvents(arr, Roles(right = Role.PIANO, left = Role.PIANO)),
        )
    }
}
