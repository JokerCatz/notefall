package pro.ox1ab.notefall.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekDragTest {
    private val drag = SeekDrag()

    @Test
    fun releaseResumesWhenItWasPlaying() {
        assertTrue(drag.start(playing = true)) // pause under the finger
        assertTrue(drag.resumes)
        assertEquals(Resume.NO_COUNT_IN, drag.release(1_000, null))
        assertFalse(drag.resumes)
        assertFalse(drag.start(playing = false))
        assertNull(drag.release(1_000, null))
    }

    @Test
    fun pauseDuringDragIsNotUndone() {
        drag.start(playing = true)
        assertTrue(drag.press()) // taken by the drag: nothing else to do
        assertNull(drag.release(1_000, null))
    }

    @Test
    fun playPressedDuringDragDoesNotStartUntilRelease() {
        drag.start(playing = false)
        assertTrue(drag.press()) // the song must not start under the finger
        assertEquals(Resume.NO_COUNT_IN, drag.release(1_000, null))
        // Without a drag a press is not the drag's business.
        assertFalse(drag.press())
    }

    @Test
    fun stopOrLinkLossCancelsResume() {
        drag.start(playing = true)
        drag.cancel()
        assertNull(drag.release(1_000, null))
    }

    @Test
    fun releaseOutsideTheLoopCountsIn() {
        val loop = 2_000L..6_000L
        for ((at, expected) in listOf(
            1_999L to Resume.AS_SET,
            2_000L to Resume.NO_COUNT_IN,
            5_999L to Resume.NO_COUNT_IN,
            6_000L to Resume.AS_SET,
        )) {
            drag.start(playing = true)
            assertEquals("$at", expected, drag.release(at, loop))
        }
    }
}
