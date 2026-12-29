package pro.ox1ab.notefall.song

import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test

class SmfTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private fun varLen(n: Long): ByteArray {
        var v = n
        val out = mutableListOf((v and 0x7F).toInt())
        while (v > 0x7F) {
            v = v shr 7
            out.add(0, (v and 0x7F).toInt() or 0x80)
        }
        return bytes(*out.toIntArray())
    }

    /** One event: a delta time followed by the raw event bytes. */
    private fun ev(delta: Long, vararg v: Int) = varLen(delta) + bytes(*v)

    private fun track(vararg events: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        events.forEach { out.write(it) }
        out.write(ev(0, 0xFF, 0x2F, 0x00))
        return out.toByteArray()
    }

    private fun int32(n: Int) = bytes(n ushr 24, n ushr 16, n ushr 8, n)

    private fun header(format: Int, count: Int, division: Int) =
        "MThd".toByteArray() + int32(6) + bytes(0, format, count shr 8, count, division shr 8, division)

    private fun smf(format: Int, ppq: Int, vararg tracks: ByteArray): ByteArray {
        var out = header(format, tracks.size, ppq)
        for (t in tracks) out = out + "MTrk".toByteArray() + int32(t.size) + t
        return out
    }

    private fun on(delta: Long, pitch: Int, velocity: Int = 90, channel: Int = 0) =
        ev(delta, 0x90 or channel, pitch, velocity)

    private fun off(delta: Long, pitch: Int, channel: Int = 0) = ev(delta, 0x80 or channel, pitch, 64)

    private fun pedal(delta: Long, value: Int, channel: Int = 0) = ev(delta, 0xB0 or channel, 64, value)

    private fun tempo(delta: Long, us: Int) = ev(delta, 0xFF, 0x51, 3, us shr 16, us shr 8, us)

    @Test
    fun readsNotesWithMicrosecondTimes() {
        val song = Smf.read(smf(0, 480, track(on(480, 60, 77), off(240, 60))))
        assertEquals(listOf(Note(60, 500_000, 250_000, 77, 0, 480)), song.notes)
        assertEquals(750_000L, song.durationUs)
        assertEquals(480, song.ppq)
        assertEquals(listOf(Tempo(0, 500_000)), song.tempos)
        assertEquals(listOf(TimeSig(0, 4, 4)), song.timeSigs)
        assertEquals(listOf(KeySig(0, 0, false)), song.keySigs)
    }

    @Test
    fun tempoChangeMidSong() {
        val song = Smf.read(
            smf(
                1, 480,
                track(tempo(960, 1_000_000)),
                track(on(480, 60), off(960, 60), on(0, 62), off(480, 62)),
            ),
        )
        assertEquals(500_000L, song.notes[0].startUs)
        assertEquals(1_500_000L, song.notes[0].durationUs) // 0.5 s before the change, 1 s after
        assertEquals(2_000_000L, song.notes[1].startUs)
        assertEquals(1_000_000L, song.notes[1].durationUs)
        assertEquals(listOf(Tempo(0, 500_000), Tempo(960, 1_000_000)), song.tempos)
    }

    @Test
    fun runningStatus() {
        val song = Smf.read(smf(0, 480, track(on(0, 60), ev(0, 64, 80), ev(480, 60, 0), ev(0, 64, 0))))
        assertEquals(listOf(60, 64), song.notes.map { it.pitch })
        assertEquals(listOf(500_000L, 500_000L), song.notes.map { it.durationUs })
    }

    @Test
    fun velocityZeroIsOff() {
        val song = Smf.read(smf(0, 480, track(on(0, 60), on(480, 60, 0))))
        assertEquals(listOf(Note(60, 0, 500_000, 90, 0, 0)), song.notes)
    }

    @Test
    fun format0SplitsByChannel() {
        val song = Smf.read(
            smf(
                0, 480,
                track(
                    ev(0, 0xC3, 33),
                    on(0, 60, channel = 0),
                    on(0, 40, channel = 3),
                    off(480, 60, channel = 0),
                    off(0, 40, channel = 3),
                ),
            ),
        )
        assertEquals(listOf(Track(0, "", 0), Track(1, "", 33)), song.tracks)
        assertEquals(listOf(40 to 1, 60 to 0), song.notes.map { it.pitch to it.track })
    }

    @Test
    fun dropsChannel10() {
        val song = Smf.read(
            smf(
                1, 480,
                track(ev(0, 0xFF, 0x03, 4, 'D'.code, 'r'.code, 'u'.code, 'm'.code), on(0, 36, channel = 9), off(960, 36, channel = 9)),
                track(on(0, 60), off(480, 60)),
            ),
        )
        assertEquals(listOf(Track(0, "", 0)), song.tracks)
        assertEquals(listOf(60 to 0), song.notes.map { it.pitch to it.track })
        assertEquals(500_000L, song.durationUs)
    }

    @Test
    fun conductorTrackIsNotListed() {
        val song = Smf.read(
            smf(
                1, 480,
                track(ev(0, 0xFF, 0x03, 1, 'C'.code), tempo(0, 600_000), ev(0, 0xFF, 0x59, 2, 2, 0)),
                track(),
                track(ev(0, 0xFF, 0x58, 4, 3, 2, 24, 8), ev(0, 0xFF, 0x03, 1, 'P'.code), on(0, 60), off(480, 60)),
            ),
        )
        assertEquals(listOf(Track(0, "P", 0)), song.tracks)
        assertEquals(0, song.notes.single().track)
        assertEquals(listOf(Tempo(0, 600_000)), song.tempos)
        assertEquals(listOf(TimeSig(0, 3, 4)), song.timeSigs)
        assertEquals(listOf(KeySig(0, 2, false)), song.keySigs)
    }

    @Test
    fun mergesPedals() {
        val song = Smf.read(
            smf(
                1, 480,
                track(pedal(0, 127), pedal(960, 0)),
                track(pedal(480, 64), pedal(960, 63), pedal(0, 100)),
            ),
        )
        assertEquals(
            listOf(Pedal(0, true), Pedal(1_000_000, false), Pedal(1_500_000, true)),
            song.pedals,
        )
    }

    @Test
    fun measuresFollowTimeSignature() {
        val song = Smf.read(
            smf(
                0, 480,
                track(
                    ev(0, 0xFF, 0x58, 4, 3, 2, 24, 8),
                    on(0, 60),
                    ev(2880, 0xFF, 0x58, 4, 2, 3, 24, 8), // 2/8 from measure 3
                    off(960, 60),
                ),
            ),
        )
        assertEquals(listOf(TimeSig(0, 3, 4), TimeSig(2880, 2, 8)), song.timeSigs)
        assertEquals(listOf(0L, 1440, 2880, 3360), song.measures.map { it.startTick })
        assertEquals(listOf(1, 2, 3, 4), song.measures.map { it.number })
        assertEquals(1_500_000L, song.measures[1].startUs)
    }

    @Test
    fun readsKeySignature() {
        val song = Smf.read(smf(0, 480, track(ev(0, 0xFF, 0x59, 2, 0xFE, 0x00), ev(480, 0xFF, 0x59, 2, 3, 1))))
        assertEquals(listOf(KeySig(0, -2, false), KeySig(480, 3, true)), song.keySigs)
    }

    @Test
    fun closesHangingNote() {
        val song = Smf.read(smf(0, 480, track(on(0, 60), ev(960, 0xFF, 0x01, 0))))
        assertEquals(listOf(Note(60, 0, 1_000_000, 90, 0, 0)), song.notes)
    }

    @Test
    fun rejectsGarbage() {
        val good = smf(0, 480, track(on(0, 60), off(480, 60)))
        val bad = mapOf(
            "SMPTE division" to smf(0, 0xE728, track()),
            "missing MThd" to "RIFF".toByteArray() + good.copyOfRange(4, good.size),
            "truncated chunk" to good.copyOfRange(0, good.size - 3),
            "empty file" to ByteArray(0),
            "data byte without status" to smf(0, 480, bytes(0, 60, 90)),
            "event cut off by the chunk end" to smf(0, 480, bytes(0, 0x90, 60)),
            "endless measures" to smf(0, 1, track(on(0, 60), off(0x0FFFFFFF, 60))),
        )
        for ((name, data) in bad) {
            assertThrows(name, SmfException::class.java) { Smf.read(data) }
        }
    }

    @Test
    fun emptySongHasOneMeasure() {
        val song = Smf.read(smf(1, 480, track()))
        assertEquals(0L, song.durationUs)
        assertTrue(song.notes.isEmpty())
        assertEquals(listOf(Measure(1, 0, 0)), song.measures)
    }

    @Test
    fun writeThenReadKeepsNotesAndPedals() {
        val original = Smf.read(
            smf(
                1, 480,
                track(tempo(0, 600_001), ev(0, 0xFF, 0x58, 4, 3, 2, 24, 8), ev(0, 0xFF, 0x59, 2, 0xFE, 1), tempo(700, 333_333)),
                track(
                    ev(0, 0xFF, 0x03, 5, 'R'.code, 'i'.code, 'g'.code, 'h'.code, 't'.code),
                    ev(0, 0xC0, 4),
                    on(1, 72, 100), pedal(0, 127), off(481, 72), on(0, 72, 50), on(0, 76), off(0, 76), pedal(7, 0), off(333, 72),
                ),
                track(on(5, 40, 1), off(1999, 40)),
            ),
        )
        val copy = Smf.read(Smf.write(original))
        assertEquals(original, copy)
        assertEquals(copy, Smf.read(Smf.write(copy)))
    }

    /** Every MIDI file under the folder in NOTEFALL_LIBRARY, when that is set. */
    @Test
    fun readsEveryLibraryFile() {
        val path = System.getenv("NOTEFALL_LIBRARY").orEmpty()
        Assume.assumeTrue(path.isNotEmpty())
        val dir = File(path)
        val files = dir.walk().filter { it.isFile && it.extension.equals("mid", ignoreCase = true) }.toList()
        val failures = files.mapNotNull { file ->
            try {
                if (Smf.read(file.readBytes()).notes.isEmpty()) "${file.name}: no notes" else null
            } catch (e: SmfException) {
                "${file.name}: ${e.message}"
            }
        }
        println("read ${files.size} library files")
        assertTrue(files.isNotEmpty())
        assertEquals(emptyList<String>(), failures)
    }
}
