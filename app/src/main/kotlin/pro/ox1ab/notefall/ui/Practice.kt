package pro.ox1ab.notefall.ui

import androidx.compose.foundation.layout.Arrangement as Spacing
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.play.Role
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.play.Session
import pro.ox1ab.notefall.practice.Stats
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Part
import pro.ox1ab.notefall.song.Song

/** How often the counts and the other practice signs are looked at. */
private const val STATUS_MS = 100L

private val Stats.judged: Int get() = perfect + good + missed + wrong

private val Stats.percent: Int get() = (accuracy * 100).toInt() // rounded down: 100% means no fault

/** [wanted], with a hand that has no notes muted: it must not be judged, nor take the pedal. */
fun rolesFor(arr: Arrangement, wanted: Roles): Roles = wanted.copy(
    right = if (Part.RIGHT in arr.parts) wanted.right else Role.MUTE,
    left = if (Part.LEFT in arr.parts) wanted.left else Role.MUTE,
)

/**
 * The beats left of the count-in to [activeFromUs] at [positionUs], by the tempo and time
 * signature there; null when the count-in is over.
 */
fun countInBeats(song: Song, activeFromUs: Long, positionUs: Long): Int? {
    val left = activeFromUs - positionUs
    if (left <= 0) return null
    val tick = (song.measures.lastOrNull { it.startUs <= activeFromUs } ?: song.measures.first()).startTick
    val tempo = song.tempos.lastOrNull { it.tick <= tick }?.usPerQuarter ?: 500_000
    val beatUs = tempo * 4L / (song.timeSigs.lastOrNull { it.tick <= tick }?.denominator ?: 4)
    return ((left + beatUs - 1) / beatUs).toInt()
}

/** What the practice signs show: the pass so far, a loop's last round, and the song's result. */
internal data class Status(
    val stats: Stats? = null,
    val lastRound: Stats? = null,
    val waiting: Boolean = false,
    val result: Stats? = null,
)

@Composable
internal fun status(session: Session, beforeLoop: MutableState<Stats?>): Status {
    var status by remember(session) { mutableStateOf(Status()) }
    LaunchedEffect(session) {
        var position: Long? = null
        while (true) {
            val before = position
            val now = session.positionUs
            position = now
            val stats = session.stats()
            // Before the stats of the last pass: an end seen after them would show an older one's.
            val over = session.ended && !session.playing
            val last = session.lastStats?.takeIf { stats != null && it.judged > 0 }
            status = Status(
                stats = stats,
                lastRound = last?.takeIf { session.loop != null && it !== beforeLoop.value },
                // Playing and not moving: the clock is held at a note.
                waiting = session.waitMode && session.playing && now == before,
                result = last?.takeIf { over },
            )
            delay(STATUS_MS)
        }
    }
    return status
}

@Composable
internal fun StatusSigns(status: Status, picking: Picking?) {
    Row(
        Modifier.fillMaxWidth().height(STATUS_STRIP_DP.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Spacing.spacedBy(24.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (picking != null) {
            val hint = if (picking.startUs == null) R.string.loop_pick_start else R.string.loop_pick_end
            Text(stringResource(hint), color = LOOP_COLOUR)
        }
        if (status.waiting) Text(stringResource(R.string.waiting_for_you), color = LOOP_COLOUR)
        status.lastRound?.let { Text(stringResource(R.string.last_round, it.score, it.percent)) }
        status.stats?.let { Text(stringResource(R.string.hit_counts, it.perfect, it.good, it.missed, it.wrong)) }
    }
}

/** The beats left before the song goes on. */
@Composable
internal fun CountIn(session: Session, modifier: Modifier) {
    val beats = everyFrame(session) {
        if (session.playing) countInBeats(session.arr.song, session.activeFromUs, session.positionUs) else null
    }
    if (beats != null) Text("$beats", modifier, color = Color.White, fontSize = 160.sp)
}

@Composable
internal fun ResultCard(stats: Stats, onAgain: () -> Unit, onBack: () -> Unit, modifier: Modifier) {
    Card(modifier.width(360.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            verticalArrangement = Spacing.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.score, stats.score), style = MaterialTheme.typography.displaySmall)
            Text(stringResource(R.string.accuracy, stats.percent), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.hit_counts, stats.perfect, stats.good, stats.missed, stats.wrong))
            Row(horizontalArrangement = Spacing.spacedBy(16.dp)) {
                Button(onAgain, Modifier.height(48.dp)) { Text(stringResource(R.string.again)) }
                OutlinedButton(onBack, Modifier.height(48.dp)) { Text(stringResource(R.string.back)) }
            }
        }
    }
}
