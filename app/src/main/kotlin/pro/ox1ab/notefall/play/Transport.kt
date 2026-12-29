package pro.ox1ab.notefall.play

/**
 * The playback clock: song microseconds advancing at [speed] times the pace of [nowNs].
 * Not thread-safe; [Session] guards it.
 */
class Transport(private val nowNs: () -> Long) {
    /** Position at [anchorNs]. */
    private var baseUs = 0L
    private var anchorNs = 0L

    /** 0.25..2.0; changing it keeps the position. */
    var speed = 1.0
        set(value) {
            rebase()
            field = value.coerceIn(0.25, 2.0)
        }

    /** The position never passes this while set; time spent held there is not made up. */
    var limitUs: Long? = null
        set(value) {
            rebase()
            field = value
        }

    var playing = false
        private set

    /** May be negative during a count-in. */
    fun positionUs(): Long {
        val elapsed = if (playing) ((nowNs() - anchorNs) * speed / 1000).toLong() else 0L
        val position = baseUs + elapsed
        return limitUs?.let { minOf(position, it) } ?: position
    }

    fun play() {
        if (playing) return
        anchorNs = nowNs()
        playing = true
    }

    fun pause() {
        rebase()
        playing = false
    }

    fun seek(us: Long) {
        baseUs = us
        anchorNs = nowNs()
    }

    private fun rebase() {
        seek(positionUs())
    }
}
