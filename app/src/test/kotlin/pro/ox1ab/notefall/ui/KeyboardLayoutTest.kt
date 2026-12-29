package pro.ox1ab.notefall.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardLayoutTest {
    private val layout = KeyboardLayout(widthPx = 2560f, heightPx = 400f)
    private val whiteWidth = 2560f / 52

    @Test
    fun has88Keys() {
        assertEquals((21..108).toList(), layout.keys.map { it.pitch })
        assertEquals(52, layout.keys.count { !it.black })
        assertEquals(36, layout.keys.count { it.black })
        assertNull(layout.key(20))
        assertNull(layout.key(109))
    }

    @Test
    fun whiteKeysTile() {
        val white = layout.keys.filterNot { it.black }
        assertEquals(0f, white.first().left, 0f)
        assertEquals(2560f, white.last().right, 0f)
        white.zipWithNext { a, b -> assertEquals(a.right, b.left, 0f) }
        white.forEach { assertEquals(whiteWidth, it.right - it.left, 0.01f) }
    }

    @Test
    fun blackKeySitsOnTheBoundary() {
        val a = layout.key(21)!!
        val aSharp = layout.key(22)!!
        assertEquals(true, aSharp.black)
        assertEquals(a.right, layout.centerX(22), 0.01f)
        assertEquals(whiteWidth * 0.6f, aSharp.right - aSharp.left, 0.01f)
    }

    @Test
    fun pitchAtPrefersBlackKeyInUpperPart() {
        val boundary = layout.key(21)!!.right
        assertEquals(22, layout.pitchAt(boundary - 1f, 0f))
        assertEquals(22, layout.pitchAt(boundary + 1f, 400f * 0.62f - 1f))
        assertEquals(21, layout.pitchAt(boundary - 1f, 400f * 0.62f + 1f))
        assertEquals(23, layout.pitchAt(boundary + 1f, 399f))
    }

    @Test
    fun pitchAtOutsideIsNull() {
        assertNull(layout.pitchAt(-1f, 10f))
        assertNull(layout.pitchAt(2560f, 10f))
        assertNull(layout.pitchAt(10f, -1f))
        assertNull(layout.pitchAt(10f, 400f))
    }

    @Test
    fun theKeyboardSizeIsReadBackAndDefaultsToTheMiddleOne() {
        assertEquals(listOf(0.09f, 0.12f, 0.2f), KeyboardSize.entries.map { it.fraction })
        for (size in KeyboardSize.entries) assertEquals(size, KeyboardSize.of(size.name))
        assertEquals(KeyboardSize.MEDIUM, KeyboardSize.of(null))
        assertEquals(KeyboardSize.MEDIUM, KeyboardSize.of("huge"))
    }

    @Test
    fun aMissedTintNeverHidesAHeldOrSoundingKey() {
        val idle = Color.White
        fun colour(piano: Set<Int> = emptySet(), mine: Set<Int> = emptySet(), wrong: Set<Int> = emptySet()) =
            keyColour(60, idle, piano, mine, wrong, missed = setOf(60))
        val tinted = colour()
        assertNotEquals(idle, tinted)
        for (lit in listOf(colour(piano = setOf(60)), colour(mine = setOf(60)), colour(setOf(60), setOf(60)))) {
            assertNotEquals(tinted, lit)
            assertNotEquals(idle, lit)
        }
        assertEquals(colour(wrong = setOf(60)), colour(piano = setOf(60), wrong = setOf(60)))
    }

    @Test
    fun thePlayScreensNoteAreaIsWhatItsRowsAndKeyboardLeave() {
        assertEquals(1000 * 0.88f - 148, playNoteAreaDp(1000f, KeyboardSize.MEDIUM), 0.01f)
        assertEquals(1000 * 0.8f - 148, playNoteAreaDp(1000f, KeyboardSize.LARGE), 0.01f)
    }
}
