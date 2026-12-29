package pro.ox1ab.notefall.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.ox1ab.notefall.R
import pro.ox1ab.notefall.midi.DemoLink
import pro.ox1ab.notefall.midi.LinkState

class HubTest {
    private val link = DemoLink().apply { connect() }
    private val hub = Hub(CoroutineScope(Dispatchers.Unconfined), link)

    @Test
    fun heldFollowsNotesOnAnyChannel() {
        link.feed(0x93, 60, 70)
        link.feed(0x90, 64, 70)
        link.feed(0x90, 67, 70)
        link.feed(0x85, 60, 0)
        link.feed(0x91, 64, 0) // velocity 0 is a release
        link.feed(0xB0, 64, 127) // the pedal is not a key
        assertEquals(setOf(67), hub.held.value)
    }

    @Test
    fun heldIsClearedWhenTheLinkLeavesConnected() {
        link.feed(0x90, 60, 70)
        link.disconnect()
        assertEquals(emptySet<Int>(), hub.held.value)
    }

    @Test
    fun sessionLinkIsOneListenerAmongOthers() {
        val session = hub.sessionLink()
        val heard = ArrayList<Int>()
        session.onMessage = { _, pitch, _, _ -> heard.add(pitch) }
        link.feed(0x90, 60, 70)
        session.onMessage = null
        link.feed(0x90, 62, 70)
        assertEquals(listOf(60), heard)
        assertEquals(setOf(60, 62), hub.held.value)
        session.send(0x90, 72, 80)
        assertEquals(72, link.sent.single().data1)
    }

    @Test
    fun switchingLinksMovesTheListenersAndDisconnectsTheOldOne() {
        val heard = ArrayList<Int>()
        hub.addListener { _, pitch, _, _ -> heard.add(pitch) }
        link.feed(0x90, 60, 70)
        val other = DemoLink()
        hub.use(other)
        assertEquals(emptySet<Int>(), hub.held.value)
        assertNull(link.onMessage)
        assertNull(link.deviceName) // disconnected
        other.connect()
        other.feed(0x90, 62, 70)
        assertEquals(listOf(60, 62), heard)
        assertEquals(setOf(62), hub.held.value)
    }

    @Test
    fun holdersReleaseThroughTheOpenLinkBeforeADisconnect() {
        hub.addReleaser { link.send(0x80, 60, 0) }
        var openAtRelease = false
        hub.addReleaser { openAtRelease = link.state.value == LinkState.CONNECTED }
        hub.disconnect()
        assertEquals(60, link.sent.single().data1)
        assertTrue(openAtRelease)
        assertEquals(LinkState.OFF, link.state.value)
    }

    @Test
    fun holdersReleaseBeforeALinkSwapAndCanBeRemoved() {
        var released = 0
        val releaser = { released++; link.send(0x80, 60, 0) }
        hub.addReleaser(releaser)
        hub.use(DemoLink())
        assertEquals(1, released)
        assertEquals(1, link.sent.size)
        hub.removeReleaser(releaser)
        hub.use(link)
        assertEquals(1, released)
    }

    @Test
    fun aMissedScanAsksForLocationOnlyUpToAndroid11() {
        assertEquals(R.string.scan_missed, scanMissedMessage(31))
        assertEquals(R.string.scan_missed_location, scanMissedMessage(30))
    }
}
