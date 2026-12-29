package pro.ox1ab.notefall.library

import java.io.File
import java.io.FileNotFoundException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val fixture = File(javaClass.getResource("/library/index.json")!!.toURI()).parentFile!!
    private val library = Library(fixture)

    private fun pack(id: String) = library.packs().first { it.id == id }

    private val songs by lazy { library.entries(pack("first")) }

    private fun List<Entry>.ids() = map { it.id }

    @Test
    fun readsPacksInLevelOrder() {
        assertTrue(library.present)
        assertEquals(listOf("first", "second", "broken"), library.packs().map { it.id })
        assertEquals(Pack("first", "第一包", 1, 3, "packs/first/manifest.json"), pack("first"))
    }

    @Test
    fun readsEntries() {
        assertEquals(listOf("a1", "a2", "a3"), songs.ids())
        assertEquals(
            Entry(
                "first", "a1", "songs/a1.mid", "Teapot Waltz", 2.5, listOf("slow", "chords"), 62,
                "classical", "Kitchen Suite", "A. Kettle", "test",
            ),
            songs[0],
        )
        assertEquals("first/a1", songs[0].key)
    }

    @Test
    fun missingOptionalFields() {
        // The record without an id or a file is left out.
        assertEquals(
            listOf(Entry("second", "b1", "songs/b1.mid", "", 0.0, emptyList(), 0, "", "", "", "")),
            library.entries(pack("second")),
        )
    }

    @Test
    fun absentLibrary() {
        val none = Library(File(temp.root, "nothing"))
        assertFalse(none.present)
        assertEquals(emptyList<Pack>(), none.packs())
    }

    @Test
    fun brokenManifestGivesEmptyList() {
        assertEquals(emptyList<Entry>(), library.entries(pack("broken")))
        assertEquals(emptyList<Entry>(), library.entries(Pack("gone", "", 1, 0, "packs/gone/manifest.json")))
    }

    @Test
    fun filterByQueryAcrossFields() {
        assertEquals(listOf("a1"), songs.filtered("teapot", null, Sort.TITLE).ids())
        assertEquals(listOf("a2"), songs.filtered("BLOCK", null, Sort.TITLE).ids())
        assertEquals(listOf("a3"), songs.filtered(" nimbus ", null, Sort.TITLE).ids())
        assertEquals(emptyList<String>(), songs.filtered("zzz", null, Sort.TITLE).ids())
        assertEquals(listOf("a2", "a3", "a1"), songs.filtered("", null, Sort.TITLE).ids())
    }

    @Test
    fun filterByCategory() {
        assertEquals(listOf("a2", "a3"), songs.filtered("", "game", Sort.TITLE).ids())
        assertEquals(listOf("a3"), songs.filtered("cloud", "game", Sort.TITLE).ids())
        assertEquals(emptyList<String>(), songs.filtered("teapot", "game", Sort.TITLE).ids())
    }

    @Test
    fun sortByDifficulty() {
        assertEquals(listOf("a3", "a1", "a2"), songs.filtered("", null, Sort.DIFFICULTY).ids())
        assertEquals(listOf("a2", "a1", "a3"), songs.filtered("", null, Sort.DURATION).ids())
    }

    private fun entry(file: String, pack: String = "p") =
        Entry(pack, "x", file, "X", 0.0, emptyList(), 0, "", "", "", "")

    /** A library at temp/lib with one song, and a file next to the library. */
    private fun onDisk(): Library {
        temp.newFolder("lib", "packs", "p", "songs")
        File(temp.root, "lib/packs/p/songs/x.mid").writeBytes(byteArrayOf(1, 2, 3))
        File(temp.root, "secret").writeBytes(byteArrayOf(9))
        return Library(File(temp.root, "lib"))
    }

    @Test
    fun readsASongFile() {
        assertArrayEquals(byteArrayOf(1, 2, 3), onDisk().bytes(entry("songs/x.mid")))
    }

    @Test
    fun refusesToReadOutsideTheLibrary() {
        val library = onDisk()
        val secret = File(temp.root, "secret").absolutePath
        for (bad in listOf(
            entry("../../../secret"),
            entry("../../secret"),
            entry(secret),
            entry("secret", pack = "../.."),
            entry("songs/gone.mid"),
            entry("songs"),
            entry(""),
        )) {
            assertThrows(bad.file, FileNotFoundException::class.java) { library.bytes(bad) }
        }
    }

    @Test
    fun refusesAFileOverTheLimit() {
        val library = onDisk()
        File(temp.root, "lib/packs/p/songs/x.mid").writeBytes(ByteArray(MAX_SONG_BYTES + 1))
        assertThrows(SongTooLargeException::class.java) { library.bytes(entry("songs/x.mid")) }
    }

    /** A library at temp/root holding [index] and one manifest with [songs]. */
    private fun written(index: String, songs: String = "[]"): Library {
        val root = temp.newFolder()
        File(root, "index.json").writeText(index)
        File(root, "packs/p").mkdirs()
        File(root, "packs/p/manifest.json").writeText("""{"songs":$songs}""")
        return Library(root)
    }

    @Test
    fun nonFiniteNumbersReadAsZero() {
        val library = written(
            "{}",
            """[{"id":"n","file":"n.mid","difficulty":"NaN","duration":"Infinity"},
                {"id":"i","file":"i.mid","difficulty":"-Infinity","duration":"NaN"}]""",
        )
        val read = library.entries(Pack("p", "p", 1, 2, "packs/p/manifest.json"))
        assertEquals(listOf(0.0, 0.0), read.map { it.difficulty })
        assertEquals(listOf(0, 0), read.map { it.durationSec })
    }

    @Test
    fun refusesAManifestOutsideTheLibrary() {
        File(temp.root, "outside.json").writeText("""{"songs":[{"id":"a","file":"a.mid"}]}""")
        temp.newFolder("lib")
        val library = Library(File(temp.root, "lib"))
        assertEquals(emptyList<Entry>(), library.entries(Pack("p", "p", 1, 1, "../outside.json")))
    }

    @Test
    fun aCorruptOrWrongTypedIndexGivesNoPacks() {
        for (bad in listOf("", "nonsense", "[]", "{}", """{"packs":3}""", """{"packs":{}}""", """{"packs":[1,"a",null,[]]}""")) {
            assertEquals(bad, emptyList<Pack>(), written(bad).packs())
        }
    }

    @Test
    fun keysWithNoEntryAreSkipped() {
        val packs = library.packs()
        val keys = listOf("first/a2", "gone/a1", "first/zz", "nonsense", "second/b1", "first/a1")
        assertEquals(
            listOf("first/a2", "second/b1", "first/a1"),
            resolve(keys, packs, library::entries).map { it.key },
        )
    }

    private fun lasting(seconds: Int) =
        Entry("p", "s$seconds", "f.mid", "t", 0.0, emptyList(), seconds, "", "", "", "")

    @Test
    fun filterByLength() {
        val all = listOf(0, 59, 60, 179, 180, 600).map(::lasting)
        fun of(length: Length) = all.matching("", null, length).map { it.durationSec }
        assertEquals(listOf(0, 59, 60, 179, 180, 600), of(Length.ANY))
        assertEquals(listOf(59), of(Length.SHORT)) // an unknown length is in none
        assertEquals(listOf(60, 179), of(Length.MEDIUM))
        assertEquals(listOf(180, 600), of(Length.LONG))
    }

    @Test
    fun lengthAppliesWithTheOtherFiltersAndTheSort() {
        assertEquals(listOf("a3", "a1"), songs.filtered("", null, Sort.TITLE, Length.MEDIUM).ids())
        assertEquals(emptyList<String>(), songs.filtered("block", null, Sort.TITLE, Length.MEDIUM).ids())
    }
}
