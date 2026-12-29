package pro.ox1ab.notefall.ui

import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.midi.DemoLink
import pro.ox1ab.notefall.midi.MidiLink
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.play.Session

private const val POLL_MS = 10L

/** Auto play: presses the player's notes on the demo link while the song plays. Debug builds only. */
@Composable
fun AutoPlayButton(session: Session, link: MidiLink, roles: Roles, speed: Double) {
    if (link !is DemoLink) return
    var on by remember(session) { mutableStateOf(false) }
    if (on) {
        Button({ on = false }, Modifier.height(48.dp)) { Text(stringResource(R.string.auto_play)) }
        AutoPlay(session, link, roles, speed)
    } else {
        OutlinedButton({ on = true }, Modifier.height(48.dp)) { Text(stringResource(R.string.auto_play)) }
    }
}

@Composable
private fun AutoPlay(session: Session, piano: DemoLink, roles: Roles, speed: Double) {
    LaunchedEffect(session, piano, roles, speed) {
        val player = AutoPlayer(session.arr, roles, speed)
        fun feed(keys: List<Pair<Int, Boolean>>) {
            for ((pitch, down) in keys) piano.feed(if (down) 0x90 else 0x80, pitch, if (down) 80 else 0)
        }
        try {
            while (true) {
                val pass = session.activeFromUs until (session.loop?.last ?: Long.MAX_VALUE)
                feed(if (session.playing) player.poll(session.positionUs, pass) else player.releaseAll())
                delay(POLL_MS)
            }
        } finally {
            feed(player.releaseAll())
        }
    }
}
