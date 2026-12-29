package pro.ox1ab.notefall.play

import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Part

/** Who plays a part: the user, the piano on the app's command, or nobody. */
enum class Role { SELF, PIANO, MUTE }

data class Roles(val right: Role = Role.SELF, val left: Role = Role.SELF, val backing: Role = Role.PIANO) {
    fun of(part: Part): Role = when (part) {
        Part.RIGHT -> right
        Part.LEFT -> left
        Part.BACKING -> backing
    }
}

/** A three-byte MIDI message on channel 1, at [timeUs] in song time. */
data class MidiEvent(val timeUs: Long, val status: Int, val data1: Int, val data2: Int)

private const val NOTE_ON = 0x90
private const val NOTE_OFF = 0x80
private const val CONTROL_CHANGE = 0xB0
private const val SUSTAIN = 64
private val PIANO_KEYS = 21..108

// Order of events at the same time.
private const val OFF_FIRST = 0
private const val PEDAL_SECOND = 1
private const val ON_THIRD = 2
private const val OFF_OF_ZERO_LENGTH = 3

private class Ranked(val rank: Int, val event: MidiEvent)

/**
 * What the app sends to play the parts given to the piano, sorted by time; at equal times
 * Note Offs come first, then the pedal, then Note Ons.
 */
fun pianoEvents(arr: Arrangement, roles: Roles): List<MidiEvent> {
    val out = ArrayList<Ranked>()
    arr.song.notes
        .filterIndexed { i, note -> roles.of(arr.parts[i]) == Role.PIANO && note.pitch in PIANO_KEYS }
        .groupBy { it.pitch }
        .forEach { (pitch, notes) -> addKey(out, pitch, notes) }
    if (roles.right == Role.PIANO || roles.left == Role.PIANO) {
        arr.song.pedals.forEach {
            val value = if (it.down) 127 else 0
            out += Ranked(PEDAL_SECOND, MidiEvent(it.timeUs, CONTROL_CHANGE, SUSTAIN, value))
        }
    }
    return out.sortedWith(compareBy<Ranked> { it.event.timeUs }.thenBy { it.rank }).map { it.event }
}

/**
 * One key can only be down once. A note starting while the key sounds releases and strikes it
 * again, and the last release waits for the latest end. Notes starting together are one strike.
 * [notes] all have [pitch] and are sorted by start.
 */
private fun addKey(out: MutableList<Ranked>, pitch: Int, notes: List<Note>) {
    val strikes = notes.groupBy { it.startUs }.values.toList()
    var soundsUntil = 0L
    strikes.forEachIndexed { i, together ->
        val start = together.first().startUs
        val velocity = together.maxOf { it.velocity }.coerceAtLeast(1)
        soundsUntil = maxOf(soundsUntil, together.maxOf { it.startUs + it.durationUs })
        val nextStart = strikes.getOrNull(i + 1)?.first()?.startUs ?: Long.MAX_VALUE
        val release = minOf(soundsUntil, nextStart)
        out += Ranked(ON_THIRD, MidiEvent(start, NOTE_ON, pitch, velocity))
        val rank = if (release == start) OFF_OF_ZERO_LENGTH else OFF_FIRST
        out += Ranked(rank, MidiEvent(release, NOTE_OFF, pitch, 0))
    }
}
