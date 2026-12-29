package pro.ox1ab.notefall.practice

import pro.ox1ab.notefall.play.Role
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.song.Arrangement

// The rules are from sightread's src/features/player/player.ts (GPLv3), ported and modified, 2026.
// Upstream: https://github.com/sightread/sightread

enum class Mark { PENDING, PERFECT, GOOD, MISSED }

enum class Hit { PERFECT, GOOD, WRONG }

data class Stats(val perfect: Int, val good: Int, val missed: Int, val wrong: Int, val heldUs: Long) {
    val score: Int get() = perfect * 100 + good * 50 - wrong * 25 + (heldUs / 100_000).toInt()

    val accuracy: Double
        get() {
            val total = perfect + good + missed + wrong
            return if (total == 0) 1.0 else (perfect + good).toDouble() / total
        }
}

private val PIANO_KEYS = 21..108

/** One key to press; [lengthUs] is the longest of the notes written for it. */
private class Strike(val pitch: Int, val startUs: Long, var lengthUs: Long) {
    var mark = Mark.PENDING
}

/** A hit key that is still down. */
private class Down(val sinceUs: Long, val maxUs: Long)

/**
 * Judges the keys pressed against the notes of the SELF parts that start in [fromUs] until [toUs].
 * Notes of one pitch starting together are one press. Times are in song microseconds; the windows
 * are real time, so they stretch with the speed. [reset] starts another pass over the same notes.
 *
 * Not thread-safe; [pro.ox1ab.notefall.play.Session] guards it.
 */
class Judge(arr: Arrangement, roles: Roles, fromUs: Long, toUs: Long) {
    companion object {
        const val PERFECT_US = 50_000L
        const val GOOD_US = 300_000L
    }

    private var fromUs = 0L
    private var toUs = 0L

    /** Every note of the SELF parts, whatever the range; sorted by start time. */
    private val strikes = ArrayList<Strike>()
    private val byNote = HashMap<Int, Strike>()

    /** No strike before this index is PENDING. */
    private var first = 0

    private val down = HashMap<Int, Down>()
    private var perfect = 0
    private var good = 0
    private var missed = 0
    private var wrong = 0
    private var heldUs = 0L

    init {
        val together = HashMap<Pair<Int, Long>, Strike>()
        arr.song.notes.forEachIndexed { i, note ->
            if (roles.of(arr.parts[i]) != Role.SELF || note.pitch !in PIANO_KEYS) {
                return@forEachIndexed
            }
            val strike = together.getOrPut(note.pitch to note.startUs) {
                Strike(note.pitch, note.startUs, note.durationUs).also { strikes += it }
            }
            strike.lengthUs = maxOf(strike.lengthUs, note.durationUs)
            byNote[i] = strike
        }
        reset(fromUs, toUs)
    }

    /** Forgets the pass and judges the notes that start in [fromUs] until [toUs] anew. */
    fun reset(fromUs: Long, toUs: Long) {
        this.fromUs = fromUs
        this.toUs = toUs
        for (i in strikes.indices) strikes[i].mark = Mark.PENDING
        val found = strikes.binarySearch { if (it.startUs < fromUs) -1 else 1 }
        first = -found - 1
        down.clear()
        perfect = 0
        good = 0
        missed = 0
        wrong = 0
        heldUs = 0
    }

    val stats: Stats get() = Stats(perfect, good, missed, wrong, heldUs)

    /** Takes the earliest PENDING note of [pitch] within reach of [songUs]. */
    fun keyDown(pitch: Int, songUs: Long, speed: Double): Hit {
        keyUp(pitch, songUs) // in case the release was lost
        val window = (GOOD_US * speed).toLong()
        var i = first
        while (i < strikes.size) {
            val strike = strikes[i++]
            if (strike.startUs > songUs + window || strike.startUs >= toUs) break
            if (strike.mark != Mark.PENDING || strike.pitch != pitch || strike.startUs < songUs - window) continue
            down[pitch] = Down(songUs, strike.lengthUs)
            return if (kotlin.math.abs(strike.startUs - songUs) <= (PERFECT_US * speed).toLong()) {
                strike.mark = Mark.PERFECT
                perfect++
                Hit.PERFECT
            } else {
                strike.mark = Mark.GOOD
                good++
                Hit.GOOD
            }
        }
        wrong++
        return Hit.WRONG
    }

    fun keyUp(pitch: Int, songUs: Long) {
        val key = down.remove(pitch) ?: return
        heldUs += (songUs - key.sinceUs).coerceIn(0, key.maxUs)
    }

    /**
     * Time is about to stop at [songUs] and may go on from there after going back: counts what the
     * keys have been down, so that only what follows is added at their release.
     */
    fun rest(songUs: Long) {
        for (entry in down) {
            val key = entry.value
            val held = (songUs - key.sinceUs).coerceIn(0, key.maxUs)
            heldUs += held
            entry.setValue(Down(songUs, key.maxUs - held))
        }
    }

    /** Marks MISSED the notes more than the GOOD window late; returns the pitches of those. */
    fun advance(songUs: Long, speed: Double): List<Int> = missBefore(songUs - (GOOD_US * speed).toLong())

    /**
     * Ends the pass at [songUs]: what was not hit is MISSED, and the keys count as released. Returns
     * the pitches of the notes missed here.
     */
    fun finish(songUs: Long): List<Int> {
        val pitches = missBefore(Long.MAX_VALUE)
        for (pitch in down.keys.toList()) keyUp(pitch, songUs)
        return pitches
    }

    /** The start of the earliest note still PENDING, or null. */
    fun waitLimit(): Long? {
        skipJudged()
        return strikes.getOrNull(first)?.startUs?.takeIf { it < toUs }
    }

    /** PENDING also for a note that is not judged. [noteIndex] is into the song's notes. */
    fun mark(noteIndex: Int): Mark =
        byNote[noteIndex]?.takeIf { it.startUs >= fromUs && it.startUs < toUs }?.mark ?: Mark.PENDING

    private fun missBefore(us: Long): List<Int> {
        var pitches: ArrayList<Int>? = null // nothing is allocated while nothing is missed
        while (true) {
            val start = waitLimit()
            if (start == null || start >= us) return pitches ?: emptyList()
            strikes[first].mark = Mark.MISSED
            missed++
            (pitches ?: ArrayList<Int>().also { pitches = it }) += strikes[first].pitch
        }
    }

    private fun skipJudged() {
        while (first < strikes.size && strikes[first].mark != Mark.PENDING) first++
    }
}
