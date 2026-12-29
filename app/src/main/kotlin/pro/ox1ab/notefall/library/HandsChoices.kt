package pro.ox1ab.notefall.library

import pro.ox1ab.notefall.song.Hands

/** Which track the user gave to which hand, by [Entry.key]. Stored as `right,left`; empty for none. */
class HandsChoices(private val store: KeyValue) {
    /** Null when nothing was chosen, or the choice does not fit a song with the tracks [tracks]. */
    fun get(key: String, tracks: Set<Int>): Hands? {
        val fields = store.get(key)?.split(',')?.takeIf { it.size == 2 } ?: return null
        val chosen = fields.map { field ->
            if (field.isEmpty()) null else field.toIntOrNull()?.takeIf { it in tracks } ?: return null
        }
        val (right, left) = chosen
        return if (right != null && right == left) null else Hands(right, left)
    }

    fun put(key: String, hands: Hands) = store.put(key, "${hands.right ?: ""},${hands.left ?: ""}")
}
