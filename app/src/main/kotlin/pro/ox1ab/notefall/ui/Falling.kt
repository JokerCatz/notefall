package pro.ox1ab.notefall.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pro.ox1ab.notefall.play.Role
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.play.Session
import pro.ox1ab.notefall.practice.Mark
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Part

/**
 * Where notes lie in a view [heightPx] high: time runs upwards at [pxPerSecond] from the bottom
 * edge, which is now. Across, a note takes its key of [keyboard].
 */
class FallingGeometry(
    val keyboard: KeyboardLayout,
    val heightPx: Float,
    val pxPerSecond: Float,
    private val longest: LongestNote = LongestNote(),
) {
    /** y of the note's end. */
    fun top(note: Note, nowUs: Long): Float = y(note.startUs + note.durationUs, nowUs)

    /** y of the note's start; `heightPx` when it starts now. */
    fun bottom(note: Note, nowUs: Long): Float = y(note.startUs, nowUs)

    /** y of a moment of the song. */
    fun y(us: Long, nowUs: Long): Float = heightPx - (us - nowUs) * pxPerSecond / 1_000_000f

    /** How much song time the view shows. */
    val spanUs: Long = (heightPx * 1_000_000.0 / pxPerSecond).toLong()

    /** Indices into `song.notes` that may be on screen. */
    fun visible(arr: Arrangement, nowUs: Long): IntRange {
        return arr.firstIndexAtOrAfter(nowUs - longest.of(arr)) until arr.firstIndexAtOrAfter(nowUs + spanUs)
    }
}

/** How far back from a moment a note still sounding then can have started; kept per arrangement. */
class LongestNote {
    private var measured: Arrangement? = null
    private var us = 0L

    fun of(arr: Arrangement): Long {
        if (measured !== arr) {
            us = arr.song.notes.maxOfOrNull { it.durationUs } ?: 0L
            measured = arr
        }
        return us
    }
}

private val RIGHT_COLOUR = Color(0xFF4AA3FF)
private val LEFT_COLOUR = Color(0xFFFF9D3C)
private val BACKING_COLOUR = Color.Gray
private const val BACKING_ALPHA = 0.5f
private const val MUTE_ALPHA = 0.3f
private val C_GUIDE = Color.White.copy(alpha = 0.08f)
private val MEASURE_LINE = Color.White.copy(alpha = 0.18f)
private val MEASURE_NUMBER = TextStyle(color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)

internal fun partColour(part: Part): Color = when (part) {
    Part.RIGHT -> RIGHT_COLOUR
    Part.LEFT -> LEFT_COLOUR
    Part.BACKING -> BACKING_COLOUR
}

private val PERFECT_COLOUR = Color(0xFF2EE05A)
private val GOOD_COLOUR = Color(0xFFB6E02E)
private val MISSED_COLOUR = Color(0xFFFF4D4D)

/** The colour that says how a note went; null while it still has its part's colour. */
internal fun markColour(mark: Mark): Color? = when (mark) {
    Mark.PENDING -> null
    Mark.PERFECT -> PERFECT_COLOUR
    Mark.GOOD -> GOOD_COLOUR
    Mark.MISSED -> MISSED_COLOUR
}

/** The colour of a note of [part] that went as [mark]; only the player's notes have marks. */
internal fun noteColour(mark: Mark, part: Part): Color = markColour(mark) ?: partColour(part)

/** The marks of the notes in view, read once a frame. */
internal class VisibleMarks {
    private var marks = arrayOf<Mark>()
    private var first = 0

    fun read(session: Session, notes: IntRange) {
        val count = maxOf(0, notes.last - notes.first + 1)
        if (marks.size < count) marks = Array(count * 2) { Mark.PENDING }
        first = notes.first
        session.marksInto(notes.first, notes.first + count, marks)
    }

    /** [index] must be one of the notes last read. */
    operator fun get(index: Int): Mark = marks[index - first]
}

/** How strongly a note of [part] is drawn: fainter for the backing, faintest for a muted part. */
internal fun partAlpha(part: Part, roles: Roles): Float = when {
    roles.of(part) == Role.MUTE -> MUTE_ALPHA
    part == Part.BACKING -> BACKING_ALPHA
    else -> 1f
}

/** The falling notes of [session]'s song, redrawn every frame. Its width is the keyboard's. */
@Composable
fun Falling(session: Session, modifier: Modifier) {
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(session) {
        while (true) withFrameNanos { frame.longValue = it }
    }
    val measurer = rememberTextMeasurer()
    val speed = App.scrollSpeed
    // Laid out once for each measure that comes into view.
    val labels = remember(measurer, session.arr) { HashMap<Int, TextLayoutResult>() }
    val cache = remember(session.arr) { GeometryCache() }
    val marks = remember(session) { VisibleMarks() }
    Canvas(modifier.clipToBounds()) {
        frame.longValue // read here, so that a new frame only draws again
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val geometry = cache.of(size.width, size.height, speed)
        val arr = session.arr
        val now = session.positionUs
        val roles = session.roles

        for (key in geometry.keyboard.keys) {
            if (key.pitch % 12 == 0) drawLine(C_GUIDE, Offset(key.left, 0f), Offset(key.left, size.height), 2f)
        }

        val measures = arr.song.measures
        var first = measures.binarySearchBy(now) { it.startUs }
        if (first < 0) first = -first - 1
        for (i in first until measures.size) {
            val y = geometry.y(measures[i].startUs, now)
            if (y < 0f) break
            drawLine(MEASURE_LINE, Offset(0f, y), Offset(size.width, y), 2f)
            val number = measures[i].number
            val label = labels.getOrPut(number) { measurer.measure("$number", MEASURE_NUMBER) }
            drawText(label, topLeft = Offset(8f, y - label.size.height))
        }

        val radius = CornerRadius(4.dp.toPx())
        val visible = geometry.visible(arr, now)
        marks.read(session, visible)
        // Black keys' bars last: they are narrower and lie over their neighbours'.
        for (pass in 0..1) {
            val black = pass == 1
            for (i in visible) {
                val note = arr.song.notes[i]
                val key = geometry.keyboard.key(note.pitch) ?: continue
                if (key.black != black) continue
                val top = geometry.top(note, now)
                val bottom = geometry.bottom(note, now)
                if (top >= size.height || bottom <= 0f) continue
                val part = arr.parts[i]
                val colour = noteColour(marks[i], part)
                val alpha = partAlpha(part, roles)
                drawRoundRect(
                    color = colour,
                    topLeft = Offset(key.left + 1f, top),
                    // A very short note must still be seen; a gap below separates repeated notes.
                    size = Size(key.right - key.left - 2f, maxOf(bottom - top - 2f, 4f)),
                    cornerRadius = radius,
                    alpha = alpha,
                )
            }
        }
    }
}

/** Keeps the geometry while the view's size stays the same, and the longest note through changes of size. */
private class GeometryCache {
    private val longest = LongestNote()
    private var geometry: FallingGeometry? = null

    fun of(widthPx: Float, heightPx: Float, speed: Float): FallingGeometry {
        val pxPerSecond = heightPx * speed
        geometry?.let {
            if (it.keyboard.widthPx == widthPx && it.heightPx == heightPx && it.pxPerSecond == pxPerSecond) return it
        }
        val keyboard = KeyboardLayout(widthPx, heightPx)
        return FallingGeometry(keyboard, heightPx, pxPerSecond, longest).also { geometry = it }
    }
}
