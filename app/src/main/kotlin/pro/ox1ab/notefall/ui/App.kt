package pro.ox1ab.notefall.ui

import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pro.ox1ab.notefall.BuildConfig
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.library.HandsChoices
import pro.ox1ab.notefall.library.KeyValue
import pro.ox1ab.notefall.library.Library
import pro.ox1ab.notefall.library.Shelf
import pro.ox1ab.notefall.midi.BleDevice
import pro.ox1ab.notefall.midi.BleMidiLink
import pro.ox1ab.notefall.midi.DemoLink
import pro.ox1ab.notefall.midi.LinkState
import pro.ox1ab.notefall.midi.MidiLink
import pro.ox1ab.notefall.record.Takes
import pro.ox1ab.notefall.song.Hands
import pro.ox1ab.notefall.update.Updates

typealias MidiListener = (status: Int, data1: Int, data2: Int, atNs: Long) -> Unit

/**
 * Owns the current link's single [MidiLink.onMessage] slot, shares it among any number of
 * listeners, and keeps track of the keys held on the piano.
 */
class Hub(private val scope: CoroutineScope, first: MidiLink) {
    /** Compose state: screens that read it react to a switch. */
    var link: MidiLink by mutableStateOf(first)
        private set

    private val listeners = CopyOnWriteArrayList<MidiListener>()
    private val mutableHeld = MutableStateFlow(emptySet<Int>())
    val held: StateFlow<Set<Int>> = mutableHeld

    private var watch: Job? = null

    /** Whatever holds notes on the piano, to be asked to let go before the link is given up. */
    private val releasers = CopyOnWriteArrayList<() -> Unit>()

    fun addReleaser(releaser: () -> Unit) {
        releasers.add(releaser)
    }

    fun removeReleaser(releaser: () -> Unit) {
        releasers.remove(releaser)
    }

    /** Has every holder release through the still open link, then disconnects it. */
    fun disconnect() {
        release()
        link.disconnect()
    }

    private fun release() {
        if (link.state.value == LinkState.CONNECTED) releasers.forEach { it() }
    }

    init {
        attach(first)
    }

    fun use(next: MidiLink) {
        val old = link
        if (next === old) return
        release()
        watch?.cancel()
        old.onMessage = null
        old.disconnect()
        mutableHeld.value = emptySet()
        link = next
        attach(next)
    }

    fun addListener(listener: MidiListener) {
        listeners.add(listener)
    }

    fun removeListener(listener: MidiListener) {
        listeners.remove(listener)
    }

    /**
     * The current link for a user that wants [MidiLink.onMessage] to itself, such as a Session:
     * what it puts there is one more listener. It stays with this link after a switch.
     */
    fun sessionLink(): MidiLink {
        val under = link
        return object : MidiLink by under {
            override var onMessage: MidiListener? = null
                set(value) {
                    field?.let(::removeListener)
                    field = value
                    value?.let(::addListener)
                }
        }
    }

    private fun attach(to: MidiLink) {
        to.onMessage = ::received
        watch = scope.launch {
            // The releases of a lost link never arrive.
            to.state.collect { if (it != LinkState.CONNECTED) mutableHeld.value = emptySet() }
        }
    }

    /** On the link's thread. */
    private fun received(status: Int, data1: Int, data2: Int, atNs: Long) {
        when (status and 0xF0) {
            0x90 -> mutableHeld.update { if (data2 > 0) it + data1 else it - data1 }
            0x80 -> mutableHeld.update { it - data1 }
        }
        for (listener in listeners) listener(status, data1, data2, atNs)
    }
}

enum class Screen(@param:StringRes val title: Int) {
    LIBRARY(R.string.screen_library),
    FREE(R.string.screen_free),
    SETTINGS(R.string.screen_settings),

    /** Opened from the library. */
    PLAY(R.string.screen_play),
}

