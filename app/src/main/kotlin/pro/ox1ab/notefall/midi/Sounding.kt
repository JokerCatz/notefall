package pro.ox1ab.notefall.midi

private const val NOTE_ON = 0x90
private const val NOTE_OFF = 0x80
private const val CONTROL_CHANGE = 0xB0
private const val SUSTAIN = 64

/**
 * What a link has left sounding on the piano, by what it sent: the pitches turned on and whether
 * the pedal was last pressed. Safe to use from any thread.
 */
class Sounding {
    private val pitches = LinkedHashSet<Int>()
    private var pedal = false

    /** The latest timestamp of anything sent: a release must not be due before it. */
    var latestAtNs = 0L
        @Synchronized get
        private set

    @Synchronized
    fun sent(status: Int, data1: Int, data2: Int, atNs: Long) {
        latestAtNs = maxOf(latestAtNs, atNs)
        when (status and 0xF0) {
            NOTE_ON -> if (data2 > 0) pitches.add(data1) else pitches.remove(data1)
            NOTE_OFF -> pitches.remove(data1)
            CONTROL_CHANGE -> if (data1 == SUSTAIN) pedal = data2 > 0
        }
    }

    /** The messages, as status and two data bytes, that would end all of it. */
    @Synchronized
    fun releases(): List<Triple<Int, Int, Int>> {
        val out = pitches.map { Triple(NOTE_OFF, it, 0) }
        return if (pedal) out + Triple(CONTROL_CHANGE, SUSTAIN, 0) else out
    }

    @Synchronized
    fun clear() {
        pitches.clear()
        pedal = false
        latestAtNs = 0
    }
}
