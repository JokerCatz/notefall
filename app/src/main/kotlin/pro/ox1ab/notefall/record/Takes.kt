package pro.ox1ab.notefall.record

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import pro.ox1ab.notefall.song.Smf
import pro.ox1ab.notefall.song.SmfException
import pro.ox1ab.notefall.song.Song

private const val SUFFIX = ".mid"
private const val PART_SUFFIX = ".part"
private const val MAX_NAME = 80

/** A saved recording; [durationUs] is 0 when the file cannot be read. */
data class Take(val file: File, val name: String, val modified: Long, val durationUs: Long)

/** The recordings in [dir], one MIDI file each, named by its file. */
class Takes(private val dir: File) {
    @Synchronized
    fun save(song: Song, name: String? = null): Take {
        val wanted = name?.let(::checked) ?: SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot make the takes directory")
        val file = free(wanted)
        // Renamed into place, so that a half-written take is never listed.
        val part = File(dir, file.name + PART_SUFFIX)
        try {
            FileOutputStream(part).use {
                it.write(Smf.write(song))
                it.fd.sync()
            }
            if (!part.renameTo(file)) throw IOException("cannot save the take")
        } finally {
            part.delete() // gone already when the save worked
        }
        return Take(file, file.name.removeSuffix(SUFFIX), file.lastModified(), song.durationUs)
    }

    /** Newest first. What a save that was cut short left behind is deleted. */
    fun list(): List<Take> = files()
        .filter { it.isFile && it.name.endsWith(SUFFIX) }
        .map { Take(it, it.name.removeSuffix(SUFFIX), it.lastModified(), durationOf(it)) }
        .sortedWith(compareByDescending<Take> { it.modified }.thenByDescending { it.name })

    /** Under the lock of [save], whose file in the writing is not a leftover. */
    @Synchronized
    private fun files(): List<File> {
        val (parts, files) = dir.listFiles().orEmpty().partition { it.name.endsWith(SUFFIX + PART_SUFFIX) }
        parts.forEach { it.delete() }
        return files
    }

    /** Never replaces another take: a clash gets a number. */
    fun rename(take: Take, name: String): Take {
        val wanted = checked(name)
        if (wanted == take.name) return take
        val file = free(wanted)
        if (!take.file.renameTo(file)) throw IOException("cannot rename the take")
        return take.copy(file = file, name = file.name.removeSuffix(SUFFIX))
    }

    fun delete(take: Take) {
        if (!take.file.delete() && take.file.exists()) throw IOException("cannot delete the take")
    }

    fun load(take: Take): Song = Smf.read(take.file.readBytes())

    private fun free(name: String): File {
        var file = File(dir, name + SUFFIX)
        var number = 2
        while (file.exists()) file = File(dir, "$name-${number++}$SUFFIX")
        return file
    }

    private fun checked(name: String): String {
        require(isValidName(name)) { "bad take name" }
        return name.trim()
    }

    private fun durationOf(file: File): Long = try {
        Smf.read(file.readBytes()).durationUs
    } catch (e: SmfException) {
        0L
    } catch (e: IOException) {
        0L
    }

    companion object {
        fun isValidName(name: String): Boolean =
            name.isNotBlank() && !isTooLong(name) && name.none { it == '/' || it == '\\' }

        /** A longer name, with a number and suffixes, might not do for a file. */
        fun isTooLong(name: String): Boolean = name.trim().length > MAX_NAME
    }
}
