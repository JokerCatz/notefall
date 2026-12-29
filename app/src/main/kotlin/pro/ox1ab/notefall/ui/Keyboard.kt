package pro.ox1ab.notefall.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import pro.ox1ab.notefall.R

private const val BLACK_WIDTH = 0.6f
private const val BLACK_HEIGHT = 0.62f
private val BLACK_PITCH_CLASSES = setOf(1, 3, 6, 8, 10)

/** Where the keys [low]..[high] lie in a [widthPx] by [heightPx] area, white keys filling the width. */
class KeyboardLayout(val widthPx: Float, val heightPx: Float, val low: Int = 21, val high: Int = 108) {
    data class Key(val pitch: Int, val left: Float, val right: Float, val black: Boolean)

    val keys: List<Key> = run {
        val whites = (low..high).count { it % 12 !in BLACK_PITCH_CLASSES }
        val width = widthPx / whites
        // Multiplied from the index, so that neighbours share an edge and the last one ends at widthPx.
        fun edge(index: Int) = if (index == whites) widthPx else index * width
        var white = 0
        (low..high).map { pitch ->
            if (pitch % 12 in BLACK_PITCH_CLASSES) {
                val centre = edge(white)
                Key(pitch, centre - width * BLACK_WIDTH / 2, centre + width * BLACK_WIDTH / 2, true)
            } else {
                Key(pitch, edge(white), edge(++white), false)
            }
        }
    }

    fun key(pitch: Int): Key? = keys.getOrNull(pitch - low)

    /** The key at a point; black keys win in the upper part of the height. */
    fun pitchAt(x: Float, y: Float): Int? {
        if (x < 0 || x >= widthPx || y < 0 || y >= heightPx) return null
        fun find(black: Boolean) = keys.firstOrNull { it.black == black && x >= it.left && x < it.right }
        val onBlack = if (y < heightPx * BLACK_HEIGHT) find(true) else null
        return (onBlack ?: find(false))?.pitch
    }

    /** The pitch must be one of [keys]. */
    fun centerX(pitch: Int): Float = key(pitch)!!.let { (it.left + it.right) / 2 }
}

/** The choices of keyboard height: how much of the screen's height the play screen's keyboard takes. */
enum class KeyboardSize(@param:StringRes val label: Int, val fraction: Float) {
    SMALL(R.string.keyboard_small, 0.09f),
    MEDIUM(R.string.keyboard_medium, 0.12f),
    LARGE(R.string.keyboard_large, 0.2f),
    ;

    companion object {
        /** The one stored under [name], or the default. */
        fun of(name: String?): KeyboardSize = entries.firstOrNull { it.name == name } ?: MEDIUM
    }
}

/** Turns fingers on keys into presses and releases: a key is down while any finger is on it. */
class TouchKeys(private val onKey: (pitch: Int, down: Boolean) -> Unit) {
    private val fingers = LinkedHashMap<Long, Int>()

    /** The fingers on the screen, on a key or not. */
    private val down = HashSet<Long>()

    /** Fingers that were down at a [releaseAll]: they play nothing until they lift. */
    private val spent = HashSet<Long>()

    /** The finger [id] is down on [pitch], or has slid off the keys. */
    fun move(id: Long, pitch: Int?) {
        down.add(id)
        if (id !in spent) place(id, pitch)
    }

    fun lift(id: Long) {
        place(id, null)
        down.remove(id)
        spent.remove(id)
    }

    private fun place(id: Long, pitch: Int?) {
        val old = fingers[id]
        if (old == pitch) return
        if (old != null) {
            fingers.remove(id)
            if (old !in fingers.values) onKey(old, false)
        }
        if (pitch != null) {
            val already = pitch in fingers.values
            fingers[id] = pitch
            if (!already) onKey(pitch, true)
        }
    }

    fun releaseAll() {
        spent.addAll(down)
        val pitches = fingers.values.distinct()
        fingers.clear()
        for (pitch in pitches) onKey(pitch, false)
    }
}

