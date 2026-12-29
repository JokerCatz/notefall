package pro.ox1ab.notefall.ui

import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement as Spacing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.midi.LinkState
import pro.ox1ab.notefall.play.Role
import pro.ox1ab.notefall.play.Roles
import pro.ox1ab.notefall.play.Session
import pro.ox1ab.notefall.practice.Hit
import pro.ox1ab.notefall.practice.Stats
import pro.ox1ab.notefall.song.Part

private const val TOOLBAR_DP = 64

/** Narrower than this, the toolbar cannot hold every control and a title: some go under More. */
private const val FULL_TOOLBAR_DP = 1180
private const val SEEK_ROW_DP = 56
internal const val STATUS_STRIP_DP = 28
private const val MIN_SPEED = 50
private const val MAX_SPEED = 150
private const val SPEED_STEP = 5
private const val WRONG_FLASH_NS = 300_000_000L
private const val MISS_FLASH_NS = 400_000_000L

/** The height left for the notes on a play screen [screenDp] high. */
internal fun playNoteAreaDp(screenDp: Float, size: KeyboardSize): Float =
    screenDp * (1 - size.fraction) - TOOLBAR_DP - SEEK_ROW_DP - STATUS_STRIP_DP

/** A song falling onto the keyboard or running along the staff, played and practised. */
@Composable
fun PlayScreen(opened: OpenSong, onBack: () -> Unit) {
    val arr = opened.arr
    // What was asked for: a hand with no notes is muted, and is as before when it gets some.
    var wanted by remember(opened) { mutableStateOf(opened.roles) }
    val roles = rolesFor(arr, wanted)
    var choosingParts by remember(opened) { mutableStateOf(false) }
    var speed by remember(opened) { mutableIntStateOf(100) }
    var wait by remember(opened) { mutableStateOf(false) }
    // A session stays with the link it was made on: a switch of link needs a new one.
    val link = App.link
    val session = remember(arr, link) {
        // Only the kind: a message can carry anything.
        Session(arr, App.sessionLink(), onError = { Log.w("Session", "send failed: ${it.javaClass.simpleName}") }).also {
            it.roles = roles
            it.speed = speed / 100.0
            it.countIn = App.countIn
            it.waitMode = wait
        }
    }
    // Keys judged wrong, and keys of notes just missed; written on the link's and pump's threads.
    val wrong = remember(session) { Flashes(WRONG_FLASH_NS) }
    val missed = remember(session) { Flashes(MISS_FLASH_NS) }
    DisposableEffect(session) {
        session.onHit = { pitch, hit -> if (hit == Hit.WRONG) wrong.add(pitch) }
        session.onMiss = missed::add
        onDispose { session.close() }
    }
    val drag = remember(session) { SeekDrag() }
    fun halt() {
        drag.cancel()
        session.pause()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { halt() }
    DisposableEffect(session) {
        val releaser = ::halt
        App.addReleaser(releaser)
        onDispose { App.removeReleaser(releaser) }
    }

    var lost by remember(session) { mutableStateOf(false) }
    LaunchedEffect(session) {
        var was = link.state.value
        link.state.collect {
            if (it == LinkState.CONNECTED) {
                lost = false
            } else if (was == LinkState.CONNECTED) {
                drag.cancel()
                session.linkLost()
                lost = true
            }
            was = it
        }
    }

    var loop by remember(session) { mutableStateOf<LongRange?>(null) }
    var picking by remember(session) { mutableStateOf<Picking?>(null) }
    // The last pass from before the loop was set, which is not one of its rounds.
    val beforeLoop = remember(session) { mutableStateOf<Stats?>(null) }
    fun togglePlay() {
        // During a drag on the seek bar a press only says what happens at its release.
        if (drag.press()) return
        if (session.playing) session.pause() else session.play()
    }

    fun toggleLoop() {
        when {
            picking != null -> picking = null
            loop != null -> {
                session.clearLoop()
                loop = null
            }
            else -> picking = Picking(null)
        }
    }

    fun pick(us: Long) {
        val start = picking?.startUs
        if (start == null) {
            picking = Picking(us)
            return
        }
        beforeLoop.value = session.lastStats
        // At least a microsecond long, so that two taps on one spot take its measure.
        session.setLoop(minOf(start, us), maxOf(start, us, minOf(start, us) + 1))
        loop = session.loop
        picking = null
    }

    val status = status(session, beforeLoop)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val keyboardHeight = maxHeight * App.keyboardSize.fraction
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = with(LocalDensity.current) { keyboardHeight.toPx() }
        val narrow = maxWidth < FULL_TOOLBAR_DP.dp
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(TOOLBAR_DP.dp).padding(horizontal = 16.dp),
                horizontalArrangement = Spacing.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack, Modifier.height(48.dp)) { Text(stringResource(R.string.back)) }
                Text(
                    opened.title,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                PlayButton(session, drag, ::togglePlay)

                val roleWidth = if (narrow) 112.dp else 128.dp
                fun setRoles(next: Roles) {
                    wanted = next
                    session.roles = rolesFor(arr, next)
                }
                RoleButton(R.string.right_hand, roles.right, Part.RIGHT in arr.parts, roleWidth) { setRoles(wanted.copy(right = it)) }
                RoleButton(R.string.left_hand, roles.left, Part.LEFT in arr.parts, roleWidth) { setRoles(wanted.copy(left = it)) }
                RoleButton(R.string.backing, roles.backing, true, roleWidth) { setRoles(wanted.copy(backing = it)) }
                fun chooseParts() {
                    halt()
                    choosingParts = true
                }
                val view = stringResource(if (App.sheetView) R.string.view_sheet else R.string.view_falling)
                val parts = stringResource(R.string.parts)
                fun switchView() {
                    App.sheetView = !App.sheetView
                }
                if (narrow) {
                    MoreMenu(view to ::switchView, parts to ::chooseParts)
                } else {
                    OutlinedButton(
                        ::switchView,
                        Modifier.height(48.dp).width(112.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) { Text(view, maxLines = 1) }
                    OutlinedButton(::chooseParts, Modifier.height(48.dp)) { Text(parts) }
                }
                ConnectionChip()
            }
            Row(
                Modifier.fillMaxWidth().height(SEEK_ROW_DP.dp).padding(horizontal = 16.dp),
                horizontalArrangement = Spacing.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SeekBar(session, drag, loop, picking, ::pick, Modifier.weight(1f))
                val loopModifier = Modifier.height(48.dp)
                if (loop != null || picking != null) {
                    Button(::toggleLoop, loopModifier) { Text(stringResource(R.string.loop)) }
                } else {
                    OutlinedButton(::toggleLoop, loopModifier) { Text(stringResource(R.string.loop)) }
                }
                Text(stringResource(R.string.wait_mode))
                Switch(
                    checked = wait,
                    onCheckedChange = {
                        wait = it
                        session.waitMode = it
                    },
                )

                fun setSpeed(percent: Int) {
                    speed = percent.coerceIn(MIN_SPEED, MAX_SPEED)
                    session.speed = speed / 100.0
                }
                TextButton(onClick = { setSpeed(speed - SPEED_STEP) }, Modifier.height(48.dp)) { Text("−") }
                Text(stringResource(R.string.percent, speed), Modifier.width(48.dp), textAlign = TextAlign.Center)
                TextButton(onClick = { setSpeed(speed + SPEED_STEP) }, Modifier.height(48.dp)) { Text("＋") }

                // Debug builds only; the release source set has nothing here.
                AutoPlayButton(session, link, roles, speed / 100.0)
            }
            // Its own strip, so that it covers no note.
            StatusSigns(status, picking)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val view = Modifier.fillMaxSize().pointerInput(session) { detectTapGestures { togglePlay() } }
                if (App.sheetView) Sheet(session, view) else Falling(session, view)
                if (lost) {
                    Text(
                        stringResource(R.string.piano_disconnected),
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(12.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        textAlign = TextAlign.Center,
                    )
                }
                CountIn(session, Modifier.align(Alignment.Center))
                status.result?.let {
                    ResultCard(
                        it,
                        onAgain = {
                            session.seek(loop?.first ?: 0L)
                            session.play()
                        },
                        onBack = onBack,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
            val layout = remember(widthPx, heightPx) { KeyboardLayout(widthPx, heightPx) }
            PlayKeyboard(session, layout, wrong, missed, Modifier.fillMaxWidth().height(keyboardHeight).background(Color.Black))
        }
    }
    if (choosingParts) {
        PartsDialog(
            arr,
            onDone = {
                choosingParts = false
                // A new arrangement: a new session, from the start.
                App.chooseHands(opened, it)
            },
            onDismiss = { choosingParts = false },
        )
    }
}

/** Reads [read] every frame; recomposes the caller only when the value changes. */
@Composable
internal fun <T> everyFrame(key: Any, read: () -> T): T {
    var value by remember(key) { mutableStateOf(read()) }
    LaunchedEffect(key) {
        while (true) withFrameNanos { value = read() }
    }
    return value
}

@Composable
private fun PlayButton(session: Session, drag: SeekDrag, onClick: () -> Unit) {
    // A song paused for a drag on the seek bar counts as playing: it goes on at release.
    val playing = everyFrame(session) { session.playing || drag.resumes }
    Button(onClick, Modifier.height(48.dp).width(96.dp)) { Text(stringResource(if (playing) R.string.pause else R.string.play)) }
}

/** The controls there is no room for on the toolbar. */
@Composable
private fun MoreMenu(vararg items: Pair<String, () -> Unit>) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, Modifier.height(48.dp)) { Text(stringResource(R.string.more)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((label, action) in items) {
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        open = false
                        action()
                    },
                )
            }
        }
    }
}

