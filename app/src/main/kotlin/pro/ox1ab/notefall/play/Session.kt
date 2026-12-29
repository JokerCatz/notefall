package pro.ox1ab.notefall.play

import pro.ox1ab.notefall.midi.MidiLink
import pro.ox1ab.notefall.practice.Hit
import pro.ox1ab.notefall.practice.Judge
import pro.ox1ab.notefall.practice.Mark
import pro.ox1ab.notefall.practice.Stats
import pro.ox1ab.notefall.song.Arrangement

private const val NOTE_ON = 0x90
private const val NOTE_OFF = 0x80
private const val CONTROL_CHANGE = 0xB0
private const val SUSTAIN = 64

/** How far ahead of its time an event is handed to the link, with a timestamp. */
private const val LOOKAHEAD_US = 5_000L

/** How long after the last note playback stops. */
private const val TAIL_US = 1_000_000L

/**
 * Plays [arr] to the piano on [link] and follows the keys pressed there.
 *
 * Everything may be called from any thread. While playing, a thread of its own calls [tick] every
 * millisecond; [pump] is false in tests, which call [tick] themselves.
 */
class Session(
    val arr: Arrangement,
    private val link: MidiLink,
    private val nowNs: () -> Long = System::nanoTime,
    private val pump: Boolean = true,
    /** Told of the first send that fails, under the session's lock. */
    private val onError: (Throwable) -> Unit = {},
) {
    /** Guards all the state below. */
    private val lock = Any()
    private val transport = Transport(nowNs)
    private var events = pianoEvents(arr, Roles())

    /** Index in [events] of the next one to send. */
    private var next = 0

    /** A position arrived at, where a held pedal is still to be pressed; null when there is none. */
    private var chaseUs: Long? = null

    private var errorReported = false

    /** The latest timestamp given to the link; nothing sent after it may be due before it. */
    private var lastAtNs = 0L

    /** Whether the last CC64 sent was a press: only then is the pedal this session's to lift. */
    private var pedalPressed = false

    /** Holds the current pass; null while no part is the player's. */
    private var judge: Judge? = null

    /** Where the current pass began. */
    private var passFromUs = 0L

    /** Pitches newly missed, still to be told to [onMiss]. */
    private val newMisses = ArrayList<Int>()

    private var pumpThread: Thread? = null
    private var closed = false

    var roles: Roles = Roles()
        get() = synchronized(lock) { field }
        set(value) {
            synchronized(lock) {
                if (closed) return
                silence()
                field = value
                events = pianoEvents(arr, value)
                val from = maxOf(transport.positionUs(), activeFromUs)
                next = firstEventAtOrAfter(from)
                chaseUs = from
                // Judged from here, not from [activeFromUs]: what is past must not be waited for.
                transport.limitUs = null
                passFromUs = from
                judge = newJudge(value, from)
                applyLimit()
            }
        }

    var speed: Double
        get() = synchronized(lock) { transport.speed }
        set(value) = synchronized(lock) {
            if (!closed) transport.speed = value
        }

    /** Whether playing starts, and each loop restarts, one measure early without sound. */
    var countIn: Boolean = true
        get() = synchronized(lock) { field }
        set(value) = synchronized(lock) { field = value }

    /**
     * Time stops at each note of the player's until it is pressed, and nothing is missed.
     * The piano's notes of that moment sound when it is.
     */
    var waitMode: Boolean = false
        get() = synchronized(lock) { field }
        set(value) {
            synchronized(lock) {
                if (closed) return
                // What is already past is not gone back for.
                if (value && !field) miss(judge?.advance(maxOf(transport.positionUs(), activeFromUs), 0.0))
                field = value
                applyLimit()
            }
            reportMisses()
        }

    /** The stats of the last pass that ended, at a loop wrap or the end of the song. */
    var lastStats: Stats? = null
        get() = synchronized(lock) { field }
        private set

    /** The current pass so far; null while no part is the player's. */
    fun stats(): Stats? = synchronized(lock) { judge?.stats }

    /** How the note at [noteIndex] in the song went in the current pass. */
    fun markOf(noteIndex: Int): Mark = synchronized(lock) { judge?.mark(noteIndex) ?: Mark.PENDING }

    /**
     * [markOf] for the notes [from] until [to] of the song, into `out[0]` onwards, under one lock.
     */
    fun marksInto(from: Int, to: Int, out: Array<Mark>): Unit = synchronized(lock) {
        for (i in from until to) out[i - from] = judge?.mark(i) ?: Mark.PENDING
    }

    /** From the loop's start to the position where it wraps, in song microseconds. */
    var loop: LongRange? = null
        get() = synchronized(lock) { field }
        private set

    val playing: Boolean get() = synchronized(lock) { transport.playing }

    val positionUs: Long get() = synchronized(lock) { transport.positionUs() }

    /** Events and judging before this time are skipped (count-in). */
    var activeFromUs: Long = 0
        get() = synchronized(lock) { field }
        private set

    /** The position is more than a second past the song and there is no loop. */
    val ended: Boolean get() = synchronized(lock) { pastEnd(transport.positionUs()) }

    /** Pitches now down on the piano; a snapshot. */
    var held: Set<Int> = emptySet()
        get() = synchronized(lock) { field }
        private set

    /** Pitches this session has turned on and not yet off; a snapshot. */
    var soundingPitches: Set<Int> = emptySet()
        get() = synchronized(lock) { field }
        private set

    /** Called for each key pressed or released on the piano, on the link's thread. */
    @Volatile
    var onKey: ((pitch: Int, down: Boolean, velocity: Int, songUs: Long) -> Unit)? = null

    /** Called for each key press that was judged, after [onKey] and on the same thread. */
    @Volatile
    var onHit: ((pitch: Int, hit: Hit) -> Unit)? = null

    /**
     * Called for each note of the player's that has just become MISSED, with its pitch, on the
     * pump's thread or the caller's, outside the lock.
     */
    @Volatile
    var onMiss: ((pitch: Int) -> Unit)? = null

    init {
        judge = newJudge(roles, 0)
        link.onMessage = { status, data1, data2, _ -> receive(status, data1, data2) }
    }

    /** Sets the loop to the whole measures covering [fromUs]..[toUs]; clears it if that is nothing. */
    fun setLoop(fromUs: Long, toUs: Long): Unit = synchronized(lock) {
        if (closed) return
        val measures = arr.song.measures
        val from = fromUs.coerceIn(0, arr.song.durationUs)
        val to = toUs.coerceIn(0, arr.song.durationUs)
        val start = measures.lastOrNull { it.startUs <= from }?.startUs ?: 0L
        val end = measures.firstOrNull { it.startUs >= to }?.startUs ?: arr.song.durationUs
        changeLoop(if (start < end) start..end else null)
    }

    fun clearLoop() = synchronized(lock) {
        if (!closed) changeLoop(null)
    }

    /** [countingIn] overrides [countIn] for this start only. */
    fun play(countingIn: Boolean = countIn): Unit = synchronized(lock) {
        if (closed || transport.playing) return
        // Paused during a count-in: count in again to the same place.
        val resumeAt = maxOf(transport.positionUs(), activeFromUs)
        var from = resumeAt
        val range = loop
        if (range != null && (from < range.first || from >= range.last)) from = range.first
        if (pastEnd(from)) from = 0
        startAt(from, countingIn)
        // Going on from a pause is the same pass; starting anywhere else is a new one.
        if (from != resumeAt) newPass(from)
        transport.play()
        applyLimit()
        if (pump) startPump()
    }

    fun pause(): Unit = synchronized(lock) {
        if (closed) return
        stop()
        silence()
    }

    fun seek(us: Long): Unit = synchronized(lock) {
        if (closed) return
        silence()
        // No count-in: the position is exactly what was sought, playing or not.
        val target = us.coerceIn(0, arr.song.durationUs)
        landAt(target)
        newPass(target)
        transport.seek(target)
        applyLimit()
    }

    /** Sends what is due, wraps the loop, and pauses at the end. */
    fun tick() {
        synchronized(lock) { advance() }
        reportMisses()
    }

    private fun advance() {
        if (closed || !transport.playing) return
        applyLimit()
        var position = transport.positionUs()
        val range = loop
        if (range != null && position >= range.last) {
            endPass(range.last)
            silence()
            if (!transport.playing) return
            startAt(range.first)
            newPass(range.first)
            applyLimit()
            position = transport.positionUs()
        } else if (pastEnd(position)) {
            endPass(position)
            stop()
            silence()
            return
        }
        if (!waitMode) miss(judge?.advance(position, transport.speed))
        val chase = chaseUs
        if (chase != null && chase <= position + LOOKAHEAD_US) {
            chaseUs = null
            if (pedalHeldAt(chase)) {
                if (!send(CONTROL_CHANGE, SUSTAIN, 127, timestamp(chase - position))) return
            }
        }
        // What is at the loop's end belongs to the measure that is not played.
        val before = range?.last ?: Long.MAX_VALUE
        val waitingAt = transport.limitUs ?: Long.MAX_VALUE
        while (next < events.size) {
            val event = events[next]
            if (event.timeUs > position + LOOKAHEAD_US || event.timeUs >= before) break
            // Strikes at the moment waited for are held back, to sound with the player's.
            if (event.status == NOTE_ON && event.timeUs >= waitingAt) break
            next++
            when (event.status) {
                NOTE_ON -> soundingPitches = soundingPitches + event.data1
                NOTE_OFF -> soundingPitches = soundingPitches - event.data1
            }
            val atNs = timestamp(event.timeUs - position)
            if (!send(event.status, event.data1, event.data2, atNs)) return
        }
    }

    /** Pauses without sending: the piano releases everything itself when the link drops. */
    fun linkLost(): Unit = synchronized(lock) {
        if (!closed) dropLink()
    }

    /** Silences, detaches from the link and ends the session; later calls do nothing. */
    fun close(): Unit = synchronized(lock) {
        if (closed) return
        stop()
        silence()
        link.onMessage = null
        onKey = null
        onHit = null
        onMiss = null
        closed = true
    }

    private fun receive(status: Int, data1: Int, data2: Int) {
        val kind = status and 0xF0
        if (kind != NOTE_ON && kind != NOTE_OFF) return
        val down = kind == NOTE_ON && data2 > 0
        var hit: Hit? = null
        val songUs = synchronized(lock) {
            if (closed) return
            val position = transport.positionUs()
            // A piano in split or dual mode sends one press on two channels.
            if (down == (data1 in held)) return
            held = if (down) held + data1 else held - data1
            hit = judgeKey(data1, down, position)
            position
        }
        // Outside the lock, so that the listener may wait for a thread that is using the session.
        onKey?.invoke(data1, down, if (down) data2 else 0, songUs)
        hit?.let { onHit?.invoke(data1, it) }
    }

    /**
     * Keys count only while playing, and not during a count-in except as an early press of the
     * first notes. Returns how a press went, if it was judged.
     */
    private fun judgeKey(pitch: Int, down: Boolean, positionUs: Long): Hit? {
        val judge = judge ?: return null
        var hit: Hit? = null
        if (!down) {
            judge.keyUp(pitch, positionUs)
        } else if (transport.playing && positionUs >= activeFromUs - (Judge.GOOD_US * transport.speed).toLong()) {
            hit = judge.keyDown(pitch, positionUs, transport.speed)
        }
        applyLimit() // time goes on as soon as the last key of a chord is down
        return hit
    }

    private fun newJudge(roles: Roles, fromUs: Long): Judge? =
        if (roles.right != Role.SELF && roles.left != Role.SELF && roles.backing != Role.SELF) {
            null
        } else {
            Judge(arr, roles, fromUs, judgeEndUs())
        }

    private fun judgeEndUs() = loop?.last ?: (arr.song.durationUs + 1)

    private fun newPass(fromUs: Long) {
        passFromUs = fromUs
        judge?.reset(fromUs, judgeEndUs())
    }

    private fun changeLoop(range: LongRange?) {
        if (range == loop) return
        loop = range
        newPass(maxOf(transport.positionUs(), activeFromUs))
        applyLimit()
    }

    /** Holds the clock at the next note to wait for. */
    private fun applyLimit() {
        val limit = if (waitMode) judge?.waitLimit() else null
        // Only on a change: setting it rebases the clock, which rounds.
        if (limit != transport.limitUs) transport.limitUs = limit
    }

    private fun endPass(positionUs: Long) {
        miss(judge?.finish(positionUs))
        // A loop set behind the position leaves nothing to report.
        if (passFromUs < judgeEndUs()) lastStats = judge?.stats
    }

    /** Moves the clock to play from [us], after the count-in if there is one. */
    private fun startAt(us: Long, countingIn: Boolean = countIn) {
        landAt(us)
        transport.seek(if (countingIn) us - measureLengthUs(us) else us)
    }

    /** Makes [us] the time from which events are sent. */
    private fun landAt(us: Long) {
        activeFromUs = us
        next = firstEventAtOrAfter(us)
        chaseUs = us
        transport.limitUs = null // or it would hold back the seek that follows
    }

    /** Whether the file pressed the pedal before [us] and has not lifted it by then. */
    private fun pedalHeldAt(us: Long): Boolean {
        // [events] has the pedal only when the piano plays a hand.
        val last = events.lastOrNull { it.status == CONTROL_CHANGE && it.timeUs <= us } ?: return false
        // A press exactly at [us] is sent as an event.
        return last.data2 >= 64 && last.timeUs < us
    }

    /** The link timestamp for something [waitUs] of song time ahead. */
    private fun timestamp(waitUs: Long): Long =
        if (waitUs > 0) nowNs() + (waitUs * 1000 / transport.speed).toLong() else 0L

    private fun dropLink() {
        stop()
        for (pitch in held) judge?.keyUp(pitch, transport.positionUs())
        soundingPitches = emptySet()
        pedalPressed = false // the piano lets go of it with the link
        lastAtNs = 0
        held = emptySet() // the releases will never arrive
    }

    private fun stop() {
        transport.pause()
        // In a count-in, playing goes on from [activeFromUs].
        judge?.rest(maxOf(transport.positionUs(), activeFromUs))
        pumpThread = null
    }

    private fun startPump() {
        val thread = Thread({
            while (true) {
                synchronized(lock) {
                    // Checked under the lock, so a stopped pump never sends again.
                    if (pumpThread !== Thread.currentThread()) return@Thread
                    advance()
                }
                reportMisses()
                Thread.sleep(1)
            }
        }, "notefall-pump")
        thread.isDaemon = true
        thread.priority = Thread.MAX_PRIORITY
        pumpThread = thread
        thread.start()
    }

    private fun miss(pitches: List<Int>?) {
        if (!pitches.isNullOrEmpty()) newMisses += pitches
    }

    private fun reportMisses() {
        val pitches = synchronized(lock) {
            if (newMisses.isEmpty()) return
            newMisses.toList().also { newMisses.clear() }
        }
        val listener = onMiss ?: return
        pitches.forEach(listener)
    }

    private fun silence() {
        val pitches = soundingPitches
        soundingPitches = emptySet()
        for (pitch in pitches) if (!send(NOTE_OFF, pitch, 0, 0)) return
        if (pedalPressed) send(CONTROL_CHANGE, SUSTAIN, 0, 0)
    }

    /**
     * Sends, never due earlier than what was sent before: a release must not overtake a Note On
     * that is still waiting for its timestamp. A link that throws is treated as lost, so that
     * nothing escapes to the pump thread; false then.
     */
    private fun send(status: Int, data1: Int, data2: Int, atNs: Long): Boolean {
        val due = if (atNs < lastAtNs && lastAtNs > nowNs()) lastAtNs else atNs
        lastAtNs = maxOf(lastAtNs, due)
        return try {
            link.send(status, data1, data2, due)
            if (status == CONTROL_CHANGE && data1 == SUSTAIN) pedalPressed = data2 > 0
            true
        } catch (e: Exception) {
            if (!errorReported) onError(e)
            errorReported = true
            dropLink()
            false
        }
    }

    private fun pastEnd(positionUs: Long) = loop == null && positionUs > arr.song.durationUs + TAIL_US

    private fun firstEventAtOrAfter(us: Long): Int {
        val index = events.indexOfFirst { it.timeUs >= us }
        return if (index < 0) events.size else index
    }

    /** The length of the measure containing [us], or of the first one before the song starts. */
    private fun measureLengthUs(us: Long): Long {
        val song = arr.song
        val index = song.measures.indexOfLast { it.startUs <= us }.coerceAtLeast(0)
        val measure = song.measures[index]
        val following = song.measures.getOrNull(index + 1)
        if (following != null) return following.startUs - measure.startUs
        // The last bar has no next bar line: take its length from the tempo and time signature.
        val tempo = song.tempos.lastOrNull { it.tick <= measure.startTick }?.usPerQuarter ?: 500_000
        val signature = song.timeSigs.lastOrNull { it.tick <= measure.startTick }
        return tempo * 4L * (signature?.numerator ?: 4) / (signature?.denominator ?: 4)
    }
}
