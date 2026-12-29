package pro.ox1ab.notefall.ui

import kotlin.math.abs
import kotlin.math.sign
import pro.ox1ab.notefall.song.Part
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.TimeSig

enum class Accidental {
    SHARP, FLAT, NATURAL;

    companion object {
        /** The sign that says a note is altered by [alter]: -1, 0 or 1. */
        fun of(alter: Int): Accidental = when {
            alter > 0 -> SHARP
            alter < 0 -> FLAT
            else -> NATURAL
        }
    }
}

/** [step]: diatonic steps above middle C (C4 = 0, D4 = 1, B3 = -1). */
data class StaffPos(val step: Int, val accidental: Accidental?)

/** The letter a pitch is written on, as a [step], and its alteration: -1, 0 or 1. */
data class Spelling(val step: Int, val alter: Int)

/** Where pitches and signs sit on a grand staff, counted in [StaffPos.step]s. */
object Staff {
    val trebleLines = listOf(2, 4, 6, 8, 10) // E4 G4 B4 D5 F5
    val bassLines = listOf(-10, -8, -6, -4, -2) // G2 B2 D3 F3 A3

    /** The pitch class of each letter, C first. */
    private val NATURALS = intArrayOf(0, 2, 4, 5, 7, 9, 11)

    // For each pitch class outside the key, the letter it is written on (C = 0) and its alteration.
    private val SHARP_LETTERS = intArrayOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6)
    private val SHARP_ALTERS = intArrayOf(0, 1, 0, 1, 0, 0, 1, 0, 1, 0, 1, 0)
    private val FLAT_LETTERS = intArrayOf(0, 1, 1, 2, 2, 3, 4, 4, 5, 5, 6, 6)
    private val FLAT_ALTERS = intArrayOf(0, -1, 0, -1, 0, 0, -1, 0, -1, 0, -1, 0)

    // The letters a key signature alters, in the order it gains them: F C G D A E B and B E A D G C F.
    private val SHARPENED = intArrayOf(3, 0, 4, 1, 5, 2, 6)
    private val FLATTENED = intArrayOf(6, 2, 5, 1, 4, 0, 3)

    private val TREBLE_SHARPS = listOf(10, 7, 11, 8, 5, 9, 6)
    private val TREBLE_FLATS = listOf(6, 9, 5, 8, 4, 7, 3)

    /** The bass staff writes its key signature two octaves lower. */
    private const val BASS_SIGNATURE_SHIFT = -14

    /** The alteration the key signature gives the letter of [step]. */
    fun keyAlter(step: Int, fifths: Int): Int {
        val order = if (fifths >= 0) SHARPENED else FLATTENED
        return if (order.indexOf(step.mod(7)) < abs(fifths)) fifths.sign else 0
    }

    /**
     * A pitch of the key is written as the key writes it, E sharp or C flat included; any other as a
     * natural, or else as a sharp in sharp keys and a flat in flat keys.
     */
    fun spell(pitch: Int, fifths: Int): Spelling {
        val pitchClass = pitch.mod(12)
        var letter = -1
        var alter = 0
        for (candidate in 0 until 7) {
            val signed = keyAlter(candidate, fifths)
            if ((NATURALS[candidate] + signed).mod(12) == pitchClass) {
                letter = candidate
                alter = signed
            }
        }
        if (letter < 0) {
            val sharps = fifths >= 0
            letter = (if (sharps) SHARP_LETTERS else FLAT_LETTERS)[pitchClass]
            alter = (if (sharps) SHARP_ALTERS else FLAT_ALTERS)[pitchClass]
        }
        // The octave is the letter's: B sharp 3 sounds as C4.
        return Spelling(((pitch - alter).floorDiv(12) - 5) * 7 + letter, alter)
    }

    /** The place of a note on its own, with the sign it needs under the key signature. */
    fun pos(pitch: Int, fifths: Int): StaffPos {
        val (step, alter) = spell(pitch, fifths)
        return StaffPos(step, if (alter == keyAlter(step, fifths)) null else Accidental.of(alter))
    }

    /** Whether a note of [part] is written on the treble staff. */
    fun treble(part: Part, pitch: Int): Boolean = when (part) {
        Part.RIGHT -> true
        Part.LEFT -> false
        Part.BACKING -> pitch >= 60
    }

    /** The steps of the ledger lines a note at [step] needs on a staff. */
    fun ledgerSteps(step: Int, treble: Boolean): List<Int> = when {
        treble && step >= 12 -> (12..step step 2).toList()
        treble && step <= 0 -> (0 downTo step step 2).toList()
        !treble && step >= 0 -> (0..step step 2).toList()
        !treble && step <= -12 -> (-12 downTo step step 2).toList()
        else -> emptyList()
    }

    /** Where the signature's sharps or flats sit, from left to right. */
    fun keySignatureSteps(fifths: Int, treble: Boolean): List<Int> {
        val steps = (if (fifths >= 0) TREBLE_SHARPS else TREBLE_FLATS).take(abs(fifths))
        return if (treble) steps else steps.map { it + BASS_SIGNATURE_SHIFT }
    }
}

private val COMMON_TIME = TimeSig(0, 4, 4)
private const val DEFAULT_US_PER_QUARTER = 500_000L

/** The key and time signatures of [song], by tick or by song time. */
class Signatures(private val song: Song) {
    private val keyTimes = LongArray(song.keySigs.size) { usOf(song.keySigs[it].tick) }
    private val timeTimes = LongArray(song.timeSigs.size) { usOf(song.timeSigs[it].tick) }

    fun fifthsAtTick(tick: Long): Int {
        val after = song.keySigs.binarySearchBy(tick) { it.tick }
        val index = if (after >= 0) after else -after - 2
        return song.keySigs.getOrNull(index)?.fifths ?: 0
    }

    /** Before the song, as during a count-in, the first ones are in effect. */
    fun fifthsAt(us: Long): Int = song.keySigs.getOrNull(indexAt(keyTimes, us))?.fifths ?: 0

    fun timeAt(us: Long): TimeSig = song.timeSigs.getOrNull(indexAt(timeTimes, us)) ?: COMMON_TIME

    private fun indexAt(times: LongArray, us: Long): Int {
        val found = times.binarySearch(us)
        return if (found >= 0) found else maxOf(0, -found - 2)
    }

    private fun usOf(tick: Long): Long {
        var us = 0L
        var from = 0L
        var perQuarter = DEFAULT_US_PER_QUARTER
        for (tempo in song.tempos) {
            if (tempo.tick >= tick) break
            us += (tempo.tick - from) * perQuarter / song.ppq
            from = tempo.tick
            perQuarter = tempo.usPerQuarter.toLong()
        }
        return us + (tick - from) * perQuarter / song.ppq
    }
}
