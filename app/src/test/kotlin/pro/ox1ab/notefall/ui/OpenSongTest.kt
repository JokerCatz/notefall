package pro.ox1ab.notefall.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.library.Entry
import pro.ox1ab.notefall.library.Library
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Part
import pro.ox1ab.notefall.song.Smf
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Track
import pro.ox1ab.notefall.song.inferHands

class OpenSongTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun librarySongOpensUnderItsTitleWithTheDefaultRoles() {
        temp.newFolder("packs", "p")
        temp.root.resolve("packs/p/x.mid").writeBytes(demoSongBytes())
        val entry = Entry("p", "x", "x.mid", "Invented", 1.0, emptyList(), 9, "", "", "", "")
        val song = (loadEntry(Library(temp.root), entry) as Loaded.Ok).song
        assertEquals("Invented", song.title)
        assertEquals("p/x", song.key)
        assertEquals(Roles(), song.roles)
        val missing = loadEntry(Library(temp.root), entry.copy(file = "gone.mid")) as Loaded.Failed
        assertEquals(Problem(R.string.unreadable, R.string.not_found), missing.problem)
    }

    @Test
    fun demoSongHasTwoHands() {
        val song = Smf.read(demoSongBytes())
        val arr = pro.ox1ab.notefall.song.Arrangement(song, inferHands(song))
        assertEquals(setOf(Part.RIGHT, Part.LEFT), arr.parts.toSet())
        assertEquals(listOf(48, 60), song.notes.take(2).map { it.pitch })
    }

    @Test
    fun readAtMostRefusesWhatIsTooLarge() {
        val bytes = ByteArray(20_000) { it.toByte() }
        assertArrayEquals(bytes, readAtMost(bytes.inputStream(), 20_000))
        assertNull(readAtMost(bytes.inputStream(), 19_999))
    }

    @Test
    fun unreadableBytesGetAFixedMessage() {
        val failed = parseSong("not a midi file".toByteArray(), "x") as Loaded.Failed
        assertEquals(Problem(R.string.unreadable, R.string.not_midi), failed.problem)
    }

    @Test
    fun tooManyNotesAreRefused() {
        val bytes = demoSongBytes()
        val count = Smf.read(bytes).notes.size
        assertEquals(count, (parseSong(bytes, "x", maxNotes = count) as Loaded.Ok).song.arr.song.notes.size)
        val failed = parseSong(bytes, "x", maxNotes = count - 1) as Loaded.Failed
        assertEquals(Problem(R.string.unreadable, R.string.too_large), failed.problem)
    }

    @Test
    fun titleIsTheNameWithoutExtension() {
        assertEquals("Für Elise v2.1", titleOf("Für Elise v2.1.mid"))
        assertEquals("song", titleOf("song"))
        assertEquals(".mid", titleOf(".mid"))
    }

    @Test
    fun noteNamesCountOctavesFromMiddleC4() {
        assertEquals("C4", noteName(60))
        assertEquals("C2–G4", "${noteName(36)}–${noteName(67)}")
        assertEquals("A0", noteName(21))
        assertEquals("F♯3", noteName(54))
    }

    @Test
    fun tracksAreSummarised() {
        fun note(pitch: Int, track: Int) = Note(pitch, 0, 1, 70, track, 0)
        val song = Song(
            480, listOf(Track(0, "Melody", 0), Track(1, " ", 0)),
            listOf(note(36, 1), note(67, 1), note(72, 0)),
            emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), 1,
        )
        assertEquals(
            listOf(TrackSummary(0, "Melody", 1, "C5–C5"), TrackSummary(1, null, 2, "C2–G4")),
            trackSummaries(song),
        )
    }
}
