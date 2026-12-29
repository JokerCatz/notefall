package pro.ox1ab.notefall.song

import kotlin.math.abs

// Hand inference from sightread (GPLv3), ported and modified, 2026: src/features/parsers/utils.ts,
// parserInferHands, pickEnsembleHands and their helpers.
// Upstream: https://github.com/sightread/sightread

enum class Part { RIGHT, LEFT, BACKING }

/** Track indices; null when no track suits that hand. */
data class Hands(val right: Int?, val left: Int?)

/**
 * [hands] with [track] given to [part]. Whoever had that hand goes to the backing, and a track
 * holds one hand at most.
 */
fun assignHand(hands: Hands, track: Int, part: Part): Hands {
    val right = hands.right.takeIf { it != track }
    val left = hands.left.takeIf { it != track }
    return when (part) {
        Part.RIGHT -> Hands(track, left)
        Part.LEFT -> Hands(right, track)
        Part.BACKING -> Hands(right, left)
    }
}

/** A song with every note assigned to a hand or to the backing. */
class Arrangement(val song: Song, val hands: Hands) {
    /** `parts[i]` belongs to `song.notes[i]`. */
    val parts: List<Part> = run {
        val singleTrack = song.notes.distinctBy { it.track }.size == 1
        song.notes.map {
            when {
                singleTrack -> if (it.pitch >= MIDDLE_C) Part.RIGHT else Part.LEFT
                it.track == hands.right -> Part.RIGHT
                it.track == hands.left -> Part.LEFT
                else -> Part.BACKING
            }
        }
    }

    /** Index of the first note starting at [us] or later; `song.notes.size` when there is none. */
    fun firstIndexAtOrAfter(us: Long): Int {
        var low = 0
        var high = song.notes.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (song.notes[middle].startUs < us) low = middle + 1 else high = middle
        }
        return low
    }
}

private const val MIDDLE_C = 60

// Track names that say which hand they are, compared with the name in lower case.
// As in the source, "L.H.", "R.H." and "Student" can therefore never match.
private val LIKELY_LEFT = listOf("bass", "left", "lh", "L.H.")
private val LIKELY_RIGHT = listOf("treble", "lead", "rh", "right", "R.H.", "Student")

fun inferHands(song: Song): Hands {
    val left = song.tracks.firstOrNull { it.name.lowercase() in LIKELY_LEFT }
    val right = song.tracks.firstOrNull { it.name.lowercase() in LIKELY_RIGHT }
    // Library files whose ensemble had no bass line carry only an "RH" track.
    if (left == null) {
        val rh = song.tracks.firstOrNull { it.name.lowercase() == "rh" }
        if (rh != null) return Hands(right = rh.index, left = null)
    }
    if (left != null && right != null) return Hands(right = right.index, left = left.index)

    val pianos = song.tracks.filter { track -> isPiano(track) && song.notes.any { it.track == track.index } }
    val (first, second) = if (pianos.size >= 2) pianos[0].index to pianos[1].index else pickEnsembleHands(song)

    // The higher of the two on average is the right hand.
    fun average(track: Int?) = song.notes.filter { it.track == track }.map { it.pitch }.average() // NaN if none
    return if (average(first) < average(second)) {
        Hands(right = second, left = first)
    } else {
        Hands(right = first, left = second)
    }
}

private fun isPiano(track: Track) = track.name.lowercase().contains("piano") || track.program in 0..6

// A left-hand part must sit below middle C on average.
private const val BASS_MAX_AVG = 60.0

// GM programs that never carry the melody or bass line: timpani, percussive
// instruments and sound effects; pads/atmosphere are excluded for melody only.
private fun isNonPitched(program: Int) = program == 47 || program >= 112

private fun isPadOrFx(program: Int) = program in 88..103

private class PartStats(val id: Int, val average: Double, val mono: Double, val program: Int)

private const val CHORD_WINDOW_US = 30_000L
private const val BIN_US = 100_000L
private const val DOUBLING_WINDOW_US = 120_000L

private fun partStats(song: Song, track: Track): PartStats? {
    val notes = song.notes.filter { it.track == track.index }.sortedBy { it.startUs }
    if (notes.isEmpty()) return null
    // Fraction of onsets that are single notes (melodies are mostly monophonic).
    var onsets = 0
    var singles = 0
    var i = 0
    while (i < notes.size) {
        var j = i + 1
        while (j < notes.size && notes[j].startUs - notes[i].startUs < CHORD_WINDOW_US) j++
        onsets++
        if (j - i == 1) singles++
        i = j
    }
    return PartStats(track.index, notes.map { it.pitch }.average(), singles.toDouble() / onsets, track.program)
}

