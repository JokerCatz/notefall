package pro.ox1ab.notefall.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement as Spacing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import pro.ox1ab.notefall.play.Session

private const val POSITION_STEP_US = 100_000L
/** The slider's thumb is this wide on either side of the position, so its track is inset by it. */
private val THUMB_HALF = 2.dp
internal val LOOP_COLOUR = Color(0xFFFFD400)

/** A loop being chosen on the seek bar: first its start, then its end. */
internal class Picking(val startUs: Long?)

/**
 * The position, with the loop on it. The song is paused while the finger moves and sought once, when
 * it lets go. While a loop is being chosen, taps go to [onPick] instead.
 */
@Composable
internal fun SeekBar(
    session: Session,
    drag: SeekDrag,
    loop: LongRange?,
    picking: Picking?,
    onPick: (Long) -> Unit,
    modifier: Modifier,
) {
    val duration = session.arr.song.durationUs
    // Where the finger is.
    var dragged by remember(session) { mutableStateOf<Long?>(null) }
    // In tenths of a second, so as not to recompose every frame.
    val position = everyFrame(session) {
        val at = session.positionUs.coerceIn(0, duration)
        if (at == duration) at else at - at % POSITION_STEP_US
    }
    val shown = dragged ?: position
    val pick by rememberUpdatedState(onPick)
    Row(
        modifier,
        horizontalArrangement = Spacing.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(clock(shown))
        Box(Modifier.weight(1f).height(48.dp)) {
            Slider(
                value = if (duration > 0) shown.toFloat() / duration else 0f,
                onValueChange = {
                    if (!drag.dragging && drag.start(session.playing)) session.pause()
                    dragged = (it.toDouble() * duration).toLong()
                },
                onValueChangeFinished = {
                    val at = dragged ?: session.positionUs
                    dragged?.let(session::seek)
                    dragged = null
                    when (drag.release(at, session.loop)) {
                        Resume.NO_COUNT_IN -> session.play(countingIn = false)
                        Resume.AS_SET -> session.play()
                        null -> {}
                    }
                },
                modifier = Modifier.fillMaxWidth().align(Alignment.Center),
            )
            Canvas(Modifier.matchParentSize()) {
                val inset = THUMB_HALF.toPx()
                fun x(us: Long) = inset + (size.width - 2 * inset) * us / maxOf(1L, duration)
                // Below the track, clear of the thumb's line.
                val top = size.height - 8.dp.toPx()
                fun end(us: Long) = drawRect(LOOP_COLOUR, Offset(x(us) - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height))
                picking?.startUs?.let { end(it) }
                if (loop != null) {
                    drawRect(LOOP_COLOUR, Offset(x(loop.first), top), Size(x(loop.last) - x(loop.first), 6.dp.toPx()))
                    end(loop.first)
                    end(loop.last)
                }
            }
            if (picking != null) {
                Box(
                    Modifier.matchParentSize().pointerInput(session) {
                        detectTapGestures {
                            val inset = THUMB_HALF.toPx()
                            val fraction = ((it.x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
                            pick((fraction.toDouble() * duration).toLong())
                        }
                    },
                )
            }
        }
        Text(clock(duration))
    }
}

/** m:ss */
internal fun clock(us: Long): String {
    val seconds = us / 1_000_000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
