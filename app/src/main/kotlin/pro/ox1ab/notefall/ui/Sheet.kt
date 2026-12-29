package pro.ox1ab.notefall.ui

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.play.Session
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.TimeSig

/** The staff scrolls this fraction of its width per second for a scroll speed of 1: slower than notes fall. */
const val SHEET_SPEED_FACTOR = 0.5f

/** Notes this far outside the view in time are still drawn: their heads and signs reach into it. */
private const val VISIBLE_MARGIN_US = 500_000L

/**
 * Where notes lie across a view [widthPx] wide: time runs to the right at [pxPerSecond], and now is
 * [nowFraction] of the width from the left.
 */
class SheetGeometry(
    val widthPx: Float,
    val pxPerSecond: Float,
    val nowFraction: Float = 0.2f,
    private val longest: LongestNote = LongestNote(),
) {
    val nowX: Float = widthPx * nowFraction

    fun x(timeUs: Long, nowUs: Long): Float = nowX + (timeUs - nowUs) * pxPerSecond / 1_000_000f

    private val pastUs = (nowX * 1_000_000.0 / pxPerSecond).toLong() + VISIBLE_MARGIN_US
    private val aheadUs = ((widthPx - nowX) * 1_000_000.0 / pxPerSecond).toLong() + VISIBLE_MARGIN_US

    /** Indices into `song.notes` that may be on screen. */
    fun visible(arr: Arrangement, nowUs: Long): IntRange =
        arr.firstIndexAtOrAfter(nowUs - pastUs - longest.of(arr)) until arr.firstIndexAtOrAfter(nowUs + aheadUs)
}

// Sizes, in line spacings. Both staves and four ledger lines above and below, with the gap between
// the staves, are 22 spacings high.
private const val HEIGHT_IN_SPACINGS = 23f

/** Room added between the staves, so that one staff's ledger notes are not read as the other's. */
private const val STAFF_GAP = 4f

/** What is left of the now line: clefs, seven sharps, the time and the sign of a held key. */
private const val LEFT_IN_SPACINGS = 12.5f
private const val HEAD_WIDTH = 1.3f
private const val HEAD_HEIGHT = 0.95f
private const val HEAD_TILT = -20f
private const val LEDGER_HALF = 1f
private const val SIGN_BEFORE_HEAD = 1.25f
private const val SIGN_COLUMN = 1f
private const val BAR_BEFORE_NOTE = 2.1f
private const val CLEF_CENTRE = 1.9f
private const val SIGNATURE_START = 3.6f
private const val SIGNATURE_STEP = 0.75f
private const val TIME_WIDTH = 2.2f
/** The trail leaves from the head's edge: under it, a faint note would show the overlap. */
private const val TRAIL_FROM = 0.6f
private const val TRAIL_START = 0.28f
private const val TRAIL_END = 0.06f
private const val TRAIL_ALPHA = 0.65f

/** y of [step] on one of the staves of a view centred on [middle]. */
private fun stepY(step: Int, treble: Boolean, middle: Float, spacing: Float): Float =
    middle - (step + if (treble) STAFF_GAP else -STAFF_GAP) * spacing / 2

private val STAFF_LINE = Color.White.copy(alpha = 0.35f)
private val BAR_LINE = Color.White.copy(alpha = 0.25f)
private val NOW_LINE = Color.White.copy(alpha = 0.55f)
private val SIGNS = Color.White.copy(alpha = 0.9f)
private val HELD = Color.White
private val BAR_NUMBER = TextStyle(color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)

