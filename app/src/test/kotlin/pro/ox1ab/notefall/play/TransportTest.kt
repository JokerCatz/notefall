package pro.ox1ab.notefall.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportTest {
    private var now = 1_000_000_000L
    private val transport = Transport { now }

    private fun elapse(ms: Long) {
        now += ms * 1_000_000
    }

    @Test
    fun advancesWithSpeed() {
        transport.play()
        elapse(100)
        assertEquals(100_000L, transport.positionUs())
        transport.speed = 2.0
        elapse(100)
        assertEquals(300_000L, transport.positionUs())
    }

    @Test
    fun pauseHolds() {
        assertFalse(transport.playing)
        transport.play()
        assertTrue(transport.playing)
        elapse(100)
        transport.pause()
        elapse(500)
        assertFalse(transport.playing)
        assertEquals(100_000L, transport.positionUs())
        transport.play()
        elapse(10)
        assertEquals(110_000L, transport.positionUs())
    }

    @Test
    fun seek() {
        transport.seek(-500_000)
        assertEquals(-500_000L, transport.positionUs())
        transport.play()
        elapse(100)
        assertEquals(-400_000L, transport.positionUs())
        transport.seek(2_000_000)
        elapse(100)
        assertEquals(2_100_000L, transport.positionUs())
    }

    @Test
    fun limitStopsThePosition() {
        transport.limitUs = 50_000
        transport.play()
        elapse(200)
        assertEquals(50_000L, transport.positionUs())
        // Raising the limit continues from there; the time spent waiting is not made up.
        transport.limitUs = 1_000_000
        assertEquals(50_000L, transport.positionUs())
        elapse(10)
        assertEquals(60_000L, transport.positionUs())
        transport.limitUs = null
        elapse(10)
        assertEquals(70_000L, transport.positionUs())
    }

    @Test
    fun speedChangeKeepsPosition() {
        transport.play()
        elapse(100)
        transport.speed = 0.5
        assertEquals(100_000L, transport.positionUs())
        elapse(100)
        assertEquals(150_000L, transport.positionUs())
        transport.speed = 9.0
        assertEquals(2.0, transport.speed, 0.0)
        transport.speed = 0.0
        assertEquals(0.25, transport.speed, 0.0)
    }
}
