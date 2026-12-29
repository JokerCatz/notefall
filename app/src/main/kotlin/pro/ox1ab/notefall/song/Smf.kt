package pro.ox1ab.notefall.song

import java.io.ByteArrayOutputStream

class SmfException(message: String) : Exception(message)

/** Reads and writes Standard MIDI Files (formats 0 and 1, ticks-per-quarter division). */
object Smf {
    fun read(bytes: ByteArray): Song = try {
        SmfReader(bytes).read()
    } catch (e: SmfException) {
        throw e
    } catch (e: Exception) {
        throw SmfException("malformed MIDI file: $e")
    }

    /**
     * Format 1: a conductor track, then one track per [Song.tracks] entry, everything on channel 1.
     * Pedals go in the first track that has notes.
     */
    fun write(song: Song): ByteArray = SmfWriter(song).write()
}

private const val DEFAULT_TEMPO = 500_000 // 120 bpm
private const val PERCUSSION_CHANNEL = 9
private const val SUSTAIN = 64
private const val MAX_TICK = Int.MAX_VALUE.toLong() // keeps tick * tempo inside a Long
private const val MAX_MEASURES = 100_000

private const val META_NAME = 0x03
private const val META_END = 0x2F
private const val META_TEMPO = 0x51
private const val META_TIME_SIG = 0x58
private const val META_KEY_SIG = 0x59

/** Piecewise conversion between ticks and microseconds over a tempo map. */
private class TempoMap(private val ppq: Int, tempos: List<Tempo>) {
    private val ticks = LongArray(tempos.size) { tempos[it].tick }
    private val rates = LongArray(tempos.size) { tempos[it].usPerQuarter.toLong() }

    // Time at each change, in microseconds * ppq, so rounding never accumulates.
    private val scaled = LongArray(tempos.size)

    init {
        for (i in 1 until tempos.size) scaled[i] = scaled[i - 1] + (ticks[i] - ticks[i - 1]) * rates[i - 1]
    }

    fun us(tick: Long): Long {
        val i = lastAtOrBefore(ticks, tick)
        return (scaled[i] + (tick - ticks[i]) * rates[i] + ppq / 2) / ppq
    }

    fun tick(us: Long): Long {
        val target = us * ppq
        val i = lastAtOrBefore(scaled, target)
        return ticks[i] + (target - scaled[i] + rates[i] / 2) / rates[i]
    }

    private fun lastAtOrBefore(values: LongArray, value: Long): Int {
        val found = values.binarySearch(value)
        return if (found >= 0) found else maxOf(0, -found - 2)
    }
}

private class RawNote(val channel: Int, val pitch: Int, val velocity: Int, val start: Long) {
    var end = start
}

private class RawPedal(val tick: Long, val channel: Int, val down: Boolean)

private class RawTrack {
    var name = ""
    val notes = mutableListOf<RawNote>()
    val pedals = mutableListOf<RawPedal>()
    val programs = mutableListOf<Pair<Int, Int>>() // channel to program, in file order
}

private class SmfReader(private val data: ByteArray) {
    private var pos = 0
    private val tempos = mutableListOf<Tempo>()
    private val timeSigs = mutableListOf<TimeSig>()
    private val keySigs = mutableListOf<KeySig>()

    fun read(): Song {
        if (data.size < 14 || chunkId() != "MThd") fail("no MThd header")
        val headerLength = int32()
        if (headerLength < 6 || headerLength > data.size - pos) fail("bad header length")
        val headerEnd = pos + headerLength.toInt()
        val format = int16()
        int16() // declared track count: the chunks present are what counts
        val ppq = int16()
        if (format > 1) fail("unsupported format $format")
        if (ppq and 0x8000 != 0) fail("SMPTE time division is not supported")
        if (ppq == 0) fail("zero ticks per quarter note")
        pos = headerEnd

        val raw = mutableListOf<RawTrack>()
        while (data.size - pos >= 8) {
            val id = chunkId()
            val length = int32()
            if (length > data.size - pos) fail("chunk runs past the end of the file")
            val end = pos + length.toInt()
            if (id == "MTrk") raw += readTrack(end)
            pos = end
        }
        return build(ppq, format, raw)
    }

