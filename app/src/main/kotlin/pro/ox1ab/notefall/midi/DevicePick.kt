package pro.ox1ab.notefall.midi

/** A BLE-MIDI device as a scan saw it; [name] is empty when it gave none. */
data class BleDevice(val address: String, val name: String) {
    val label: String get() = name.ifEmpty { address }

    /** Whether the two are one device: by address, or by name, as an address can change. */
    fun isSameAs(other: BleDevice): Boolean = address == other.address || (name.isNotEmpty() && name == other.name)
}

/** This sighting, with the name [stored] has for its address if it gave none itself. */
fun BleDevice.keepingName(stored: BleDevice?): BleDevice =
    if (name.isEmpty() && stored?.address == address) copy(name = stored.name) else this

/** One more sighting: one entry to an address, in the order first seen; a name once heard stays. */
fun List<BleDevice>.withSighting(device: BleDevice): List<BleDevice> {
    val at = indexOfFirst { it.address == device.address }
    return when {
        at < 0 -> this + device
        device.name.isEmpty() || device.name == this[at].name -> this
        else -> toMutableList().also { it[at] = device }
    }
}

/** What a scan is for. */
sealed interface ScanMode {
    /** The user asked to connect. */
    data object Connect : ScanMode

    /** The user asked for another device: they choose, whatever the usual one is. */
    data object Switch : ScanMode

    /** The link to [dropped] was lost: only that one, or one of its name, will do. */
    data class Reconnect(val dropped: BleDevice) : ScanMode
}

sealed interface ScanStep {
    data object Wait : ScanStep

    data class Take(val device: BleDevice) : ScanStep

    /** Show the devices found and let the user choose; the scan goes on. */
    data object Pick : ScanStep
}

/**
 * How long others may still turn up before a device is taken that is not surely the one wanted:
 * after the first find with no usual device, and after the find of one that has only the name.
 */
const val FIRST_FIND_WAIT_MS = 3_000L

/** How long the usual device is waited for before the others are offered. */
const val USUAL_WAIT_MS = 6_000L

/**
 * What to do with what a scan has [found] so far, [sinceStartMs] after it began and
 * [sinceFirstMs] after its first find (null while nothing is found). [ageMs] says how long ago a
 * device was first heard under its name. While the user is [picking], only they decide.
 */
fun scanStep(
    mode: ScanMode,
    usual: BleDevice?,
    found: List<BleDevice>,
    picking: Boolean,
    sinceStartMs: Long,
    sinceFirstMs: Long?,
    ageMs: (BleDevice) -> Long,
): ScanStep {
    if (picking || mode == ScanMode.Switch) return ScanStep.Pick

    /** Takes [wanted] at once by its address; one with only its name waits, and must be alone. */
    fun seek(wanted: BleDevice): ScanStep? {
        found.firstOrNull { it.address == wanted.address }?.let { return ScanStep.Take(it) }
        val named = found.filter { it.isSameAs(wanted) }
        return when {
            named.isEmpty() -> null
            named.maxOf(ageMs) < FIRST_FIND_WAIT_MS -> ScanStep.Wait
            else -> named.singleOrNull()?.let(ScanStep::Take) ?: ScanStep.Pick
        }
    }
    return when {
        mode is ScanMode.Reconnect -> seek(mode.dropped) ?: ScanStep.Wait
        usual != null -> seek(usual)
            ?: if (found.isNotEmpty() && sinceStartMs >= USUAL_WAIT_MS) ScanStep.Pick else ScanStep.Wait
        sinceFirstMs == null || sinceFirstMs < FIRST_FIND_WAIT_MS -> ScanStep.Wait
        else -> found.singleOrNull()?.let(ScanStep::Take) ?: ScanStep.Pick
    }
}

enum class ScanEnd {
    /** Nothing to connect to: stop, and say so. */
    GIVE_UP,

    /** The user is choosing: the scan goes on for as long as they do. */
    KEEP_SCANNING,

    /** A find is still being waited on: look again shortly. */
    WAIT,
}

/** What happens when a scan has run its time. */
fun scanEnd(mode: ScanMode, picking: Boolean, found: List<BleDevice>): ScanEnd = when {
    picking -> ScanEnd.KEEP_SCANNING
    mode is ScanMode.Reconnect ->
        if (found.any { it.isSameAs(mode.dropped) }) ScanEnd.WAIT else ScanEnd.GIVE_UP
    found.isEmpty() -> ScanEnd.GIVE_UP
    else -> ScanEnd.WAIT
}
