package pro.ox1ab.notefall.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.ox1ab.notefall.song.Pedal
import pro.ox1ab.notefall.song.Smf

private const val SECOND = 1_000_000_000L

class RecorderTest {
    private var now = 100 * SECOND
    private val recorder = Recorder { now }

    /** A message [ms] after the recording started. */
    private fun at(ms: Long, status: Int, data1: Int, data2: Int) {
        now = 100 * SECOND + ms * 1_000_000
        recorder.onMessage(status, data1, data2, now)
    }

    private fun on(ms: Long, pitch: Int, velocity: Int = 70) = at(ms, 0x90, pitch, velocity)

    private fun off(ms: Long, pitch: Int) = at(ms, 0x80, pitch, 0)

    @Test
    fun firstNoteIsTimeZero() {
        recorder.start()
        on(3000, 60)
        off(3500, 60)
        on(4000, 62)
        off(4250, 62)
        val song = recorder.stop()!!
        assertEquals(listOf(0L, 1_000_000L), song.notes.map { it.startUs })
        assertEquals(listOf(0L, 960L), song.notes.map { it.startTick })
        assertEquals(1_250_000L, song.durationUs)
        assertEquals("Piano", song.tracks.single().name)
        assertEquals(480, song.ppq)
        assertEquals(500_000, song.tempos.single().usPerQuarter)
        assertEquals(0L, song.tempos.single().tick)
        assertTrue(song.measures.isNotEmpty())
        assertFalse(recorder.recording)
    }

    @Test
    fun keepsVelocityAndLength() {
        recorder.start()
        at(0, 0x93, 64, 101) // any channel
        at(5, 0x94, 60, 33)
        at(500, 0x83, 64, 0)
        at(750, 0x94, 60, 0) // velocity 0 is a release
        val notes = recorder.stop()!!.notes
        assertEquals(listOf(64, 60), notes.map { it.pitch })
        assertEquals(listOf(101, 33), notes.map { it.velocity })
        assertEquals(500_000L, notes[0].durationUs)
        assertEquals(745_000.0, notes[1].durationUs.toDouble(), 1100.0)
    }

    @Test
    fun oneKeyOnTwoChannelsIsOneNote() {
        recorder.start()
        at(0, 0x90, 60, 70)
        at(1, 0x91, 60, 50)
        at(500, 0x80, 60, 0)
        at(900, 0x81, 60, 0)
        val note = recorder.stop()!!.notes.single()
        assertEquals(70, note.velocity)
        assertEquals(500_000L, note.durationUs)
    }

    @Test
    fun recordsPedal() {
        recorder.start()
        at(100, 0xB0, 64, 127) // held before the first note
        on(1000, 60)
        at(1500, 0xB0, 64, 0)
        at(1600, 0xB1, 64, 10) // still up
        at(2000, 0xB0, 64, 64)
        off(2500, 60)
        at(3000, 0xB0, 64, 0)
        assertEquals(
            listOf(Pedal(0, true), Pedal(500_000, false), Pedal(1_000_000, true), Pedal(2_000_000, false)),
            recorder.stop()!!.pedals,
        )
    }

    @Test
    fun closesHeldNotesAtStop() {
        recorder.start()
        on(0, 60)
        at(10, 0xB0, 64, 127)
        now += 2 * SECOND - 10_000_000
        val song = recorder.stop()!!
        assertEquals(2_000_000L, song.notes.single().durationUs)
        assertEquals(Pedal(2_000_000, false), song.pedals.last())
    }

    @Test
    fun releaseAllEndsWhatIsDown() {
        recorder.start()
        on(0, 60)
        at(0, 0xB0, 64, 127)
        now += SECOND
        recorder.releaseAll()
        now += SECOND
        val song = recorder.stop()!!
        assertEquals(1_000_000L, song.notes.single().durationUs)
        assertEquals(Pedal(1_000_000, false), song.pedals.last())
    }

    @Test
    fun nothingPlayedGivesNull() {
        assertNull(recorder.stop())
        recorder.start()
        at(0, 0xB0, 64, 127)
        off(10, 60)
        assertNull(recorder.stop())
        on(20, 60) // not recording
        recorder.start()
        assertNull(recorder.stop())
    }

    @Test
    fun ignoresOtherControllers() {
        recorder.start()
        on(0, 60)
        at(10, 0xB0, 67, 127)
        at(20, 0xC0, 5, 0)
        at(30, 0xE0, 0, 64)
        off(500, 60)
        val song = recorder.stop()!!
        assertTrue(song.pedals.isEmpty())
        assertEquals(1, song.notes.size)
        assertEquals(0, song.tracks.single().program)
    }

    @Test
    fun awkwardTimingsStillMakeASongThatSurvivesWriting() {
        recorder.start()
        on(1000, 72)
        recorder.onMessage(0x90, 60, 70, now - 5_000_000) // stamped before the first note
        off(1000, 72) // no length
        on(1000, 72)
        off(1500, 72)
        off(1500, 60)
        val song = recorder.stop()!!
        assertEquals(listOf(60, 72, 72), song.notes.map { it.pitch })
        assertTrue(song.notes.all { it.startUs >= 0 && it.durationUs > 0 })
        assertEquals(song, Smf.read(Smf.write(song)))
    }

    @Test
    fun fullAfterThirtyMinutes() {
        recorder.start()
        on(0, 60)
        now += 30 * 60 * SECOND - 1
        assertFalse(recorder.full)
        now += 60 * SECOND
        assertTrue(recorder.full)
        recorder.onMessage(0x90, 62, 70, now)
        val song = recorder.stop()!!
        assertEquals(30 * 60 * 1_000_000L, song.durationUs)
        assertEquals(60, song.notes.single().pitch)
        assertFalse(recorder.full)
    }

    @Test
    fun fullAtFiftyThousandNotes() {
        recorder.start()
        for (i in 0 until 49_999) {
            on(i * 10L, 60)
            off(i * 10L + 5, 60)
        }
        assertFalse(recorder.full)
        on(600_000, 62)
        assertTrue(recorder.full)
        on(600_001, 64)
        assertEquals(50_000, recorder.stop()!!.notes.size)
    }
}