private const val PREFS = "notefall"
private const val SHELF_PREFS = "shelf"
private const val HANDS_PREFS = "hands"
private const val PREF_DEMO = "demoLink"
private const val PREF_SCROLL_SPEED = "scrollSpeed"
private const val DEFAULT_SCROLL_SPEED = 0.4f
private const val PREF_SHEET_VIEW = "sheetView"
private const val PREF_COUNT_IN = "countIn"
private const val PREF_KEYBOARD = "keyboardSize"
private const val PREF_USUAL_ADDRESS = "usualAddress"
private const val PREF_USUAL_NAME = "usualName"

internal val TOP_BAR_HEIGHT = 64.dp

/** What to say when a scan did not find the piano; up to Android 11 a BLE scan also needs location on. */
@StringRes
internal fun scanMissedMessage(sdk: Int): Int =
    if (sdk <= Build.VERSION_CODES.R) R.string.scan_missed_location else R.string.scan_missed

/** What outlives the activity: the link to the piano and where the user is. */
object App {
    private var context: Context? = null
    private lateinit var hub: Hub
    private val bluetooth by lazy {
        BleMidiLink(context!!).also {
            it.usual = usualDevice
            it.onUsual = ::remember
            it.onOpenFailed = { device -> toast(context!!, R.string.open_failed, device.label) }
            it.onScanTimeout = { toast(context!!, scanMissedMessage(Build.VERSION.SDK_INT)) }
            it.onScanBroken = { toast(context!!, R.string.scan_unavailable) }
        }
    }
    private val demoLink by lazy { DemoLink() }

    /** The check for a newer version. */
    val updates by lazy { Updates(context!!) }

    /** The saved recordings. */
    val takes by lazy { Takes(File(context!!.filesDir, "takes")) }

    /** The song library, pushed there by tools/push-library.sh. */
    val library by lazy { Library(File(context!!.getExternalFilesDir(null) ?: context!!.filesDir, "library")) }

    /** Recents and favourites. */
    val shelf by lazy { Shelf(stored(SHELF_PREFS)) }

    private val handsChoices by lazy { HandsChoices(stored(HANDS_PREFS)) }

    private fun stored(name: String): KeyValue {
        val stored = context!!.getSharedPreferences(name, Context.MODE_PRIVATE)
        return object : KeyValue {
            override fun get(k: String) = stored.getString(k, null)

            override fun put(k: String, v: String) = stored.edit().putString(k, v).apply()
        }
    }

    var screen by mutableStateOf(Screen.LIBRARY)

    /** What [Screen.PLAY] shows. */
    var opened: OpenSong? by mutableStateOf(null)
        private set

    private var scrollSpeedState by mutableStateOf(DEFAULT_SCROLL_SPEED)

    /** How fast notes fall, in view heights per second. Compose state. */
    var scrollSpeed: Float
        get() = scrollSpeedState
        set(value) {
            scrollSpeedState = value.coerceIn(SCROLL_SPEEDS)
            prefs().edit().putFloat(PREF_SCROLL_SPEED, scrollSpeedState).apply()
        }

    val SCROLL_SPEEDS = 0.2f..1.0f

    private var sheetViewState by mutableStateOf(false)

    /** Whether a song is shown on the staff rather than as falling notes. Compose state. */
    var sheetView: Boolean
        get() = sheetViewState
        set(value) {
            sheetViewState = value
            prefs().edit().putBoolean(PREF_SHEET_VIEW, value).apply()
        }

    private var countInState by mutableStateOf(true)

    /** Whether playing starts one measure early without sound. Compose state. */
    var countIn: Boolean
        get() = countInState
        set(value) {
            countInState = value
            prefs().edit().putBoolean(PREF_COUNT_IN, value).apply()
        }

    private var keyboardSizeState by mutableStateOf(KeyboardSize.MEDIUM)

    /** How tall the play screen's keyboard is. Compose state. */
    var keyboardSize: KeyboardSize
        get() = keyboardSizeState
        set(value) {
            keyboardSizeState = value
            prefs().edit().putString(PREF_KEYBOARD, value.name).apply()
        }