    private fun readTrack(end: Int): RawTrack {
        val track = RawTrack()
        val sounding = HashMap<Int, ArrayDeque<RawNote>>() // by channel and pitch, oldest first
        var tick = 0L
        var status = 0
        while (pos < end) {
            tick += varLen(end)
            if (tick > MAX_TICK) fail("track is too long")
            var first = byte(end)
            if (first == 0xFF) {
                val type = byte(end)
                val body = take(varLen(end), end)
                if (type == META_END) break
                meta(track, tick, type, body)
                continue
            }
            if (first == 0xF0 || first == 0xF7) {
                take(varLen(end), end)
                continue
            }
            if (first >= 0xF0) fail("unexpected status byte $first")
            // Running status is kept across meta and SysEx events: some writers rely on it.
            if (first >= 0x80) {
                status = first
                first = byte(end)
            } else if (status == 0) {
                fail("data byte without a status")
            }
            val kind = status and 0xF0
            val channel = status and 0x0F
            val a = first and 0x7F
            val b = if (kind == 0xC0 || kind == 0xD0) 0 else byte(end) and 0x7F
            val key = channel * 128 + a
            when {
                kind == 0x90 && b > 0 -> {
                    val note = RawNote(channel, a, b, tick)
                    track.notes += note
                    sounding.getOrPut(key) { ArrayDeque() }.addLast(note)
                }
                kind == 0x80 || kind == 0x90 -> sounding[key]?.removeFirstOrNull()?.end = tick
                kind == 0xB0 && a == SUSTAIN -> track.pedals += RawPedal(tick, channel, b >= 64)
                kind == 0xC0 -> track.programs += channel to a
            }
        }
        sounding.values.forEach { open -> open.forEach { it.end = tick } }
        return track
    }

    private fun meta(track: RawTrack, tick: Long, type: Int, body: ByteArray) {
        fun at(i: Int) = body[i].toInt() and 0xFF
        when {
            type == META_NAME && track.name.isEmpty() -> track.name = String(body, Charsets.UTF_8).trimEnd('\u0000')
            type == META_TEMPO && body.size >= 3 -> {
                val us = (at(0) shl 16) or (at(1) shl 8) or at(2)
                if (us > 0) tempos += Tempo(tick, us)
            }
            type == META_TIME_SIG && body.size >= 2 -> {
                if (at(0) > 0 && at(1) <= 7) timeSigs += TimeSig(tick, at(0), 1 shl at(1))
            }
            type == META_KEY_SIG && body.size >= 2 -> {
                val fifths = body[0].toInt()
                if (fifths in -7..7) keySigs += KeySig(tick, fifths, at(1) == 1)
            }
        }
    }

    private fun build(ppq: Int, format: Int, raw: List<RawTrack>): Song {
        val tempoList = changes(tempos, Tempo(0, DEFAULT_TEMPO)) { it.tick }
        val timeSigList = changes(timeSigs, TimeSig(0, 4, 4)) { it.tick }
        val keySigList = changes(keySigs, KeySig(0, 0, false)) { it.tick }
        val map = TempoMap(ppq, tempoList)

        // Only tracks that keep a note are listed: percussion is dropped, and with it drum tracks.
        val parts = (if (format == 0) raw.flatMap(::splitByChannel) else raw)
            .filter { part -> part.notes.any { it.channel != PERCUSSION_CHANNEL } }

        val tracks = parts.mapIndexed { index, part ->
            Track(index, part.name, part.programs.firstOrNull()?.second ?: 0)
        }
        val notes = parts.flatMapIndexed { index, part ->
            part.notes.filter { it.channel != PERCUSSION_CHANNEL }.map {
                val start = map.us(it.start)
                Note(it.pitch, start, map.us(it.end) - start, it.velocity, index, it.start)
            }
        }.sortedWith(compareBy<Note> { it.startUs }.thenBy { it.pitch })

        // From the raw tracks, so that pedals in an unlisted track are not lost.
        val pedals = mutableListOf<Pedal>()
        raw.flatMap { it.pedals }
            .filter { it.channel != PERCUSSION_CHANNEL }
            .sortedBy { it.tick }
            .forEach { if (pedals.lastOrNull()?.down != it.down) pedals += Pedal(map.us(it.tick), it.down) }

        val duration = notes.maxOfOrNull { it.startUs + it.durationUs } ?: 0L
        return Song(
            ppq, tracks, notes, pedals, measures(ppq, timeSigList, map, duration),
            tempoList, timeSigList, keySigList, duration,
        )
    }

    private fun splitByChannel(track: RawTrack): List<RawTrack> =
        track.notes.map { it.channel }.distinct().sorted().map { channel ->
            RawTrack().also { part ->
                part.name = track.name
                part.notes += track.notes.filter { it.channel == channel }
                part.programs += track.programs.filter { it.first == channel }
            }
        }

    /** Sorted by tick, the last one at a tick winning, with [default] in force until the first. */
    private fun <T> changes(found: List<T>, default: T, tick: (T) -> Long): List<T> {
        val byTick = sortedMapOf(0L to default)
        found.forEach { byTick[tick(it)] = it }
        return byTick.values.toList()
    }

    private fun measures(ppq: Int, timeSigs: List<TimeSig>, map: TempoMap, durationUs: Long): List<Measure> {
        val measures = mutableListOf<Measure>()
        var tick = 0L
        var sig = 0
        do {
            if (measures.size == MAX_MEASURES) fail("too many measures")
            measures += Measure(measures.size + 1, map.us(tick), tick)
            while (sig + 1 < timeSigs.size && timeSigs[sig + 1].tick <= tick) sig++
            var next = tick + maxOf(1L, ppq * 4L * timeSigs[sig].numerator / timeSigs[sig].denominator)
            // A time signature change starts a new measure, cutting the current one short.
            if (sig + 1 < timeSigs.size) next = minOf(next, timeSigs[sig + 1].tick)
            tick = next
        } while (map.us(tick) < durationUs)
        return measures
    }

