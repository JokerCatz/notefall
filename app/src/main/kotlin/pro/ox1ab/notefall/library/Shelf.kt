package pro.ox1ab.notefall.library

import org.json.JSONArray
import org.json.JSONException

private const val RECENT = "recent"
private const val FAVOURITES = "favourites"
private const val MAX_RECENT = 30

/** Where the [Shelf] keeps its lists. */
interface KeyValue {
    fun get(k: String): String?

    fun put(k: String, v: String)
}

/** The songs opened lately and the favourites, by [Entry.key]. */
class Shelf(private val store: KeyValue) {
    /** Newest first. */
    val recent: List<String> get() = read(RECENT)

    /** In the order they were added. */
    val favourites: Set<String> get() = read(FAVOURITES).toSet()

    fun opened(key: String) = write(RECENT, (listOf(key) + (recent - key)).take(MAX_RECENT))

    /** Whether [key] is a favourite afterwards. */
    fun toggleFavourite(key: String): Boolean {
        val now = favourites
        val added = key !in now
        write(FAVOURITES, if (added) now + key else now - key)
        return added
    }

    private fun read(name: String): List<String> = try {
        store.get(name)?.let { JSONArray(it).strings() }.orEmpty().distinct()
    } catch (e: JSONException) {
        emptyList()
    }

    private fun write(name: String, keys: Collection<String>) = store.put(name, JSONArray(keys.toList()).toString())
}
