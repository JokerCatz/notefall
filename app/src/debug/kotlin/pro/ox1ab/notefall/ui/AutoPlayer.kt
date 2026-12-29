package pro.ox1ab.notefall.ui

import kotlin.random.Random
import pro.ox1ab.notefall.play.Role
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.song.Arrangement

/** How far off its time, in real time, a key is pressed or released. */
private const val JITTER_US = 40_000

/** A key already down is released this long before it is struck again. */
private const val REPEAT_GAP_US = 60_000L

/** When time stands still (wait mode), what is due this soon is pressed now. */
private const val STOPPED_AHEAD_US = 100_000L

/** A position this far behind the last one is a jump back, not rounding. */
private const val BACK_US = 50_000L

/** A press this late was jumped over. */
private const val LATE_US = 200_000L

/**
 * Plays the SELF notes of [arr] like an imperfect player, for seeing the judging without a piano
 * (debug builds only). [poll] it with the position while playing; it answers with the keys to
 * press (true) and release (false).
 */
class AutoPlayer(arr: Arrangement, roles: Roles, speed: Double, random: Random = Random.Default) {
    private class Event(val atUs: Long, val pitch: Int, val down: Boolean, val startUs: Long)

    private val events: List<Event> = run {
        fun jitter() = (random.nextInt(-JITTER_US, JITTER_US + 1) * speed).toLong()
        arr.song.notes
            .filterIndexed { i, note -> roles.of(arr.parts[i]) == Role.SELF && note.pitch in 21..108 }
            .groupBy { it.pitch }
            .flatMap { (pitch, notes) ->
                val strikes = notes.groupBy { it.startUs }.toSortedMap().entries.toList()
                strikes.flatMapIndexed { i, (start, together) ->
                    val next = strikes.getOrNull(i + 1)?.key ?: Long.MAX_VALUE / 2
                    val on = start + jitter()
                    val off = minOf(start + together.maxOf { it.durationUs } + jitter(), next - REPEAT_GAP_US)
                    listOf(Event(on, pitch, true, start), Event(maxOf(off, on + 1), pitch, false, start))
                }
            }
            .sortedBy { it.atUs }
    }

    private val down = LinkedHashSet<Int>()
    private var next = 0
    private var last: Long? = null

    /** Only the notes starting in [pass] are pressed: others would count as wrong keys. */
    fun poll(positionUs: Long, pass: LongRange = 0L..Long.MAX_VALUE): List<Pair<Int, Boolean>> {
        val out = ArrayList<Pair<Int, Boolean>>()
        val before = last
        if (before == null || positionUs < before - BACK_US) {
            out += releaseAll()
            next = events.indexOfFirst { it.atUs >= positionUs - LATE_US }.let { if (it < 0) events.size else it }
        }
        val until = if (positionUs == before) positionUs + STOPPED_AHEAD_US else positionUs
        while (next < events.size && events[next].atUs <= until) {
            val event = events[next++]
            if (event.down) {
                if (event.startUs in pass && event.atUs >= positionUs - LATE_US && down.add(event.pitch)) out += event.pitch to true
            } else if (down.remove(event.pitch)) {
                out += event.pitch to false
            }
        }
        last = positionUs
        return out
    }

    /** Lifts every key still down. */
    fun releaseAll(): List<Pair<Int, Boolean>> {
        val out = down.map { it to false }
        down.clear()
        return out
    }
}
