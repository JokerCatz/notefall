package pro.ox1ab.notefall.song

data class Note(val pitch: Int, val startUs: Long, val durationUs: Long, val velocity: Int, val track: Int, val startTick: Long)

/** Sustain pedal (CC64): a value of 64 or more is down. */
data class Pedal(val timeUs: Long, val down: Boolean)

/** A bar line; [number] starts at 1. */
data class Measure(val number: Int, val startUs: Long, val startTick: Long)

data class Tempo(val tick: Long, val usPerQuarter: Int)

data class TimeSig(val tick: Long, val numerator: Int, val denominator: Int)

/** [fifths] is -7..7: negative for flats, positive for sharps. */
data class KeySig(val tick: Long, val fifths: Int, val minor: Boolean)

/**
 * A track with at least one note in [Song.notes]. [index] is the position in [Song.tracks];
 * [Note.track] refers to it.
 */
data class Track(val index: Int, val name: String, val program: Int)

data class Song(
    val ppq: Int,
    val tracks: List<Track>,
    /** Sorted by start time, then pitch. Percussion is never here. */
    val notes: List<Note>,
    /** All tracks merged, sorted, without consecutive duplicates. */
    val pedals: List<Pedal>,
    /** Covers 0..[durationUs]; never empty. */
    val measures: List<Measure>,
    val tempos: List<Tempo>,
    val timeSigs: List<TimeSig>,
    val keySigs: List<KeySig>,
    /** End of the last note. */
    val durationUs: Long,
)