/** Cycles through who plays: you, the piano, nobody. */
@Composable
private fun RoleButton(@StringRes part: Int, role: Role, enabled: Boolean, width: Dp, onChange: (Role) -> Unit) {
    val label = when (role) {
        Role.SELF -> R.string.role_self
        Role.PIANO -> R.string.role_piano
        Role.MUTE -> R.string.role_mute
    }
    OutlinedButton(
        onClick = { onChange(Role.entries[(role.ordinal + 1) % Role.entries.size]) },
        // One width for every label, so that the toolbar stays put while cycling.
        Modifier.height(48.dp).width(width),
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) { Text(stringResource(R.string.role_button, stringResource(part), stringResource(label)), textAlign = TextAlign.Center) }
}

/** The keys held on the piano, those the piano is playing for the app, the wrong and the missed. */
@Composable
private fun PlayKeyboard(
    session: Session,
    layout: KeyboardLayout,
    wrongKeys: Flashes,
    missedKeys: Flashes,
    modifier: Modifier,
) {
    val held = everyFrame(session) { session.held }
    val sounding = everyFrame(session) { session.soundingPitches }
    val wrong = everyFrame(session) { wrongKeys.lit() }
    val missed = everyFrame(session) { missedKeys.lit() }
    Keyboard(layout, held, sounding, modifier, wrong = wrong, missed = missed)
}
