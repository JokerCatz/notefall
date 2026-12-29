package pro.ox1ab.notefall.record

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pro.ox1ab.notefall.song.Song

class TakesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir by lazy { File(folder.root, "takes") }
    private val takes by lazy { Takes(dir) }

    private fun song(ms: Long = 1000): Song {
        var now = 0L
        val recorder = Recorder { now }
        recorder.start()
        recorder.onMessage(0x90, 60, 70, 1)
        now = ms * 1_000_000 + 1
        recorder.onMessage(0x80, 60, 0, now)
        return recorder.stop()!!
    }

    @Test
    fun saveThenLoadRoundTrips() {
        val song = song()
        val take = takes.save(song, "一")
        assertEquals("一", take.name)
        assertEquals(1_000_000L, take.durationUs)
        assertEquals(song, takes.load(take))
        assertEquals(listOf(take), takes.list())
    }

    @Test
    fun defaultNameIsTheTime() {
        assertTrue(takes.save(song()).name.matches(Regex("""\d{8}-\d{6}""")))
    }

    @Test
    fun listNewestFirst() {
        assertEquals(emptyList<Take>(), takes.list())
        takes.save(song(), "old").file.setLastModified(1_000_000)
        takes.save(song(), "new").file.setLastModified(3_000_000)
        takes.save(song(2000), "middle").file.setLastModified(2_000_000)
        assertEquals(listOf("new", "middle", "old"), takes.list().map { it.name })
        assertEquals(2_000_000L, takes.list()[1].durationUs)
    }

    @Test
    fun aBrokenFileIsStillListed() {
        dir.mkdirs()
        File(dir, "bad.mid").writeText("nonsense")
        assertEquals(0L, takes.list().single().durationUs)
    }

    @Test
    fun clashingNameGetsSuffix() {
        val names = List(3) { takes.save(song(), "a").name }
        assertEquals(listOf("a", "a-2", "a-3"), names)
        val renamed = takes.rename(takes.save(song(), "b"), "a")
        assertEquals("a-4", renamed.name)
        assertEquals(4, takes.list().size)
    }

    @Test
    fun rename() {
        takes.save(song(), "a").file.setLastModified(1_000_000)
        val take = takes.list().single()
        val renamed = takes.rename(take, " 小星星 ")
        assertEquals("小星星", renamed.name)
        assertEquals(1_000_000L, renamed.modified)
        assertFalse(take.file.exists())
        assertEquals(renamed, takes.rename(renamed, "小星星"))
        assertEquals(listOf(renamed), takes.list())
    }

    @Test
    fun renameRejectsSlash() {
        val take = takes.save(song(), "a")
        for (name in listOf("", "  ", "x/y", "..\\x")) {
            assertThrows(IllegalArgumentException::class.java) { takes.rename(take, name) }
        }
        assertThrows(IllegalArgumentException::class.java) { takes.save(song(), "../x") }
        assertEquals(listOf("a"), takes.list().map { it.name })
    }

    @Test
    fun delete() {
        val take = takes.save(song(), "a")
        takes.delete(take)
        assertEquals(emptyList<Take>(), takes.list())
        assertFalse(take.file.exists())
    }

    @Test
    fun aLeftoverPartFileIsDeletedOnListing() {
        takes.save(song(), "a")
        val leftover = File(dir, "b.mid.part").apply { writeText("half") }
        assertEquals(listOf("a"), takes.list().map { it.name })
        assertFalse(leftover.exists())
    }

    @Test
    fun aFailedSaveLeavesNothingBehind() {
        dir.mkdirs()
        // Something in the way of the file being written.
        File(dir, "a.mid.part").mkdir()
        assertThrows(java.io.IOException::class.java) { takes.save(song(), "a") }
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }

    @Test
    fun namesAreCappedAtEightyCharacters() {
        assertTrue(Takes.isValidName("曲".repeat(80)))
        assertTrue(Takes.isValidName(" " + "a".repeat(80) + " "))
        assertFalse(Takes.isValidName("a".repeat(81)))
        val take = takes.save(song(), "曲".repeat(80))
        assertEquals("曲".repeat(80) + "-2", takes.save(song(), take.name).name)
    }
}
