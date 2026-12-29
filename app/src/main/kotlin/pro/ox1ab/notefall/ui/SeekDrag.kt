package pro.ox1ab.notefall.ui

/** How to go on playing when the seek bar is let go. */
enum class Resume {
    /** From where the finger let go, at once. */
    NO_COUNT_IN,

    /** The position is outside the loop: playing jumps to its start, counted in as usual. */
    AS_SET,
}

/**
 * Whether the song goes on after a drag on the seek bar. It is paused while the finger is down, and
 * a press of play or pause meanwhile only changes what happens at the release. Main thread only.
 */
class SeekDrag {
    var dragging = false
        private set

    /** The song goes on at the release: until then it counts as playing. */
    var resumes = false
        private set

    /** The finger is down and moved. Returns whether the song is to be paused now. */
    fun start(playing: Boolean): Boolean {
        dragging = true
        resumes = playing
        return playing
    }

    /** Play or pause was pressed. True when the drag has taken it, and nothing is to be started. */
    fun press(): Boolean {
        if (!dragging) return false
        resumes = !resumes
        return true
    }

    /** The app stopped or lost the piano: nothing starts by itself at the release. */
    fun cancel() {
        resumes = false
    }

    /** The finger let go at [atUs] with [loop] set. Null when the song stays paused. */
    fun release(atUs: Long, loop: LongRange?): Resume? {
        val resume = resumes
        dragging = false
        resumes = false
        return when {
            !resume -> null
            loop != null && (atUs < loop.first || atUs >= loop.last) -> Resume.AS_SET
            else -> Resume.NO_COUNT_IN
        }
    }
}
