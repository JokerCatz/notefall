package pro.ox1ab.notefall.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val WINDOW_NS = 6_000_000_000L
private const val MAX_BARS = 1000

private val PIANO_BAR = Color(0xFF4A7DFF)
private val SCREEN_BAR = Color(0xFF2EE05A)
private val C_LINE = Color.White.copy(alpha = 0.08f)

/** A key held from [startNs] to [endNs], null while it is still down; [mine] if touched here. */
data class RisingBar(val pitch: Int, val mine: Boolean, val startNs: Long, val endNs: Long?)

/** What was played in the last seconds. Safe to call from any thread; times are System.nanoTime. */
class RisingNotes {
    private val bars = ArrayList<RisingBar>() // oldest first

    @Synchronized
    fun press(pitch: Int, mine: Boolean, atNs: Long) {
        if (open(pitch, mine) >= 0) return
        if (bars.size == MAX_BARS) bars.removeAt(0)
        bars.add(RisingBar(pitch, mine, atNs, null))
    }

    @Synchronized
    fun release(pitch: Int, mine: Boolean, atNs: Long) {
        val i = open(pitch, mine)
        if (i >= 0) bars[i] = bars[i].copy(endNs = atNs)
    }

    @Synchronized
    fun releaseAll(atNs: Long) {
        for (i in bars.indices) if (bars[i].endNs == null) bars[i] = bars[i].copy(endNs = atNs)
    }

    /** Whether [read] may still give a bar. */
    val hasBars: Boolean
        @Synchronized get() = bars.isNotEmpty()

    /** Puts the bars still to be shown at [nowNs] in [out] and forgets the older ones. */
    @Synchronized
    fun read(nowNs: Long, out: MutableList<RisingBar>) {
        bars.removeAll { it.endNs != null && nowNs - it.endNs > WINDOW_NS }
        out.clear()
        out.addAll(bars)
    }

    private fun open(pitch: Int, mine: Boolean) =
        bars.indexOfLast { it.pitch == pitch && it.mine == mine && it.endNs == null }
}

/**
 * [notes] as bars rising from the bottom edge, which is now: the falling view upside down, at the
 * speed that view has when it is [fallingHeight] high. Its width is the keyboard's.
 */
@Composable
fun Rising(notes: RisingNotes, fallingHeight: Dp, modifier: Modifier) {
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(notes) {
        // With nothing to show the last picture stays.
        while (true) withFrameNanos { if (notes.hasBars) frame.longValue = it }
    }
    val speed = App.scrollSpeed
    val bars = remember { ArrayList<RisingBar>() }
    Spacer(
        modifier.clipToBounds().drawWithCache {
            // Made again only when the size changes.
            val keyboard = KeyboardLayout(size.width, size.height)
            val pxPerNs = fallingHeight.toPx() * speed / 1e9f
            onDrawBehind {
                frame.longValue // read here, so that a new frame only draws again
                if (size.width <= 0f || size.height <= 0f) return@onDrawBehind
                val now = System.nanoTime()
                for (key in keyboard.keys) {
                    if (key.pitch % 12 == 0) drawLine(C_LINE, Offset(key.left, 0f), Offset(key.left, size.height), 2f)
                }
                notes.read(now, bars)
                val radius = CornerRadius(4.dp.toPx())
                // Black keys' bars last: they are narrower and lie over their neighbours'.
                for (pass in 0..1) {
                    val black = pass == 1
                    for (bar in bars) {
                        val key = keyboard.key(bar.pitch) ?: continue
                        if (key.black != black) continue
                        val top = size.height - maxOf(0L, now - bar.startNs) * pxPerNs
                        val bottom = size.height - maxOf(0L, now - (bar.endNs ?: now)) * pxPerNs
                        if (bottom <= 0f) continue
                        drawRoundRect(
                            color = if (bar.mine) SCREEN_BAR else PIANO_BAR,
                            topLeft = Offset(key.left + 1f, top),
                            // A very short note must still be seen.
                            size = Size(key.right - key.left - 2f, maxOf(bottom - top, 4f)),
                            cornerRadius = radius,
                        )
                    }
                }
            }
        },
    )
}
