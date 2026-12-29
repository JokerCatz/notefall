package pro.ox1ab.notefall.ui

import java.util.concurrent.ConcurrentHashMap

/** Keys lit for [durationNs] after [add], which any thread may call. */
class Flashes(private val durationNs: Long, private val nowNs: () -> Long = System::nanoTime) {
    private val until = ConcurrentHashMap<Int, Long>()

    val size: Int get() = until.size

    fun add(pitch: Int) {
        until[pitch] = nowNs() + durationNs
    }

    /** The keys still lit; those that are not are forgotten. */
    fun lit(): Set<Int> {
        if (until.isEmpty()) return emptySet()
        val now = nowNs()
        until.values.removeIf { it <= now }
        return if (until.isEmpty()) emptySet() else HashSet(until.keys)
    }
}
