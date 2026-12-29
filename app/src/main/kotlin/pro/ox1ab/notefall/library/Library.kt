package pro.ox1ab.notefall.library

import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The largest MIDI file the app opens. */
const val MAX_SONG_BYTES = 8 * 1024 * 1024

/** [manifest] is relative to the library root. */
data class Pack(val id: String, val title: String, val level: Int, val songCount: Int, val manifest: String)

/** One song of a pack; [file] is relative to the pack's directory. */
data class Entry(
    val pack: String,
    val id: String,
    val file: String,
    val title: String,
    val difficulty: Double,
    val tags: List<String>,
    val durationSec: Int,
    val category: String,
    val series: String,
    val composer: String,
    val license: String,
) {
    /** How the [Shelf] names it. */
    val key: String get() = "$pack/$id"
}

class SongTooLargeException : IOException("the song file is too large")

/**
 * The song library pushed to the device: `index.json`, `packs/<id>/manifest.json` and the song files
 * the manifests name (see docs/design.md). Every call reads the files anew.
 */
class Library(private val root: File) {
    val path: String get() = root.path

    val present: Boolean get() = File(root, "index.json").isFile

    /** Sorted by level; empty when the index is absent or broken. */
    fun packs(): List<Pack> = records(File(root, "index.json"), "packs") {
        val id = it.text("id")
        if (id.isEmpty()) return@records null
        Pack(id, it.text("title").ifEmpty { id }, it.optInt("level"), it.optInt("songCount"), it.text("manifestUrl"))
    }.distinctBy { it.id }.sortedBy { it.level }

    /** In the manifest's order; empty when the manifest is absent or broken. */
    fun entries(pack: Pack): List<Entry> {
        val manifest = inside(root, pack.manifest) ?: return emptyList()
        return records(manifest, "songs") {
            val id = it.text("id")
            val file = it.text("file")
            if (id.isEmpty() || file.isEmpty()) return@records null
            val tags = it.optJSONArray("difficultyTags")
            Entry(
                pack = pack.id,
                id = id,
                file = file,
                title = it.text("title"),
                difficulty = it.number("difficulty"),
                tags = tags?.strings().orEmpty(),
                durationSec = it.number("duration").roundToInt(),
                category = it.text("category"),
                series = it.text("series"),
                composer = it.text("composer"),
                license = it.text("license"),
            )
        }.distinctBy { it.id }
    }

    /**
     * The song's MIDI file. A file that is missing, or that the entry places outside its pack,
     * throws [FileNotFoundException]; one over [MAX_SONG_BYTES] throws [SongTooLargeException].
     */
    fun bytes(entry: Entry): ByteArray {
        val file = inside(File(root, "packs"), entry.pack)
            ?.let { inside(it, entry.file) }
            ?.takeIf { it.isFile }
            ?: throw FileNotFoundException("no such song file")
        if (file.length() > MAX_SONG_BYTES) throw SongTooLargeException()
        return file.readBytes()
    }

    /** [path] under [dir], or null when it is absolute or leads out of it. */
    private fun inside(dir: File, path: String): File? {
        if (path.isEmpty() || File(path).isAbsolute) return null
        return try {
            val file = File(dir, path).canonicalFile
            file.takeIf { it.path.startsWith(dir.canonicalPath + File.separator) }
        } catch (e: IOException) {
            null
        }
    }

    private fun <T : Any> records(file: File, name: String, read: (JSONObject) -> T?): List<T> = try {
        val array = JSONObject(file.readText()).getJSONArray(name)
        (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let(read) }
    } catch (e: IOException) {
        emptyList()
    } catch (e: JSONException) {
        emptyList()
    }
}

/** A string field, "" when it is absent or null. */
private fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name)

/** A number field, 0 when it is absent or not finite. */
private fun JSONObject.number(name: String): Double = optDouble(name, 0.0).takeIf { it.isFinite() } ?: 0.0

internal fun JSONArray.strings(): List<String> = (0 until length()).map { optString(it) }

/** The entries for [keys], in their order; a key with no entry is left out. */
fun resolve(keys: Collection<String>, packs: List<Pack>, entries: (Pack) -> List<Entry>): List<Entry> {
    val ids = keys.map { it.substringBefore('/') }.toSet()
    val byKey = packs.filter { it.id in ids }.flatMap(entries).associateBy { it.key }
    return keys.mapNotNull(byKey::get)
}

enum class Sort { TITLE, DIFFICULTY, DURATION }

/** A band of song lengths. A song of unknown length (0) is only in [ANY]. */
enum class Length(private val seconds: IntRange) {
    ANY(0..Int.MAX_VALUE),
    SHORT(1..59),
    MEDIUM(60..179),
    LONG(180..Int.MAX_VALUE),
    ;

    operator fun contains(durationSec: Int): Boolean = durationSec in seconds
}

/**
 * The entries of [category] (all when null) and [length] whose title, series or composer contains
 * [query].
 */
fun List<Entry>.matching(query: String, category: String?, length: Length = Length.ANY): List<Entry> {
    val wanted = query.trim()
    return filter {
        (category == null || it.category == category) &&
            it.durationSec in length &&
            (
                wanted.isEmpty() ||
                    it.title.contains(wanted, ignoreCase = true) ||
                    it.series.contains(wanted, ignoreCase = true) ||
                    it.composer.contains(wanted, ignoreCase = true)
                )
    }
}

fun List<Entry>.filtered(query: String, category: String?, sort: Sort, length: Length = Length.ANY): List<Entry> {
    val byTitle = compareBy<Entry, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
    val order = when (sort) {
        Sort.TITLE -> byTitle
        Sort.DIFFICULTY -> compareBy<Entry> { it.difficulty }.then(byTitle)
        Sort.DURATION -> compareBy<Entry> { it.durationSec }.then(byTitle)
    }
    return matching(query, category, length).sortedWith(order)
}