    private fun fail(message: String): Nothing = throw SmfException(message)

    private fun byte(end: Int): Int {
        if (pos >= end) fail("event runs past the end of its track")
        return data[pos++].toInt() and 0xFF
    }

    private fun take(length: Long, end: Int): ByteArray {
        if (length > end - pos) fail("event runs past the end of its track")
        val from = pos
        pos += length.toInt()
        return data.copyOfRange(from, pos)
    }

    private fun varLen(end: Int): Long {
        var value = 0L
        repeat(4) {
            val next = byte(end)
            value = (value shl 7) or (next and 0x7F).toLong()
            if (next < 0x80) return value
        }
        fail("variable-length number is too long")
    }

    // The callers of these check that enough bytes remain.
    private fun chunkId(): String = String(data, pos, 4, Charsets.ISO_8859_1).also { pos += 4 }

    private fun int16(): Int = byte(data.size) shl 8 or byte(data.size)

    private fun int32(): Long = int16().toLong() shl 16 or int16().toLong()
}

private class SmfWriter(private val song: Song) {
    /** [order] ranks events that share a tick. */
    private class Event(val tick: Long, val order: Int, val bytes: ByteArray)

    private val map = TempoMap(song.ppq, song.tempos.ifEmpty { listOf(Tempo(0, DEFAULT_TEMPO)) })

    fun write(): ByteArray {
        require(song.notes.all { it.track in song.tracks.indices }) { "a note refers to a missing track" }
        val pedalTrack = song.notes.minOfOrNull { it.track } ?: 0
        val pedals = song.pedals.map {
            event(map.tick(it.timeUs), 1, 0xB0, SUSTAIN, if (it.down) 127 else 0)
        }
        val notes = song.notes.groupBy { it.track }

        val conductor = mutableListOf<Event>()
        song.tempos.forEach {
            val us = it.usPerQuarter
            conductor += meta(it.tick, META_TEMPO, bytes(us shr 16, us shr 8, us))
        }
        song.timeSigs.forEach {
            val power = Integer.numberOfTrailingZeros(it.denominator)
            conductor += meta(it.tick, META_TIME_SIG, bytes(it.numerator, power, 24, 8))
        }
        song.keySigs.forEach { conductor += meta(it.tick, META_KEY_SIG, bytes(it.fifths, if (it.minor) 1 else 0)) }
        if (song.tracks.isEmpty()) conductor += pedals

        val chunks = mutableListOf(chunk("MTrk", trackBody(conductor)))
        for (track in song.tracks) {
            val events = mutableListOf<Event>()
            if (track.name.isNotEmpty()) events += meta(0, META_NAME, track.name.toByteArray(Charsets.UTF_8))
            if (track.program != 0) events += event(0, 0, 0xC0, track.program)
            if (track.index == pedalTrack) events += pedals
            notes[track.index].orEmpty().forEach { note ->
                val start = map.tick(note.startUs)
                val end = map.tick(note.startUs + note.durationUs)
                events += event(start, 2, 0x90, note.pitch, note.velocity.coerceIn(1, 127))
                // Offs go before the ons of the same tick, except the off of a zero-length note.
                events += event(end, if (end > start) 0 else 3, 0x80, note.pitch, 64)
            }
            chunks += chunk("MTrk", trackBody(events))
        }

        val count = chunks.size
        var out = chunk("MThd", bytes(0, 1, count shr 8, count, song.ppq shr 8, song.ppq))
        chunks.forEach { out += it }
        return out
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun event(tick: Long, order: Int, vararg values: Int) = Event(tick, order, bytes(*values))

    private fun meta(tick: Long, type: Int, body: ByteArray) =
        Event(tick, 0, bytes(0xFF, type) + varLen(body.size.toLong()) + body)

    private fun trackBody(events: List<Event>): ByteArray {
        val out = ByteArrayOutputStream()
        var last = 0L
        for (event in events.sortedWith(compareBy<Event> { it.tick }.thenBy { it.order })) {
            out.write(varLen(event.tick - last))
            out.write(event.bytes)
            last = event.tick
        }
        out.write(bytes(0, 0xFF, META_END, 0))
        return out.toByteArray()
    }

    private fun chunk(id: String, body: ByteArray): ByteArray {
        val size = body.size
        return id.toByteArray() + bytes(size shr 24, size shr 16, size shr 8, size) + body
    }

    private fun varLen(value: Long): ByteArray {
        var rest = value
        var out = bytes((rest and 0x7F).toInt())
        while (rest > 0x7F) {
            rest = rest shr 7
            out = bytes((rest and 0x7F).toInt() or 0x80) + out
        }
        return out
    }
}