/**
 * Number of time bins during which each part holds the highest (or lowest) sounding pitch
 * among [parts]. A melody is usually the top voice most of the time; short
 * decorations (celesta sparkles) are on top only briefly.
 */
private fun voiceTime(song: Song, parts: List<PartStats>, top: Boolean): Map<Int, Int> {
    val ids = parts.map { it.id }.toSet()
    val best = HashMap<Long, HashMap<Int, Int>>() // bin -> part -> pitch
    for (note in song.notes) {
        if (note.track !in ids) continue
        val from = note.startUs / BIN_US
        val to = maxOf(from, (note.startUs + note.durationUs + BIN_US - 1) / BIN_US - 1)
        for (bin in from..to) {
            val perPart = best.getOrPut(bin) { HashMap() }
            val previous = perPart[note.track]
            if (previous == null || (if (top) note.pitch > previous else note.pitch < previous)) {
                perPart[note.track] = note.pitch
            }
        }
    }
    val time = HashMap<Int, Int>()
    for (perPart in best.values) {
        val extreme = if (top) perPart.values.max() else perPart.values.min()
        for ((id, pitch) in perPart) {
            if (pitch == extreme) time[id] = (time[id] ?: 0) + 1
        }
    }
    return time
}

private fun melodyRegister(average: Double) = when {
    average < 60 -> maxOf(0.0, 1 - (60 - average) / 12)
    average > 84 -> maxOf(0.0, 1 - (average - 84) / 12)
    else -> 1.0
}

private fun bassRegister(average: Double) = if (average <= 52) 1.0 else maxOf(0.0, 1 - (average - 52) / 12)

/**
 * For arrangements without two piano tracks (GM ensemble MIDIs): the right hand
 * gets the part that is most often the top voice (mostly single notes, in the
 * melody register), the left hand the part most often at the bottom. Timpani,
 * sound effects and (for the melody) pads are skipped.
 */
private fun pickEnsembleHands(song: Song): Pair<Int?, Int?> {
    val parts = song.tracks.mapNotNull { partStats(song, it) }.filter { !isNonPitched(it.program) }
    if (parts.size <= 2) {
        val byHeight = parts.sortedByDescending { it.average }
        return byHeight.getOrNull(0)?.id to byHeight.getOrNull(1)?.takeIf { it.average < BASS_MAX_AVG }?.id
    }

    val melodic = parts.filter { !isPadOrFx(it.program) }
    val pool = melodic.ifEmpty { parts }
    val top = voiceTime(song, pool, top = true)
    val melody = pool.maxBy { (top[it.id] ?: 0) * (0.5 + 0.5 * it.mono) * melodyRegister(it.average) }
    val melodyPart = octaveBelow(song, melody, melodic) ?: melody
    // The left hand needs a part that actually sits low; accompaniment chords in
    // the treble (e.g. accordion under a harmonica tune) would just pile ledger
    // lines onto the bass staff, so then the left hand stays empty.
    val rest = parts.filter { it !== melodyPart && it !== melody && it.average < BASS_MAX_AVG }
    if (rest.isEmpty()) return melodyPart.id to null
    val bottom = voiceTime(song, rest, top = false)
    val bass = rest.maxBy { (bottom[it.id] ?: 0) * bassRegister(it.average) }
    return melodyPart.id to bass.id
}

/**
 * A part doubling [melody] an octave lower, if any; easier to read. Onsets may
 * be offset slightly (echo-style layering), so they match within 0.12s.
 */
private fun octaveBelow(song: Song, melody: PartStats, pool: List<PartStats>): PartStats? {
    val melodyNotes = song.notes.filter { it.track == melody.id }
    return pool.firstOrNull { part ->
        if (part === melody || part.average > melody.average - 9) return@firstOrNull false
        val byPitch = song.notes.filter { it.track == part.id }.groupBy({ it.pitch }, { it.startUs })
        val doubled = melodyNotes.count { note ->
            byPitch[note.pitch - 12].orEmpty().any { abs(it - note.startUs) <= DOUBLING_WINDOW_US }
        }
        doubled >= melodyNotes.size * 0.8
    }
}