/** The song of [session] on a grand staff scrolling to the left, redrawn every frame. */
@Composable
fun Sheet(session: Session, modifier: Modifier) {
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(session) {
        while (true) withFrameNanos { frame.longValue = it }
    }
    val measurer = rememberTextMeasurer()
    val speed = App.scrollSpeed
    val background = MaterialTheme.colorScheme.background
    val labels = remember(measurer, session.arr) { HashMap<Int, TextLayoutResult>() }
    val cache = remember(session.arr) { SheetCache(session.arr) }
    Canvas(modifier.clipToBounds()) {
        frame.longValue // read here, so that a new frame only draws again
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val geometry = cache.geometry(size.width, speed)
        val spacing = minOf(size.height / HEIGHT_IN_SPACINGS, geometry.nowX / LEFT_IN_SPACINGS)
        val signs = cache.signs(spacing)
        val middle = size.height / 2
        fun y(step: Int) = stepY(step, step > 0, middle, spacing) // for the staff lines

        val arr = session.arr
        val now = session.positionUs
        val roles = session.roles
        val line = maxOf(1f, spacing / 20)
        val top = y(Staff.trebleLines.last())
        val bottom = y(Staff.bassLines.first())

        for (step in Staff.trebleLines) drawLine(STAFF_LINE, Offset(0f, y(step)), Offset(size.width, y(step)), line)
        for (step in Staff.bassLines) drawLine(STAFF_LINE, Offset(0f, y(step)), Offset(size.width, y(step)), line)

        val measures = arr.song.measures
        var first = measures.binarySearchBy(now - 1_000_000L * 2) { it.startUs }
        if (first < 0) first = -first - 1
        // Bar lines lie before their notes, as in print, so that the heads stay clear of them.
        for (i in maxOf(0, first - 2) until measures.size) {
            val x = geometry.x(measures[i].startUs, now) - BAR_BEFORE_NOTE * spacing
            if (x > size.width) break
            if (x < 0f) continue
            drawLine(BAR_LINE, Offset(x, top), Offset(x, bottom), line * 1.5f)
            val number = measures[i].number
            val label = labels.getOrPut(number) { measurer.measure("$number", BAR_NUMBER) }
            drawText(label, topLeft = Offset(x + 4f, top - label.size.height))
        }

        drawLine(NOW_LINE, Offset(geometry.nowX, top - 2 * spacing), Offset(geometry.nowX, bottom + 2 * spacing), line * 2)
        val fifths = cache.signatures.fifthsAt(now)
        val time = cache.signatures.timeAt(now)
        val timeX = (SIGNATURE_START + abs(fifths) * SIGNATURE_STEP) * spacing
        val stripRight = timeX + TIME_WIDTH * spacing
        drawNotes(session, cache, geometry, signs, spacing, now, roles, stripRight)

        // The clefs and signatures stay put; the notes pass behind them.
        drawRect(background, size = Size(stripRight, size.height))
        for (step in Staff.trebleLines) drawLine(STAFF_LINE, Offset(0f, y(step)), Offset(stripRight, y(step)), line)
        for (step in Staff.bassLines) drawLine(STAFF_LINE, Offset(0f, y(step)), Offset(stripRight, y(step)), line)
        drawLine(STAFF_LINE, Offset(line, top), Offset(line, bottom), line * 2)

        // The G clef reaches 1.4 spacings above its staff, the F clef hangs from the top line.
        draw(signs.gClef, CLEF_CENTRE * spacing, top - 1.4f * spacing, SIGNS)
        draw(signs.fClef, CLEF_CENTRE * spacing, y(Staff.bassLines.last()), SIGNS)
        drawSignature(signs, fifths, treble = true, spacing = spacing, middle = middle)
        drawSignature(signs, fifths, treble = false, spacing = spacing, middle = middle)
        drawTime(signs, time, timeX + TIME_WIDTH * spacing / 2, spacing, middle)

        drawHeld(cache, session.held, signs, geometry.nowX, spacing, fifths, now)
    }
}

