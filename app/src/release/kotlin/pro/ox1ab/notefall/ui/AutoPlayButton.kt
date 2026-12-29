package pro.ox1ab.notefall.ui

import androidx.compose.runtime.Composable
import pro.ox1ab.notefall.midi.MidiLink
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.play.Session

/** Auto play exists in debug builds only. */
@Composable
@Suppress("UNUSED_PARAMETER")
fun AutoPlayButton(session: Session, link: MidiLink, roles: Roles, speed: Double) {
}
