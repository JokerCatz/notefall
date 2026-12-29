package pro.ox1ab.notefall.midi

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class LinkState { OFF, SCANNING, CONNECTING, CONNECTED }

/**
 * The connection to the piano: three-byte messages out and in. [send] may be called while the
 * caller holds its own lock, so an implementation must not call [onMessage] while holding a lock
 * that [send] needs.
 */
interface MidiLink {
    val state: StateFlow<LinkState>
    val deviceName: String?
    fun connect()
    fun disconnect()

    /**
     * [atNs] is on the System.nanoTime clock; 0 means now. Messages with equal [atNs] must be
     * delivered in the order sent. Should not throw: report a broken link through [state].
     */
    fun send(status: Int, data1: Int, data2: Int, atNs: Long = 0)

    var onMessage: ((status: Int, data1: Int, data2: Int, atNs: Long) -> Unit)?
}

data class SentMessage(val status: Int, val data1: Int, val data2: Int, val atNs: Long)

/** A link with no piano behind it: it records what is sent, and [feed] plays the piano's side. */
class DemoLink : MidiLink {
    private val mutableState = MutableStateFlow(LinkState.OFF)
    private val messages = ArrayList<SentMessage>()

    override val state: StateFlow<LinkState> = mutableState
    override val deviceName: String? get() = null // the screen names it in the user's language

    @Volatile
    override var onMessage: ((status: Int, data1: Int, data2: Int, atNs: Long) -> Unit)? = null

    /** A copy of everything sent so far, in order. */
    val sent: List<SentMessage> get() = synchronized(messages) { messages.toList() }

    override fun connect() {
        mutableState.value = LinkState.CONNECTED
    }

    override fun disconnect() {
        mutableState.value = LinkState.OFF
    }

    override fun send(status: Int, data1: Int, data2: Int, atNs: Long) {
        synchronized(messages) { messages.add(SentMessage(status, data1, data2, atNs)) }
    }

    fun clear() {
        synchronized(messages) { messages.clear() }
    }

    fun feed(status: Int, data1: Int, data2: Int) {
        onMessage?.invoke(status, data1, data2, System.nanoTime())
    }
}