    /** The device connected to last, which the next connection looks for. Compose state. */
    var usualDevice: BleDevice? by mutableStateOf(null)
        private set

    private fun remember(device: BleDevice) {
        usualDevice = device
        prefs().edit().putString(PREF_USUAL_ADDRESS, device.address).putString(PREF_USUAL_NAME, device.name).apply()
    }

    fun forgetUsualDevice() {
        usualDevice = null
        bluetooth.usual = null
        prefs().edit().remove(PREF_USUAL_ADDRESS).remove(PREF_USUAL_NAME).apply()
    }

    /** The devices to choose from, while the Bluetooth link asks; else null. */
    val picking: StateFlow<List<BleDevice>?> get() = bluetooth.picking

    fun chooseDevice(device: BleDevice) = bluetooth.choose(device)

    /** Told by the activity as it starts and stops, but not for a change of configuration. */
    fun setOnScreen(shown: Boolean) = bluetooth.setOnScreen(shown)

    /** Lets go of the piano and asks which device to connect to. */
    fun switchDevice() {
        hub.disconnect()
        bluetooth.pickAnother()
    }

    /** Compose state. */
    val link: MidiLink get() = hub.link

    /** Keys down on the piano. */
    val held: StateFlow<Set<Int>> get() = hub.held

    val demo: Boolean get() = link is DemoLink

    fun init(context: Context) {
        if (this.context != null) return
        this.context = context.applicationContext
        // Before the link is made: it starts with this device.
        usualDevice = prefs().getString(PREF_USUAL_ADDRESS, null)?.let {
            BleDevice(it, prefs().getString(PREF_USUAL_NAME, null).orEmpty())
        }
        val demo = BuildConfig.DEBUG && prefs().getBoolean(PREF_DEMO, false)
        hub = Hub(MainScope(), if (demo) demoLink else bluetooth)
        scrollSpeedState = prefs().getFloat(PREF_SCROLL_SPEED, DEFAULT_SCROLL_SPEED).coerceIn(SCROLL_SPEEDS)
        sheetViewState = prefs().getBoolean(PREF_SHEET_VIEW, false)
        countInState = prefs().getBoolean(PREF_COUNT_IN, true)
        keyboardSizeState = KeyboardSize.of(prefs().getString(PREF_KEYBOARD, null))
        updates.start()
    }

    fun play(song: OpenSong) {
        val tracks = song.arr.song.tracks.mapTo(HashSet()) { it.index }
        val chosen = song.key?.let { handsChoices.get(it, tracks) }
        if (chosen != null && chosen != song.arr.hands) song.rearrange(chosen)
        opened = song
        screen = Screen.PLAY
    }

    /** Gives the hands of [song] to other tracks, and remembers it for a library song. */
    fun chooseHands(song: OpenSong, hands: Hands) {
        song.rearrange(hands)
        song.key?.let { handsChoices.put(it, hands) }
    }

    /** Disconnects the current link and puts the chosen one in its place. */
    fun chooseDemo(demo: Boolean) {
        val chosen = demo && BuildConfig.DEBUG
        prefs().edit().putBoolean(PREF_DEMO, chosen).apply()
        hub.use(if (chosen) demoLink else bluetooth)
    }

    fun addListener(listener: MidiListener) = hub.addListener(listener)

    fun removeListener(listener: MidiListener) = hub.removeListener(listener)

    fun sessionLink(): MidiLink = hub.sessionLink()

    fun addReleaser(releaser: () -> Unit) = hub.addReleaser(releaser)

    fun removeReleaser(releaser: () -> Unit) = hub.removeReleaser(releaser)

    fun disconnect() = hub.disconnect()

