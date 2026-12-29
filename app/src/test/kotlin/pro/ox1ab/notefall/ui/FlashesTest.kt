package pro.ox1ab.notefall.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class FlashesTest {
    @Test
    fun keysFlashForTheirTimeAndAreForgotten() {
        var now = 0L
        val flashes = Flashes(400) { now }
        flashes.add(60)
        now = 100
        flashes.add(62)
        assertEquals(setOf(60, 62), flashes.lit())
        now = 400
        assertEquals(setOf(62), flashes.lit())
        now = 500
        assertSame(emptySet<Int>(), flashes.lit())
        assertEquals(0, flashes.size)
    }
}