private fun DrawScope.drawNotes(
    session: Session,
    cache: SheetCache,
    geometry: SheetGeometry,
    signs: Signs,
    spacing: Float,
    now: Long,
    roles: Roles,
    stripRight: Float,
) {
    val arr = cache.arr
    val visible = geometry.visible(arr, now)
    cache.marks.read(session, visible)
    val middle = size.height / 2
    val line = maxOf(1f, spacing / 14)

    for (i in visible) {
        val placed = cache.note(i)
        if (placed.ledger.isEmpty()) continue
        val x = geometry.x(arr.song.notes[i].startUs, now) + placed.shift * spacing
        if (x + LEDGER_HALF * spacing < stripRight) continue // all of it under the strip
        drawLedger(placed, x, spacing, middle, STAFF_LINE, partAlpha(arr.parts[i], roles), line)
    }
    for (i in visible) {
        val note = arr.song.notes[i]
        val placed = cache.note(i)
        val x = geometry.x(note.startUs, now) + (placed.shift + TRAIL_FROM) * spacing
        // A gap at the end separates repeated notes.
        val length = geometry.x(note.startUs + note.durationUs, now) - x - 0.15f * spacing
        if (length <= 0f || x + length < stripRight) continue
        val part = arr.parts[i]
        translate(x, stepY(placed.step, placed.treble, middle, spacing)) {
            scale(length, spacing, Offset.Zero) {
                drawPath(signs.trail, noteColour(cache.marks[i], part), TRAIL_ALPHA * partAlpha(part, roles))
            }
        }
    }
    for (i in visible) {
        val placed = cache.note(i)
        val start = geometry.x(arr.song.notes[i].startUs, now)
        val x = start + placed.shift * spacing
        if (x + HEAD_WIDTH * spacing / 2 < stripRight) continue // the sign is further left still
        val y = stepY(placed.step, placed.treble, middle, spacing)
        val part = arr.parts[i]
        val colour = noteColour(cache.marks[i], part)
        val alpha = partAlpha(part, roles)
        drawHead(x, y, spacing, colour, alpha)
        placed.accidental?.let {
            // Signs stand before the whole chord, shifted heads or not.
            val signX = start - (SIGN_BEFORE_HEAD + placed.column * SIGN_COLUMN) * spacing
            draw(signs.of(it), signX, y, colour, alpha)
        }
    }
}

/** The keys held on the piano, as hollow heads on the now line. */
private fun DrawScope.drawHeld(
    cache: SheetCache,
    held: Set<Int>,
    signs: Signs,
    nowX: Float,
    spacing: Float,
    fifths: Int,
    now: Long,
) {
    val middle = size.height / 2
    val visible = cache.geometry?.visible(cache.arr, now) ?: IntRange.EMPTY
    for (pitch in held) {
        val treble = heldTreble(cache.arr, visible, pitch, now) ?: (pitch >= 60)
        val placed = cache.key(pitch, fifths, treble)
        val y = stepY(placed.step, placed.treble, middle, spacing)
        drawLedger(placed, nowX, spacing, middle, HELD, 0.8f, maxOf(1f, spacing / 14))
        drawHead(nowX, y, spacing, HELD, 1f, signs.hollow)
        placed.accidental?.let { draw(signs.of(it), nowX - SIGN_BEFORE_HEAD * spacing, y, HELD) }
    }
}

private fun DrawScope.drawLedger(
    placed: Placed,
    x: Float,
    spacing: Float,
    middle: Float,
    colour: Color,
    alpha: Float,
    width: Float,
) {
    for (i in placed.ledger.indices) {
        val y = stepY(placed.ledger[i], placed.treble, middle, spacing)
        val half = LEDGER_HALF * spacing
        drawLine(colour, Offset(x - half, y), Offset(x + half, y), width, alpha = alpha)
    }
}

private fun DrawScope.drawHead(x: Float, y: Float, spacing: Float, colour: Color, alpha: Float, stroke: Stroke? = null) {
    val width = HEAD_WIDTH * spacing
    val height = HEAD_HEIGHT * spacing
    val topLeft = Offset(x - width / 2, y - height / 2)
    rotate(HEAD_TILT, Offset(x, y)) {
        if (stroke == null) {
            drawOval(colour, topLeft, Size(width, height), alpha)
        } else {
            drawOval(colour, topLeft, Size(width, height), alpha, stroke)
        }
    }
}

private fun DrawScope.drawSignature(signs: Signs, fifths: Int, treble: Boolean, spacing: Float, middle: Float) {
    val sign = signs.of(if (fifths > 0) Accidental.SHARP else Accidental.FLAT)
    val steps = Staff.keySignatureSteps(fifths, treble)
    for (i in steps.indices) {
        val x = (SIGNATURE_START + (i + 0.5f) * SIGNATURE_STEP) * spacing
        draw(sign, x, stepY(steps[i], treble, middle, spacing), SIGNS)
    }
}

private fun DrawScope.drawTime(signs: Signs, time: TimeSig, x: Float, spacing: Float, middle: Float) {
    // Each number fills two spaces: centred on the second and the fourth line.
    val top = signs.number(time.numerator)
    val bottom = signs.number(time.denominator)
    draw(top, x, stepY(8, true, middle, spacing), SIGNS)
    draw(bottom, x, stepY(4, true, middle, spacing), SIGNS)
    draw(top, x, stepY(-4, false, middle, spacing), SIGNS)
    draw(bottom, x, stepY(-8, false, middle, spacing), SIGNS)
}

