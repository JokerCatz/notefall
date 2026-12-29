package pro.ox1ab.notefall.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TouchKeysTest {
    private val events = ArrayList<Pair<Int, Boolean>>()
    private val touches = TouchKeys { pitch, down -> events.add(pitch to down) }

    @Test
    fun slidingReleasesTheOldKey() {
        touches.move(1, 60)
        touches.move(1, 60)
        touches.move(1, 62)
        touches.move(1, null)
        assertEquals(listOf(60 to true, 60 to false, 62 to true, 62 to false), events)
    }

    @Test
    fun aKeyUnderTwoFingersIsOneNote() {
        touches.move(1, 60)
        touches.move(2, 60)
        touches.move(1, null)
        assertEquals(listOf(60 to true), events)
        touches.move(2, null)
        assertEquals(listOf(60 to true, 60 to false), events)
    }

    @Test
    fun releaseAllLiftsEveryKeyOnce() {
        touches.move(1, 60)
        touches.move(2, 64)
        touches.releaseAll()
        touches.releaseAll()
        assertEquals(listOf(60 to true, 64 to true, 60 to false, 64 to false), events)
    }

    @Test
    fun aFingerDownThroughReleaseAllStaysSilentUntilItLifts() {
        touches.move(1, 60)
        touches.move(2, null) // down, but off the keys
        touches.releaseAll()
        events.clear()
        touches.move(1, 60)
        touches.move(1, 62)
        touches.move(2, 64)
        assertEquals(emptyList<Pair<Int, Boolean>>(), events)
        touches.lift(1)
        touches.lift(2)
        touches.move(1, 60)
        touches.lift(1)
        assertEquals(listOf(60 to true, 60 to false), events)
    }
}
