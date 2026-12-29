package pro.ox1ab.notefall.midi

import org.junit.Assert.assertEquals
import org.junit.Test

class SoundingTest {
    private val sounding = Sounding()

    private fun releases() = sounding.releases().map { Triple(it.first, it.second, it.third) }

    @Test
    fun tracksOnAndOff() {
        sounding.sent(0x90, 60, 80, 0)
        sounding.sent(0x90, 64, 80, 0)
        sounding.sent(0x80, 60, 0, 0)
        assertEquals(listOf(Triple(0x80, 64, 0)), releases())
    }

    @Test
    fun velocityZeroIsOff() {
        sounding.sent(0x90, 60, 80, 0)
        sounding.sent(0x90, 60, 0, 0)
        assertEquals(emptyList<Any>(), releases())
    }

    @Test
    fun releaseListIsEmptyAfterAllOff() {
        assertEquals(emptyList<Any>(), releases())
        sounding.sent(0x90, 60, 80, 0)
        sounding.sent(0xB0, 64, 127, 0)
        sounding.sent(0x80, 60, 0, 0)
        sounding.sent(0xB0, 64, 0, 0)
        assertEquals(emptyList<Any>(), releases())
    }

    @Test
    fun pedalRemembered() {
        sounding.sent(0xB0, 64, 1, 0)
        assertEquals(listOf(Triple(0xB0, 64, 0)), releases())
    }

    @Test
    fun releasesAreDueNoEarlierThanWhatWasScheduled() {
        sounding.sent(0x90, 60, 80, 500)
        sounding.sent(0x90, 62, 80, 0)
        assertEquals(500L, sounding.latestAtNs)
    }

    @Test
    fun clearForgetsEverything() {
        sounding.sent(0x90, 60, 80, 500)
        sounding.sent(0xB0, 64, 127, 0)
        sounding.clear()
        assertEquals(emptyList<Any>(), releases())
        assertEquals(0L, sounding.latestAtNs)
    }
}