private fun DrawScope.draw(path: Path, x: Float, y: Float, colour: Color, alpha: Float = 1f) {
    translate(x, y) { drawPath(path, colour, alpha) }
}

/**
 * The outlines of text glyphs, sized by their ink so that they sit the same in any font, each with
 * its anchor at the origin; and the other shapes of one line spacing.
 */
private class Signs(val spacing: Float) {
    val gClef = glyph("\uD834\uDD1E", 6.9f, 0f) // U+1D11E
    val fClef = glyph("\uD834\uDD22", 3.3f, 0f) // U+1D122
    private val sharp = glyph("\u266F", 2.7f, 0.5f)
    private val flat = glyph("\u266D", 2.4f, 0.72f) // anchored in its bowl
    private val natural = glyph("\u266E", 2.7f, 0.5f)
    private val numbers = HashMap<Int, Path>()

    val hollow = Stroke(0.18f * spacing)

    /** One long and one spacing high, to be scaled. */
    val trail = Path().apply {
        moveTo(0f, -TRAIL_START)
        lineTo(1f, -TRAIL_END)
        lineTo(1f, TRAIL_END)
        lineTo(0f, TRAIL_START)
        close()
    }

    fun of(accidental: Accidental): Path = when (accidental) {
        Accidental.SHARP -> sharp
        Accidental.FLAT -> flat
        Accidental.NATURAL -> natural
    }

    fun number(value: Int): Path = numbers.getOrPut(value) { glyph("$value", 1.9f, 0.5f) }

    /** [text] [height] spacings high, centred across, with [anchor] of its height above the origin. */
    private fun glyph(text: String, height: Float, anchor: Float): Path {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 100f }
        val path = android.graphics.Path()
        paint.getTextPath(text, 0, text.length, 0f, 0f, path)
        val ink = RectF()
        path.computeBounds(ink, true)
        if (ink.height() > 0f) {
            val scale = height * spacing / ink.height()
            val matrix = Matrix()
            matrix.setTranslate(-ink.centerX(), -ink.top - anchor * ink.height())
            matrix.postScale(scale, scale)
            path.transform(matrix)
        }
        return path.asComposePath()
    }
}

/** A note's or key's place on the staff; [shift] is in line spacings. */
private class Placed(
    val step: Int,
    val treble: Boolean,
    val accidental: Accidental?,
    val shift: Float = 0f,
    val column: Int = 0,
) {
    val ledger: IntArray = Staff.ledgerSteps(step, treble).toIntArray()
}

/** What is kept between frames for one arrangement; each note is placed once, when first seen. */
private class SheetCache(val arr: Arrangement) {
    val signatures = Signatures(arr.song)
    val marks = VisibleMarks()
    private val engraving = Engraving(arr, signatures)
    private val notes = arrayOfNulls<Placed>(arr.song.notes.size)
    private val keys = HashMap<Int, Placed>()
    private val longest = LongestNote()
    var geometry: SheetGeometry? = null
        private set
    private var signs: Signs? = null

    fun note(index: Int): Placed = notes[index] ?: with(engraving) {
        val shift = if (shifted[index]) HEAD_WIDTH else 0f
        Placed(steps[index], treble[index], accidentals[index], shift, signColumns[index])
    }.also { notes[index] = it }

    private fun keyId(pitch: Int, fifths: Int, treble: Boolean) = (pitch * 16 + fifths + 7) * 2 + if (treble) 1 else 0

    /** A key held on the piano, on one of the staves. */
    fun key(pitch: Int, fifths: Int, treble: Boolean): Placed = keys.getOrPut(keyId(pitch, fifths, treble)) {
        val pos = Staff.pos(pitch, fifths)
        Placed(pos.step, treble, pos.accidental)
    }

    fun geometry(widthPx: Float, speed: Float): SheetGeometry {
        val pxPerSecond = widthPx * speed * SHEET_SPEED_FACTOR
        geometry?.let { if (it.widthPx == widthPx && it.pxPerSecond == pxPerSecond) return it }
        return SheetGeometry(widthPx, pxPerSecond, longest = longest).also { geometry = it }
    }

    fun signs(spacing: Float): Signs {
        signs?.let { if (it.spacing == spacing) return it }
        return Signs(spacing).also { signs = it }
    }
}