    private fun prefs() = context!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

@Composable
fun AppRoot() {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        // The play screen has a toolbar of its own.
        if (App.screen != Screen.PLAY) TopBar()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (App.screen) {
                Screen.LIBRARY -> LibraryScreen()
                Screen.FREE -> FreeScreen()
                Screen.SETTINGS -> SettingsScreen()
                Screen.PLAY -> App.opened?.let { PlayScreen(it) { App.screen = Screen.LIBRARY } }
            }
        }
    }
    BackHandler(enabled = App.screen != Screen.LIBRARY) { App.screen = Screen.LIBRARY }
    DevicePicker()
}

@Composable
private fun TopBar() {
    Row(
        Modifier.fillMaxWidth().height(TOP_BAR_HEIGHT).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (screen in Screen.entries - Screen.PLAY) {
            FilterChip(
                selected = App.screen == screen,
                onClick = { App.screen = screen },
                label = { Text(stringResource(screen.title)) },
                modifier = Modifier.height(48.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        // Told on the home screen only, and never by a dialog.
        val newer = App.updates.newer
        if (App.screen == Screen.LIBRARY && newer != null) {
            TextButton(onClick = { App.screen = Screen.SETTINGS }, Modifier.height(48.dp)) {
                Text(stringResource(R.string.update_available, newer.toString()))
            }
        }
        ConnectionChip()
    }
}

/** The link's state; tapping connects or disconnects. */
@Composable
fun ConnectionChip() {
    val context = LocalContext.current
    val link = App.link
    val state by link.state.collectAsState()

    fun connect() {
        link.connect()
        // connect() does nothing when it cannot start, for example with Bluetooth off.
        if (link.state.value == LinkState.OFF) toast(context, R.string.scan_unavailable)
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val ble = App.link as? BleMidiLink ?: return@rememberLauncherForActivityResult
        if (ble.hasPermissions()) connect() else toast(context, R.string.permission_needed)
    }

    val (text, dot) = when (state) {
        LinkState.OFF -> stringResource(R.string.link_off) to Color.Gray
        LinkState.SCANNING -> stringResource(R.string.link_scanning) to Color(0xFFFFB300)
        LinkState.CONNECTING -> stringResource(R.string.link_connecting) to Color(0xFFFFB300)
        LinkState.CONNECTED -> {
            val name = if (link is DemoLink) stringResource(R.string.demo_device) else link.deviceName.orEmpty()
            stringResource(R.string.link_connected, name) to Color(0xFF2EE05A)
        }
    }
    // Closed by any change of the link.
    var menu by remember(state) { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = {
                when {
                    state == LinkState.CONNECTED && link is BleMidiLink -> menu = true
                    state != LinkState.OFF -> App.disconnect()
                    link is BleMidiLink && !link.hasPermissions() -> permissions.launch(link.neededPermissions)
                    else -> connect()
                }
            },
            // A long device name must not crowd out the toolbar it sits on.
            label = { Text(text, Modifier.widthIn(max = 160.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).drawBehind { drawRect(dot) }) },
            modifier = Modifier.height(48.dp),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.disconnect)) },
                onClick = {
                    menu = false
                    App.disconnect()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.switch_device)) },
                onClick = {
                    menu = false
                    App.switchDevice()
                    if (App.link.state.value == LinkState.OFF) toast(context, R.string.scan_unavailable)
                },
            )
        }
    }
}

/** The devices a scan found, to choose one from; the list grows while the scan runs. */
@Composable
private fun DevicePicker() {
    if (App.demo) return
    val devices = App.picking.collectAsState().value ?: return
    AlertDialog(
        onDismissRequest = App::disconnect,
        // A stray touch on the tablet must not cancel; back and the button still do.
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.pick_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (devices.isEmpty()) Text(stringResource(R.string.link_scanning))
                for (device in devices) {
                    val usual = App.usualDevice?.isSameAs(device) == true
                    TextButton(onClick = { App.chooseDevice(device) }, Modifier.fillMaxWidth().height(56.dp)) {
                        Text(
                            if (usual) stringResource(R.string.pick_usual, device.label) else device.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = App::disconnect) { Text(stringResource(R.string.cancel)) } },
    )
}