private val WHITE_KEY = Color(0xFFF2F2F2)
private val BLACK_KEY = Color(0xFF1A1A1A)
private val KEY_EDGE = Color(0xFF555555)
private val ON_PIANO = Color(0xFF1E5BFF)
private val ON_SCREEN = Color(0xFF2EE05A)
private val ON_BOTH = Color(0xFFFFD400)
private val WRONG_KEY = Color(0xFFFF4D4D)
/** How much of the missed colour a missed key takes: fainter than a wrong one. */
private const val MISSED_TINT = 0.45f

/**
 * The colour of the key of [pitch], [idle] when nothing is on it. A wrong key is red whatever else
 * holds it; the tint of a missed one shows only while nothing does.
 */
internal fun keyColour(
    pitch: Int,
    idle: Color,
    piano: Set<Int>,
    mine: Set<Int>,
    wrong: Set<Int>,
    missed: Set<Int>,
): Color = when {
    pitch in wrong -> WRONG_KEY
    pitch in piano && pitch in mine -> ON_BOTH
    pitch in piano -> ON_PIANO
    pitch in mine -> ON_SCREEN
    pitch in missed -> lerp(idle, WRONG_KEY, MISSED_TINT)
    else -> idle
}

/**
 * The keys of [layout], lit for what is held on the [piano] and touched here ([mine]). The caller
 * sizes it to the layout. With [onKey], keys can be played by touch, several at once. Keys in
 * [wrong] and [missed] are coloured as [keyColour] says.
 */
@Composable
fun Keyboard(
    layout: KeyboardLayout,
    piano: Set<Int>,
    mine: Set<Int>,
    modifier: Modifier,
    wrong: Set<Int> = emptySet(),
    missed: Set<Int> = emptySet(),
    onKey: ((pitch: Int, down: Boolean) -> Unit)? = null,
) {
    val listener by rememberUpdatedState(onKey)
    val touches = remember { TouchKeys { pitch, down -> listener?.invoke(pitch, down) } }
    DisposableEffect(layout) { onDispose { touches.releaseAll() } }
    if (onKey != null) {
        // Held keys are let go while the link that sounds them is still open.
        DisposableEffect(touches) {
            val releaser = touches::releaseAll
            App.addReleaser(releaser)
            onDispose { App.removeReleaser(releaser) }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { touches.releaseAll() }
    val touchable = if (onKey == null) {
        Modifier
    } else {
        Modifier.pointerInput(layout) {
            awaitEachGesture {
                do {
                    val event = awaitPointerEvent()
                    for (change in event.changes) {
                        val at = change.position
                        val id = change.id.value
                        if (change.pressed) touches.move(id, layout.pitchAt(at.x, at.y)) else touches.lift(id)
                        change.consume()
                    }
                } while (event.changes.any { it.pressed })
            }
        }
    }
    val measurer = rememberTextMeasurer()
    // The names under the C keys, by pitch: measured once, not at every redraw.
    val labels = remember(measurer, layout) {
        layout.keys.filter { it.pitch % 12 == 0 }.associate {
            it.pitch to measurer.measure("C${it.pitch / 12 - 1}", TextStyle(color = Color.Black, fontSize = 11.sp))
        }
    }
    Canvas(modifier.then(touchable)) {
        fun colour(pitch: Int, idle: Color) = keyColour(pitch, idle, piano, mine, wrong, missed)
        for (key in layout.keys) {
            if (key.black) continue
            val left = Offset(key.left, 0f)
            val size = Size(key.right - key.left, layout.heightPx)
            drawRect(colour(key.pitch, WHITE_KEY), left, size)
            drawLine(KEY_EDGE, left, Offset(key.left, layout.heightPx), strokeWidth = 2f)
            labels[key.pitch]?.let { label ->
                val x = key.left + (size.width - label.size.width) / 2
                drawText(label, topLeft = Offset(x, layout.heightPx - label.size.height - 8f))
            }
        }
        for (key in layout.keys) {
            if (!key.black) continue
            drawRect(
                colour(key.pitch, BLACK_KEY),
                Offset(key.left, 0f),
                Size(key.right - key.left, layout.heightPx * BLACK_HEIGHT),
            )
        }
    }
}
