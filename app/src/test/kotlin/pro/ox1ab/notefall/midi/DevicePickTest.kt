package pro.ox1ab.notefall.midi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DevicePickTest {
    private val usual = BleDevice("AA", "Home Piano")
    private val other = BleDevice("BB", "Other Keys")
    private val third = BleDevice("CC", "")

    private fun step(
        mode: ScanMode,
        usual: BleDevice?,
        found: List<BleDevice>,
        start: Long,
        first: Long?,
        picking: Boolean = false,
        age: Long = first ?: 0,
    ) = scanStep(mode, usual, found, picking, start, first) { age }

    private fun connect(usual: BleDevice?, found: List<BleDevice>, start: Long, first: Long?) =
        step(ScanMode.Connect, usual, found, start, first)

    private val moved = BleDevice("ZZ", "Home Piano")
    private val twin = BleDevice("YY", "Home Piano")

    @Test
    fun theUsualDeviceIsTakenAtOnce() {
        assertEquals(ScanStep.Take(usual), connect(usual, listOf(other, usual), 10, 10))
        assertEquals(ScanStep.Take(usual), connect(usual, listOf(other, usual), 9_000, 9_000))
    }

    @Test
    fun withNoUsualDeviceASingleOneIsTakenAfterThreeSeconds() {
        assertEquals(ScanStep.Wait, connect(null, emptyList(), 15_000, null))
        assertEquals(ScanStep.Wait, connect(null, listOf(other), 9_000, 2_999))
        assertEquals(ScanStep.Take(other), connect(null, listOf(other), 3_000, 3_000))
    }

    @Test
    fun withNoUsualDeviceSeveralArePicked() {
        assertEquals(ScanStep.Wait, connect(null, listOf(other, third), 2_000, 2_000))
        assertEquals(ScanStep.Pick, connect(null, listOf(other, third), 3_000, 3_000))
    }

    @Test
    fun anAbsentUsualDeviceIsNeverReplacedSilently() {
        assertEquals(ScanStep.Wait, connect(usual, listOf(other), 5_999, 5_000))
        assertEquals(ScanStep.Pick, connect(usual, listOf(other), 6_000, 5_000))
        // The first find may come after the six seconds.
        assertEquals(ScanStep.Pick, connect(usual, listOf(other), 9_000, 0))
        assertEquals(ScanStep.Wait, connect(usual, emptyList(), 19_000, null))
    }

    @Test
    fun aReconnectTakesOnlyTheDeviceThatDropped() {
        val mode = ScanMode.Reconnect(other)
        assertEquals(ScanStep.Wait, step(mode, usual, listOf(usual, third), 9_000, 9_000))
        assertEquals(ScanStep.Take(other), step(mode, usual, listOf(usual, other), 1, 1))
    }

    @Test
    fun switchingAlwaysAsks() {
        assertEquals(ScanStep.Pick, step(ScanMode.Switch, usual, emptyList(), 0, null))
        assertEquals(ScanStep.Pick, step(ScanMode.Switch, usual, listOf(usual), 9_000, 9_000))
        assertEquals(ScanStep.Pick, step(ScanMode.Switch, null, listOf(other), 9_000, 9_000))
    }

    @Test
    fun aDeviceIsKnownByAddressOrName() {
        assertTrue(usual.isSameAs(BleDevice("AA", "Renamed")))
        assertTrue(usual.isSameAs(BleDevice("ZZ", "Home Piano")))
        assertFalse(third.isSameAs(BleDevice("ZZ", "")))
        assertFalse(usual.isSameAs(other))
    }

    @Test
    fun theNameAloneIsNotTakenOnSight() {
        for (mode in listOf(ScanMode.Connect, ScanMode.Reconnect(usual))) {
            assertEquals(ScanStep.Wait, step(mode, usual, listOf(moved), 1, 1))
            assertEquals(ScanStep.Wait, step(mode, usual, listOf(moved), 2_999, 2_999))
            assertEquals(ScanStep.Take(moved), step(mode, usual, listOf(other, moved), 3_000, 3_000))
            // Heard late, it still has its three seconds, and nothing else is offered meanwhile.
            assertEquals(ScanStep.Wait, step(mode, usual, listOf(other, moved), 9_000, 9_000, age = 0))
            // The same address wins over the same name, at once.
            assertEquals(ScanStep.Take(usual), step(mode, usual, listOf(moved, usual), 1, 1))
        }
    }

    @Test
    fun twoOfTheUsualNameArePicked() {
        for (mode in listOf(ScanMode.Connect, ScanMode.Reconnect(usual))) {
            assertEquals(ScanStep.Wait, step(mode, usual, listOf(moved, twin), 2_000, 2_000))
            assertEquals(ScanStep.Pick, step(mode, usual, listOf(moved, twin), 3_000, 3_000))
        }
    }

    @Test
    fun nothingIsTakenWhileTheUserPicks() {
        for (mode in listOf(ScanMode.Connect, ScanMode.Reconnect(usual))) {
            assertEquals(ScanStep.Pick, step(mode, usual, listOf(other, usual), 9_000, 9_000, picking = true))
            assertEquals(ScanStep.Pick, step(mode, usual, listOf(moved), 9_000, 9_000, picking = true))
        }
        assertEquals(ScanStep.Pick, step(ScanMode.Connect, null, listOf(other), 9_000, 9_000, picking = true))
    }

    @Test
    fun aNamelessSightingKeepsTheStoredName() {
        assertEquals(usual, BleDevice("AA", "").keepingName(usual))
        assertEquals(BleDevice("AA", "Renamed"), BleDevice("AA", "Renamed").keepingName(usual))
        assertEquals(third, third.keepingName(usual))
        assertEquals(third, third.keepingName(null))
    }

    @Test
    fun sightingsKeepOneEntryToAnAddressAndTheNameOnceHeard() {
        val nameless = BleDevice("AA", "")
        assertEquals(listOf(nameless, other), listOf(nameless).withSighting(other))
        assertEquals(listOf(usual, other), listOf(nameless, other).withSighting(usual))
        assertEquals(listOf(usual), listOf(usual).withSighting(nameless))
        assertEquals("AA", nameless.label)
        assertEquals("Home Piano", usual.label)
    }

    @Test
    fun aScanOutOfTimeGivesUpOnlyWithNothingToOffer() {
        assertEquals(ScanEnd.GIVE_UP, scanEnd(ScanMode.Connect, false, emptyList()))
        assertEquals(ScanEnd.GIVE_UP, scanEnd(ScanMode.Reconnect(usual), false, listOf(other)))
        assertEquals(ScanEnd.WAIT, scanEnd(ScanMode.Reconnect(usual), false, listOf(moved)))
        assertEquals(ScanEnd.WAIT, scanEnd(ScanMode.Connect, false, listOf(other)))
    }

    @Test
    fun aScanWithThePickerOpenHasNoEnd() {
        assertEquals(ScanEnd.KEEP_SCANNING, scanEnd(ScanMode.Connect, true, listOf(other)))
        assertEquals(ScanEnd.KEEP_SCANNING, scanEnd(ScanMode.Switch, true, emptyList()))
        assertEquals(ScanEnd.KEEP_SCANNING, scanEnd(ScanMode.Reconnect(usual), true, listOf(other)))
    }
}
