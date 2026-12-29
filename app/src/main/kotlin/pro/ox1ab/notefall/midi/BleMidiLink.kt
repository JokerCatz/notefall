package pro.ox1ab.notefall.midi

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * A piano over BLE-MIDI: scan, open through [MidiManager], and scan again if it drops. Which
 * device a scan takes, or offers for choosing, is [scanStep]'s business.
 *
 * [connect], [disconnect] and the system callbacks (all on the main thread) share this object's
 * lock. [send] takes no lock of this class, and [onMessage] is called with none held.
 */
@SuppressLint("MissingPermission") // every entry point checks hasPermissions() or catches
class BleMidiLink(context: Context) : MidiLink {
    private val context = context.applicationContext
    private val midi: MidiManager? =
        if (this.context.packageManager.hasSystemFeature(PackageManager.FEATURE_MIDI)) {
            this.context.getSystemService(MidiManager::class.java)
        } else {
            null
        }
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(LinkState.OFF)

    override val state: StateFlow<LinkState> = mutableState

    @Volatile
    override var deviceName: String? = null
        private set

    @Volatile
    override var onMessage: ((status: Int, data1: Int, data2: Int, atNs: Long) -> Unit)? = null

    /** Called on the main thread when a scan has run out of time without finding the piano. */
    var onScanTimeout: (() -> Unit)? = null

    /** Called on the main thread when a scan broke off: it failed, or Bluetooth was switched off. */
    var onScanBroken: (() -> Unit)? = null

    /** Called on the main thread when the device a scan settled on would not open. */
    var onOpenFailed: ((BleDevice) -> Unit)? = null

    /** The device connected to last, which a scan looks for. */
    @Volatile
    var usual: BleDevice? = null

    /** Called on the main thread with [usual] each time a connection succeeds. */
    var onUsual: ((BleDevice) -> Unit)? = null

    private val mutablePicking = MutableStateFlow<List<BleDevice>?>(null)

    /** The devices to [choose] from, while the user is asked to; else null. */
    val picking: StateFlow<List<BleDevice>?> = mutablePicking

