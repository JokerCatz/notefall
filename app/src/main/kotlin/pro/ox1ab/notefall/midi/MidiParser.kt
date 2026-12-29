package pro.ox1ab.notefall.midi

/**
 * Splits a MIDI byte stream into channel messages. Handles running status and messages cut
 * between two [feed] calls; skips real-time bytes, SysEx and system common messages.
 * Messages with one data byte are reported with data2 = 0. Not thread-safe.
 */
class MidiParser(private val out: (status: Int, data1: Int, data2: Int) -> Unit) {
    /** The channel status in force; 0 when data bytes are to be dropped. */
    private var status = 0

    /** The first data byte of a two-byte message, or -1. */
    private var first = -1

    fun feed(bytes: ByteArray, offset: Int, count: Int) {
        for (i in offset until offset + count) {
            val b = bytes[i].toInt() and 0xFF
            when {
                b >= 0xF8 -> {} // real time: may come anywhere, changes nothing
                b >= 0x80 -> {
                    // SysEx and system common cancel running status, so their data is dropped.
                    status = if (b < 0xF0) b else 0
                    first = -1
                }
                status == 0 -> {}
                status and 0xE0 == 0xC0 -> out(status, b, 0) // Program Change, Channel Pressure
                first < 0 -> first = b
                else -> {
                    out(status, first, b)
                    first = -1
                }
            }
        }
    }
}
