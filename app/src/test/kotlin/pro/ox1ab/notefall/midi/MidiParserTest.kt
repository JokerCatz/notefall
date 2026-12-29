package pro.ox1ab.notefall.midi

import org.junit.Assert.assertEquals
import org.junit.Test

class MidiParserTest {
    private val got = ArrayList<Triple<Int, Int, Int>>()
    private val parser = MidiParser { status, data1, data2 -> got.add(Triple(status, data1, data2)) }

    private fun feed(vararg bytes: Int) = parser.feed(ByteArray(bytes.size) { bytes[it].toByte() }, 0, bytes.size)

    @Test
    fun twoMessagesInOneBuffer() {
        feed(0x90, 60, 100, 0xB0, 64, 127)
        assertEquals(listOf(Triple(0x90, 60, 100), Triple(0xB0, 64, 127)), got)
    }

    @Test
    fun runningStatus() {
        feed(0x90, 60, 100, 62, 101)
        feed(60, 0)
        assertEquals(listOf(Triple(0x90, 60, 100), Triple(0x90, 62, 101), Triple(0x90, 60, 0)), got)
    }

    @Test
    fun realtimeInsideAMessage() {
        feed(0x90, 0xF8, 60, 0xFE, 100, 0xFF)
        assertEquals(listOf(Triple(0x90, 60, 100)), got)
    }

    @Test
    fun skipsSysEx() {
        feed(0xF0, 0x41, 0x10, 0xF8, 0x42)
        feed(0x00, 0xF7, 0x90, 60, 100)
        assertEquals(listOf(Triple(0x90, 60, 100)), got)
    }

    @Test
    fun splitAcrossFeeds() {
        feed(0x90)
        feed(60)
        feed(100, 0x80, 60)
        feed(0)
        assertEquals(listOf(Triple(0x90, 60, 100), Triple(0x80, 60, 0)), got)
    }

    @Test
    fun programChangeHasOneDataByte() {
        feed(0xC0, 5, 6, 0xD0, 70, 0x90, 60, 100)
        assertEquals(
            listOf(Triple(0xC0, 5, 0), Triple(0xC0, 6, 0), Triple(0xD0, 70, 0), Triple(0x90, 60, 100)),
            got,
        )
    }

    @Test
    fun systemCommonCancelsRunningStatus() {
        feed(0x90, 60, 100, 0xF2, 1, 2, 62, 100)
        assertEquals(listOf(Triple(0x90, 60, 100)), got)
    }

    @Test
    fun honoursOffsetAndCount() {
        parser.feed(byteArrayOf(0x55, 0x90.toByte(), 60, 100, 62, 100), 1, 3)
        assertEquals(listOf(Triple(0x90, 60, 100)), got)
    }
}