    /** The permissions to ask for before [connect]. */
    val neededPermissions: Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
        }

    fun hasPermissions(): Boolean =
        neededPermissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** True from [connect] until [disconnect]: a lost link is then looked for again. */
    private var wanted = false

    /** Counts attempts, so that a late answer to an abandoned one is recognised. */
    @Volatile
    private var attempt = 0
    private var scanner: BluetoothLeScanner? = null
    private var scanCallback: ScanCallback? = null

    /** What the current scan is for, what it has found, and when (on uptimeMillis). */
    private var mode: ScanMode = ScanMode.Connect
    private var found = emptyList<BleDevice>()
    private val radios = HashMap<String, BluetoothDevice>() // by address
    private var scanStartMs = 0L
    private var firstFindMs: Long? = null
    private val heardMs = HashMap<String, Long>() // by address: when heard under its present name

    /** The device being opened. */
    private var opening: BleDevice? = null

    /** The device open now, or last: the one a lost link is looked for. */
    private var connected: BleDevice? = null
    private var device: MidiDevice? = null
    private var output: MidiOutputPort? = null

    @Volatile
    private var input: MidiInputPort? = null

    /** What has been sent through [input] and not yet released. */
    private val sounding = Sounding()

    /** For both the scan and the opening, which never run at once. */
    private val timeout = Runnable { timedOut() }
    private val rescan = Runnable { rescanNow() }
    private val decide = Runnable { decideNow() }

    private val removals = object : MidiManager.DeviceCallback() {
        override fun onDeviceRemoved(info: MidiDeviceInfo) {
            synchronized(this@BleMidiLink) {
                if (info.id == device?.info?.id) lost()
            }
        }
    }

    /** Registered for as long as a scan runs: Android ends one silently when Bluetooth goes off. */
    private val bluetoothOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val now = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            if (now == BluetoothAdapter.STATE_ON) return
            synchronized(this@BleMidiLink) {
                if (scanCallback != null) scanBroken()
            }
        }
    }

    /** Whether the app is on screen: nobody can be asked to choose a device while it is not. */
    private var onScreen = true

    /** Leaving the screen ends a scan that waits for a choice, as cancelling it does. */
    @Synchronized
    fun setOnScreen(shown: Boolean) {
        onScreen = shown
        if (!shown && mutablePicking.value != null) disconnect()
    }

    override fun connect() = connect(ScanMode.Connect)

    /** Scans and asks which device, whatever the usual one is. Call it after [disconnect]. */
    fun pickAnother() = connect(ScanMode.Switch)

    @Synchronized
    private fun connect(purpose: ScanMode) {
        if (state.value != LinkState.OFF) return
        if (midi == null || !hasPermissions()) return
        handler.removeCallbacks(rescan)
        if (!wanted) {
            wanted = true
            @Suppress("DEPRECATION") // the replacement needs API 33
            midi.registerDeviceCallback(removals, handler)
        }
        startScan(purpose)
    }

    /** Connects to one of [picking]. */
    @Synchronized
    fun choose(device: BleDevice) {
        if (state.value == LinkState.SCANNING && mutablePicking.value != null) take(device)
    }

    @Synchronized
    override fun disconnect() {
        if (wanted) midi?.unregisterDeviceCallback(removals)
        wanted = false
        handler.removeCallbacks(rescan)
        val port = input
        if (port == null) {
            giveUp()
        } else {
            release(port)
            // Kept open a moment, so that the releases, and any sent just before, leave the radio.
            giveUp(CLOSE_DELAY_MS)
        }
    }

    /** Ends what this link left sounding, due after anything still waiting for its timestamp. */
    private fun release(port: MidiInputPort) {
        val atNs = maxOf(sounding.latestAtNs, System.nanoTime())
        try {
            for ((status, data1, data2) in sounding.releases()) {
                port.send(byteArrayOf(status.toByte(), data1.toByte(), data2.toByte()), 0, 3, atNs)
            }
        } catch (e: IOException) {
            Log.w(TAG, "release failed", e)
        } catch (e: RuntimeException) {
            Log.w(TAG, "release failed", e)
        }
    }

    override fun send(status: Int, data1: Int, data2: Int, atNs: Long) {
        val port = input ?: return
        val size = if (status and 0xE0 == 0xC0) 2 else 3
        val bytes = byteArrayOf(status.toByte(), data1.toByte(), data2.toByte())
        try {
            // The port serialises writers, so equal times stay in the order sent.
            if (atNs == 0L) port.send(bytes, 0, size) else port.send(bytes, 0, size, atNs)
            sounding.sent(status, data1, data2, atNs)
        } catch (e: IOException) {
            sendFailed(port, e)
        } catch (e: RuntimeException) {
            sendFailed(port, e)
        }
    }

    /** Leaves the state change to the main thread: the caller of [send] may hold a lock. */
    private fun sendFailed(port: MidiInputPort, e: Exception) {
        Log.w(TAG, "send failed", e)
        handler.post {
            synchronized(this) {
                if (input === port) lost()
            }
        }
    }

    private fun timedOut() {
        val missed = synchronized(this) {
            if (state.value != LinkState.SCANNING) {
                opening?.let(::openFailed) // the opening took too long
                false
            } else {
                when (scanEnd(mode, mutablePicking.value != null, found)) {
                    ScanEnd.GIVE_UP -> {
                        giveUp()
                        true
                    }
                    ScanEnd.KEEP_SCANNING -> false
                    ScanEnd.WAIT -> {
                        handler.postDelayed(timeout, FIRST_FIND_WAIT_MS)
                        false
                    }
                }
            }
        }
        if (missed) onScanTimeout?.invoke()
    }

    @Synchronized
    private fun rescanNow() {
        val dropped = connected ?: return
        if (wanted && state.value == LinkState.OFF && hasPermissions()) startScan(ScanMode.Reconnect(dropped))
    }

    private fun startScan(purpose: ScanMode) {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = sighted(this, result)

            override fun onScanFailed(errorCode: Int) = scanFailed(this, errorCode)
        }
        try {
            if (!adapter.isEnabled) return
            val leScanner = adapter.bluetoothLeScanner ?: return
            // No filters: the MIDI service may be only in the scan response.
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner = leScanner
            scanCallback = callback
            // Exported, as the broadcast comes from the Bluetooth app; only the system can send it.
            ContextCompat.registerReceiver(
                context,
                bluetoothOff,
                IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
            mode = purpose
            found = emptyList()
            radios.clear()
            firstFindMs = null
            heardMs.clear()
            scanStartMs = SystemClock.uptimeMillis()
            mutableState.value = LinkState.SCANNING
            handler.postDelayed(timeout, SCAN_TIMEOUT_MS)
            handler.postDelayed(decide, USUAL_WAIT_MS)
            leScanner.startScan(null, settings, callback)
            decideNow() // a switch of device shows its picker at once
        } catch (e: RuntimeException) { // permission revoked, or Bluetooth going off
            Log.w(TAG, "scan did not start", e)
            giveUp()
        }
    }

    private fun stopScan() {
        handler.removeCallbacks(decide)
        val callback = scanCallback ?: return
        scanCallback = null
        context.unregisterReceiver(bluetoothOff)
        try {
            scanner?.stopScan(callback)
        } catch (e: RuntimeException) {
            Log.w(TAG, "scan did not stop", e)
        }
        scanner = null
    }

    @Synchronized
    private fun scanFailed(callback: ScanCallback, errorCode: Int) {
        if (callback !== scanCallback) return
        Log.w(TAG, "scan failed: $errorCode")
        scanBroken()
    }

    /** Gives up the scan and says so, outside the lock. */
    private fun scanBroken() {
        disconnect()
        handler.post { onScanBroken?.invoke() }
    }

    @Synchronized
    private fun sighted(callback: ScanCallback, result: ScanResult) {
        if (callback !== scanCallback) return
        val record = result.scanRecord ?: return
        if (record.serviceUuids?.contains(MIDI_SERVICE) != true) return
        val device = BleDevice(result.device.address, record.deviceName.orEmpty()).keepingName(usual)
        radios[device.address] = result.device
        val more = found.withSighting(device)
        if (more === found) return
        found = more
        val now = SystemClock.uptimeMillis()
        if (firstFindMs == null) firstFindMs = now
        heardMs[device.address] = now
        handler.postDelayed(decide, FIRST_FIND_WAIT_MS)
        decideNow()
    }

    /** Takes a device, or opens or updates the picker, as [scanStep] says. */
    @Synchronized
    private fun decideNow() {
        if (scanCallback == null || state.value != LinkState.SCANNING) return
        val now = SystemClock.uptimeMillis()
        val step = scanStep(
            mode, usual, found, mutablePicking.value != null,
            now - scanStartMs, firstFindMs?.let { now - it },
        ) { now - (heardMs[it.address] ?: now) }
        when (step) {
            ScanStep.Wait -> Unit
            ScanStep.Pick -> if (onScreen) mutablePicking.value = found else disconnect()
            is ScanStep.Take -> take(step.device)
        }
    }

    private fun take(device: BleDevice) {
        val bluetooth = radios[device.address] ?: return
        stopScan()
        mutablePicking.value = null
        handler.removeCallbacks(timeout)
        open(bluetooth, device)
    }

    private fun open(bluetooth: BluetoothDevice, target: BleDevice) {
        val manager = midi ?: return
        val mine = ++attempt
        mutableState.value = LinkState.CONNECTING
        opening = target
        handler.postDelayed(timeout, OPEN_TIMEOUT_MS)
        try {
            manager.openBluetoothDevice(bluetooth, { opened(mine, it, target) }, handler)
        } catch (e: RuntimeException) {
            Log.w(TAG, "open failed", e)
            openFailed(target)
        }
    }

    @Synchronized
    private fun opened(mine: Int, opened: MidiDevice?, target: BleDevice) {
        val name = target.label
        if (mine != attempt || state.value != LinkState.CONNECTING) {
            // Abandoned: a piano takes only one connection, so it must not stay open.
            close(opened)
            return
        }
        handler.removeCallbacks(timeout)
        if (opened == null) {
            Log.w(TAG, "$name could not be opened")
            openFailed(target)
            return
        }
        device = opened
        var into: MidiInputPort? = null
        try {
            into = opened.openInputPort(0)
            val from = opened.openOutputPort(0)
            output = from
            if (into == null || from == null) {
                Log.w(TAG, "$name has no free port")
                close(into)
                openFailed(target)
                return
            }
            from.connect(receiver())
            deviceName = name
            input = into
            connected = target
            usual = target
            onUsual?.invoke(target)
            mutableState.value = LinkState.CONNECTED
        } catch (e: RuntimeException) {
            Log.w(TAG, "$name: ports failed", e)
            if (input !== into) close(into) // not yet where giveUp() would close it
            openFailed(target)
        }
    }

    /** Gives up on [target] and says so, outside the lock. */
    private fun openFailed(target: BleDevice) {
        giveUp()
        handler.post { onOpenFailed?.invoke(target) }
    }

    private fun receiver(): MidiReceiver = object : MidiReceiver() {
        private val mine = attempt
        private var atNs = 0L
        private val parser = MidiParser { status, data1, data2 -> onMessage?.invoke(status, data1, data2, atNs) }

        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            if (mine != attempt) return // closed since: what still arrives is stale
            atNs = if (timestamp != 0L) timestamp else System.nanoTime()
            parser.feed(msg, offset, count)
        }
    }

    /** The open device went away: close it and, if still wanted, look again shortly. */
    private fun lost() {
        giveUp()
        if (wanted) handler.postDelayed(rescan, RESCAN_DELAY_MS)
    }

    /**
     * Drops whatever is in progress or open, and reports OFF. What was open is closed after
     * [closeDelayMs]; it is already forgotten, so a new attempt may start meanwhile.
     */
    private fun giveUp(closeDelayMs: Long = 0) {
        attempt++
        handler.removeCallbacks(timeout)
        stopScan()
        val open = listOf(input, output, device)
        input = null
        output = null
        device = null
        sounding.clear()
        mutablePicking.value = null
        if (closeDelayMs > 0) {
            handler.postDelayed({ open.forEach(::close) }, closeDelayMs)
        } else {
            open.forEach(::close)
        }
        deviceName = null
        mutableState.value = LinkState.OFF
    }

    private fun close(closeable: AutoCloseable?) {
        try {
            closeable?.close()
        } catch (e: Exception) {
            Log.w(TAG, "close failed", e)
        }
    }

    private companion object {
        const val TAG = "BleMidiLink"
        val MIDI_SERVICE: ParcelUuid = ParcelUuid.fromString("03B80E5A-EDE8-4B33-A751-6CE34EC4C700")
        const val SCAN_TIMEOUT_MS = 20_000L
        const val OPEN_TIMEOUT_MS = 20_000L
        const val RESCAN_DELAY_MS = 2_000L
        const val CLOSE_DELAY_MS = 150L
    }
}
