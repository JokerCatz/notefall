package pro.ox1ab.notefall.record

import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Pedal
import pro.ox1ab.notefall.song.Smf
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Tempo
import pro.ox1ab.notefall.song.TimeSig
import pro.ox1ab.notefall.song.Track

private const val PPQ = 480
private const val US_PER_QUARTER = 500_000 // 120 bpm
private const val SUSTAIN = 64
private const val MAX_NS = 30L * 60 * 1_000_000_000
private const val MAX_NOTES = 50_000

/**
 * Turns the messages of a performance into a [Song] of one track. Safe to call from any thread:
 * messages come on the MIDI thread, [start] and [stop] on the UI's.
 */
class Recorder(private val nowNs: () -> Long = System::nanoTime) {
    private class Down(val tick: Long, val velocity: Int)

    var recording: Boolean = false
        @Synchronized get
        private set

    private var startNs = 0L

    /** The time of the first Note On, the song's zero; null until there is one. */
    private var originNs: Long? = null
    private val down = LinkedHashMap<Int, Down>() // by pitch
    private val ends = HashMap<Int, Long>() // tick of each pitch's last release
    private val notes = ArrayList<Note>()
    private val pedals = ArrayList<Pair<Long, Boolean>>() // tick to down

    /** Followed while not recording too: it may be held when the first note comes. */
    private var pedalDown = false

    /** Whether the limit is reached: nothing more is taken in, and it is time to [stop]. */
    val full: Boolean
        @Synchronized get() = recording && (notes.size + down.size >= MAX_NOTES || nowNs() - startNs >= MAX_NS)

    @Synchronized
    fun start() {
        startNs = nowNs()
        originNs = null
        down.clear()
        ends.clear()
        notes.clear()
        pedals.clear()
        recording = true
    }

    /** [atNs] is on the clock of the constructor; 0 means now. The channel does not matter. */
    @Synchronized
    fun onMessage(status: Int, data1: Int, data2: Int, atNs: Long) {
        val at = if (atNs == 0L) nowNs() else atNs
        val kind = status and 0xF0
        when {
            kind == 0x90 && data2 > 0 -> press(data1, data2, at)
            kind == 0x80 || kind == 0x90 -> release(data1, at)
            kind == 0xB0 && data1 == SUSTAIN -> pedal(data2 >= 64, at)
        }
    }

    /** Lets go of every key and the pedal: for a lost link, whose releases never arrive. */
    @Synchronized
    fun releaseAll() {
        val now = nowNs()
        down.keys.toList().forEach { release(it, now) }
        pedal(false, now)
    }

    /** Ends the recording; what is still down ends here. Null when no note was played. */
    fun stop(): Song? {
        val song = synchronized(this) {
            if (!recording) return null
            val end = minOf(nowNs(), startNs + MAX_NS)
            down.keys.toList().forEach { release(it, end) }
            if (pedalDown && originNs != null) pedals += tick(end) to false
            recording = false
            if (notes.isEmpty()) return null
            val sorted = notes.sortedWith(compareBy<Note> { it.startUs }.thenBy { it.pitch })
            Song(
                ppq = PPQ,
                tracks = listOf(Track(0, "Piano", 0)),
                notes = sorted,
                pedals = pedals.sortedBy { it.first }.map { Pedal(us(it.first), it.second) },
                measures = emptyList(), // made by the reading below
                tempos = listOf(Tempo(0, US_PER_QUARTER)),
                timeSigs = listOf(TimeSig(0, 4, 4)),
                keySigs = emptyList(),
                durationUs = sorted.maxOf { it.startUs + it.durationUs },
            )
        }
        // Read back from its own file: what a saved take will be, with the reader's guarantees.
        return Smf.read(Smf.write(song))
    }

    private fun press(pitch: Int, velocity: Int, atNs: Long) {
        // A key already down is the same press reported on a second channel.
        if (!recording || pitch in down || full || atNs - startNs >= MAX_NS) return
        if (originNs == null) {
            originNs = atNs
            if (pedalDown) pedals += 0L to true
        }
        down[pitch] = Down(maxOf(tick(atNs), ends[pitch] ?: 0L), velocity)
    }

    private fun release(pitch: Int, atNs: Long) {
        val note = down.remove(pitch) ?: return
        // At least a tick long.
        val end = maxOf(tick(atNs), note.tick + 1)
        ends[pitch] = end
        notes += Note(pitch, us(note.tick), us(end) - us(note.tick), note.velocity, 0, note.tick)
    }

    private fun pedal(isDown: Boolean, atNs: Long) {
        if (isDown == pedalDown) return
        pedalDown = isDown
        if (recording && originNs != null && atNs - startNs < MAX_NS) pedals += tick(atNs) to isDown
    }

    private fun tick(atNs: Long): Long {
        val us = maxOf(0L, atNs - originNs!!) / 1000
        return (us * PPQ + US_PER_QUARTER / 2) / US_PER_QUARTER
    }

    private fun us(tick: Long): Long = (tick * US_PER_QUARTER + PPQ / 2) / PPQ
}
