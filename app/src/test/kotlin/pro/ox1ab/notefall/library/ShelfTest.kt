package pro.ox1ab.notefall.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.ox1ab.notefall.song.Hands

class ShelfTest {
    private val stored = HashMap<String, String>()
    private val store = object : KeyValue {
        override fun get(k: String) = stored[k]

        override fun put(k: String, v: String) {
            stored[k] = v
        }
    }
    private val shelf = Shelf(store)

    @Test
    fun recentNewestFirstNoDuplicates() {
        assertEquals(emptyList<String>(), shelf.recent)
        shelf.opened("p/a")
        shelf.opened("p/b")
        shelf.opened("p/a")
        assertEquals(listOf("p/a", "p/b"), shelf.recent)
        assertEquals(listOf("p/a", "p/b"), Shelf(store).recent)
    }

    @Test
    fun recentCappedAt30() {
        for (i in 1..35) shelf.opened("p/$i")
        assertEquals((35 downTo 6).map { "p/$it" }, shelf.recent)
    }

    @Test
    fun favouriteToggles() {
        assertTrue(shelf.toggleFavourite("p/a"))
        assertTrue(shelf.toggleFavourite("p/b"))
        assertEquals(setOf("p/a", "p/b"), Shelf(store).favourites)
        assertFalse(shelf.toggleFavourite("p/a"))
        assertEquals(setOf("p/b"), shelf.favourites)
    }

    @Test
    fun damagedStoreReadsAsEmpty() {
        stored["recent"] = "not json"
        assertEquals(emptyList<String>(), shelf.recent)
    }

    @Test
    fun duplicateStoredKeysAreReadOnce() {
        stored["recent"] = """["p/a","p/b","p/a"]"""
        assertEquals(listOf("p/a", "p/b"), shelf.recent)
    }

    @Test
    fun handsAreRememberedPerSong() {
        val kept = HashMap<String, String>()
        val store = object : KeyValue {
            override fun get(k: String) = kept[k]

            override fun put(k: String, v: String) {
                kept[k] = v
            }
        }
        val choices = HandsChoices(store)
        assertNull(choices.get("p/a", setOf(0, 1)))
        choices.put("p/a", Hands(1, null))
        choices.put("p/b", Hands(null, 0))
        assertEquals(Hands(1, null), HandsChoices(store).get("p/a", setOf(0, 1)))
        assertEquals(Hands(null, 0), choices.get("p/b", setOf(0, 1)))
    }

    @Test
    fun aChoiceThatNoLongerFitsTheSongIsIgnored() {
        var kept = "3,0"
        val choices = HandsChoices(object : KeyValue {
            override fun get(k: String) = kept

            override fun put(k: String, v: String) = Unit
        })
        assertNull(choices.get("p/a", setOf(0, 1))) // no track 3 any more
        for (broken in listOf("", "1", "x,y", "1,1", "0,1,2")) {
            kept = broken
            assertNull(broken, choices.get("p/a", setOf(0, 1)))
        }
    }
}
