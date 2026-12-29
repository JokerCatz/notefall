package pro.ox1ab.notefall.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pro.ox1ab.notefall.midi.DemoLink
import pro.ox1ab.notefall.midi.MidiLink
import pro.ox1ab.notefall.practice.Hit
import pro.ox1ab.notefall.practice.Mark
import pro.ox1ab.notefall.song.Arrangement
import pro.ox1ab.notefall.song.Hands
import pro.ox1ab.notefall.song.Measure
import pro.ox1ab.notefall.song.Note
import pro.ox1ab.notefall.song.Pedal
import pro.ox1ab.notefall.song.Song
import pro.ox1ab.notefall.song.Track

class SessionTest {
    private var now = 1_000_000_000L
    private val link = DemoLink().apply { connect() }

    private fun note(pitch: Int, startMs: Long, endMs: Long) =
        Note(pitch, startMs * 1000, (endMs - startMs) * 1000, 90, 0, startMs)

    /** 4/4 at 120 bpm: four measures of 2 s. One note at the start of each. */
    private val arr = arrangement(Pedal(0, true), Pedal(1_500_000, false))

    private fun arrangement(vararg pedals: Pedal) = Arrangement(
        Song(
            480, listOf(Track(0, "", 0), Track(1, "", 0)),
            listOf(note(60, 0, 1000), note(62, 2000, 3000), note(64, 4000, 5000), note(65, 6000, 8000)),
            pedals.toList(),
            (0..3).map { Measure(it + 1, it * 2_000_000L, it * 1920L) },
            emptyList(), emptyList(), emptyList(), 8_000_000,
        ),
        Hands(right = 0, left = 1),
    )

    private fun session(
        countIn: Boolean = false,
        song: Arrangement = arr,
        on: MidiLink = link,
    ) = Session(song, on, { now }, pump = false).also {
        it.roles = Roles(right = Role.PIANO)
        it.countIn = countIn
        link.clear() // setting the roles silences
    }

    /** Moves the clock in steps of 1 ms, ticking as the pump would. */
    private fun Session.run(ms: Long) {
        tick()
        repeat(ms.toInt()) {
            now += 1_000_000
            tick()
        }
    }

    private fun sent() = link.sent.map { Triple(it.status, it.data1, it.data2) }

    private fun on(pitch: Int) = Triple(0x90, pitch, 90)
    private fun off(pitch: Int) = Triple(0x80, pitch, 0)
    private val pedalDown = Triple(0xB0, 64, 127)
    private val pedalUp = Triple(0xB0, 64, 0)

    @Test
    fun soundingPitchesFollowSentNotes() {
        val session = session()
        assertEquals(emptySet<Int>(), session.soundingPitches)
        session.play()
        session.tick()
        val whilePlaying = session.soundingPitches
        assertEquals(setOf(60), whilePlaying)
        session.pause()
        assertEquals(emptySet<Int>(), session.soundingPitches)
        assertEquals(setOf(60), whilePlaying) // a snapshot
    }

    @Test
    fun sendsDueEventsOnce() {
        val session = session()
        session.play()
        session.run(100)
        session.tick()
        assertEquals(listOf(pedalDown, on(60)), sent())
        session.run(1000)
        assertEquals(listOf(pedalDown, on(60), off(60)), sent())
    }

    @Test
    fun futureEventsCarryTimestamps() {
        val session = session()
        session.speed = 0.5
        session.seek(1_996_000)
        link.clear()
        session.play()
        session.tick()
        val message = link.sent.single()
        assertEquals(on(62), sent().single())
        assertEquals(now + 8_000_000, message.atNs) // 4 ms of song at half speed
        now += 10_000_000 // past that timestamp
        session.seek(4_000_000)
        link.clear()
        session.tick()
        assertEquals(0L, link.sent.single().atNs)
    }

    @Test
    fun releaseNeverPrecedesAScheduledNoteOn() {
        val session = session()
        session.seek(1_996_000)
        link.clear()
        session.play()
        session.tick()
        val onAt = link.sent.single().atNs
        session.pause()
        assertEquals(listOf(on(62), off(62)), sent())
        assertTrue(link.sent.all { it.atNs == onAt })
    }

    @Test
    fun pauseReleasesNotesAndPedal() {
        val session = session()
        session.play()
        session.run(100)
        link.clear()
        session.pause()
        assertFalse(session.playing)
        assertEquals(listOf(off(60), pedalUp), sent())
        session.run(2000)
        assertEquals(2, link.sent.size)
    }

    @Test
    fun silenceDoesNotTouchAPedalItNeverPressed() {
        val session = session()
        session.pause()
        session.seek(3_000_000)
        session.roles = Roles(right = Role.MUTE)
        session.close()
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun aPedalPressedIsLiftedOnce() {
        val session = session(song = arrangement(Pedal(0, true)))
        session.play()
        session.run(100)
        link.clear()
        session.pause()
        assertEquals(listOf(off(60), pedalUp), sent())
        link.clear()
        session.seek(3_000_000)
        session.close()
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun aPedalTheFileLiftedIsLeftAlone() {
        val session = session()
        session.play()
        session.run(1700)
        link.clear()
        session.pause()
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun seekReleasesNotes() {
        val session = session()
        session.play()
        session.run(100)
        link.clear()
        session.seek(4_000_000)
        assertEquals(listOf(off(60), pedalUp), sent())
        link.clear()
        assertTrue(session.playing)
        session.run(10)
        assertEquals(listOf(on(64)), sent())
    }

    @Test
    fun seekClampsToTheSong() {
        val session = session()
        session.seek(-5)
        assertEquals(0L, session.positionUs)
        session.seek(99_000_000)
        assertEquals(8_000_000L, session.positionUs)
        assertEquals(8_000_000L, session.activeFromUs)
    }

    @Test
    fun rolesChangeSilencesAndRebuilds() {
        val session = session()
        session.play()
        session.run(100)
        link.clear()
        session.roles = Roles(right = Role.MUTE)
        assertEquals(listOf(off(60), pedalUp), sent())
        link.clear()
        session.run(3000)
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun countInStartsOneMeasureEarlyAndSkipsEarlierEvents() {
        val session = session(countIn = true)
        session.seek(2_000_000)
        link.clear()
        session.play()
        assertEquals(2_000_000L, session.activeFromUs)
        assertEquals(0L, session.positionUs)
        session.run(1900)
        assertTrue(link.sent.isEmpty()) // the first measure's notes are not played
        session.run(100)
        assertEquals(listOf(on(62)), sent())
    }

    @Test
    fun countInOfTheLastMeasureAndFromTheStart() {
        val session = session(countIn = true)
        session.play()
        assertEquals(-2_000_000L, session.positionUs)
        session.pause()
        session.seek(6_500_000)
        session.play()
        assertEquals(4_500_000L, session.positionUs)
    }

    @Test
    fun seekNeverCountsIn() {
        val session = session(countIn = true)
        session.play()
        session.seek(4_000_000)
        assertEquals(4_000_000L, session.positionUs)
        assertEquals(4_000_000L, session.activeFromUs)
        link.clear()
        session.tick()
        assertEquals(listOf(on(64)), sent())
    }

    @Test
    fun pauseDuringCountInKeepsTheStart() {
        val session = session(countIn = true)
        session.seek(2_000_000)
        session.play()
        session.run(500)
        session.pause()
        session.play()
        assertEquals(2_000_000L, session.activeFromUs)
        assertEquals(0L, session.positionUs)
    }

    @Test
    fun noCountInWhenDisabled() {
        val session = session()
        session.seek(2_000_000)
        session.play()
        assertEquals(2_000_000L, session.positionUs)
        session.seek(4_000_000)
        assertEquals(4_000_000L, session.positionUs)
    }

    @Test
    fun loopWrapsToSnappedStart() {
        val session = session()
        session.setLoop(2_500_000, 3_500_000)
        assertEquals(2_000_000L..4_000_000L, session.loop)
        session.play() // from outside the loop
        assertEquals(2_000_000L, session.positionUs)
        session.run(1999)
        assertEquals(listOf(on(62), off(62)), sent()) // not the note that starts at the loop end
        link.clear()
        session.run(1)
        assertEquals(2_000_000L, session.positionUs)
        assertEquals(listOf(on(62)), sent())
        assertFalse(session.ended)
    }

    @Test
    fun loopWrapCountsInAgain() {
        val session = session(countIn = true)
        session.setLoop(2_000_000, 4_000_000)
        session.play()
        session.run(4000)
        assertEquals(0L, session.positionUs)
        assertEquals(2_000_000L, session.activeFromUs)
    }

    @Test
    fun emptyLoopClears() {
        val session = session()
        session.setLoop(0, 1)
        session.setLoop(2_000_000, 2_000_000)
        assertNull(session.loop)
        session.setLoop(7_000_000, 99_000_000)
        assertEquals(6_000_000L..8_000_000L, session.loop)
        session.clearLoop()
        assertNull(session.loop)
    }

    @Test
    fun stopsAtTheEnd() {
        val session = session()
        session.seek(6_000_000)
        session.play()
        link.clear()
        session.run(3000)
        assertTrue(session.playing) // exactly one second after the last note
        assertFalse(session.ended)
        session.run(1)
        assertTrue(session.ended)
        assertFalse(session.playing)
        assertEquals(listOf(on(65), off(65)), sent())
        session.play() // starts over
        assertEquals(0L, session.positionUs)
        assertFalse(session.ended)
    }

    /** The pedal is held from 0.5 s to 5 s. */
    private val held = arrangement(Pedal(500_000, true), Pedal(5_000_000, false))

    @Test
    fun startingInsideAHeldPedalPressesIt() {
        val session = session(countIn = true, song = held)
        session.seek(3_500_000)
        link.clear()
        session.play()
        session.run(1900)
        assertTrue(link.sent.isEmpty()) // not during the count-in
        session.run(100)
        assertEquals(listOf(pedalDown), sent())
        link.clear()
        session.seek(1_200_000) // and landing there while playing
        session.tick()
        assertEquals(listOf(pedalUp, pedalDown), sent())
    }

    @Test
    fun loopWrapPressesAHeldPedal() {
        val session = session(song = held)
        session.setLoop(2_000_000, 4_000_000)
        session.play()
        session.run(1999)
        link.clear()
        session.run(1)
        assertEquals(listOf(pedalUp, pedalDown, on(62)), sent())
    }

    @Test
    fun noPedalChaseWhereThePedalIsUpOrAboutToBePressed() {
        val session = session(song = held)
        for (at in listOf(0L, 500_000L, 5_000_000L, 5_500_000L)) {
            session.seek(at)
            link.clear()
            session.play()
            session.tick()
            // At 0.5 s and 5 s the file's own event is sent, once.
            val expected = when (at) {
                500_000L -> listOf(pedalDown)
                5_000_000L -> listOf(pedalUp)
                else -> emptyList()
            }
            assertEquals("at $at", expected, sent().filter { it.first == 0xB0 })
            session.pause()
        }
    }

    @Test
    fun noPedalChaseWithoutAPianoHand() {
        val session = session(song = held)
        session.roles = Roles()
        session.seek(3_000_000)
        link.clear()
        session.play()
        session.run(100)
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun speedChangeWithAPendingNoteOnKeepsTheReleaseAfterIt() {
        val session = session()
        session.seek(1_996_000)
        link.clear()
        session.play()
        session.tick()
        val onAt = link.sent.single().atNs
        assertTrue(onAt > now)
        session.speed = 2.0
        session.pause()
        assertEquals(off(62), sent()[1])
        assertTrue(link.sent[1].atNs >= onAt)
    }

    /** A [DemoLink] whose [send] can be made to throw. */
    private class FailingLink(private val inner: DemoLink) : MidiLink by inner {
        var failing = false

        override fun send(status: Int, data1: Int, data2: Int, atNs: Long) {
            check(!failing) { "send failed" }
            inner.send(status, data1, data2, atNs)
        }
    }

    @Test
    fun aFailingSendPauses() {
        val failingLink = FailingLink(link)
        val session = session(on = failingLink)
        session.play()
        session.run(100)
        link.feed(0x90, 70, 50)
        link.clear()
        failingLink.failing = true
        session.run(1000) // the Note Off at 1 s fails
        assertFalse(session.playing)
        assertTrue(session.held.isEmpty())
        failingLink.failing = false
        session.run(2000)
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun aFailingSendDoesNotEscapeFromOtherCalls() {
        val failingLink = FailingLink(link)
        val session = session(on = failingLink)
        session.setLoop(0, 2_000_000)
        session.play()
        session.run(100)
        failingLink.failing = true
        session.seek(500_000)
        assertFalse(session.playing)
        session.play()
        session.run(3000) // wraps the loop
        session.pause()
        session.roles = Roles()
        session.close()
        assertNull(link.onMessage)
    }

    @Test
    fun linkLost() {
        val session = session()
        session.play()
        session.run(100)
        link.feed(0x90, 70, 50)
        link.clear()
        session.linkLost()
        assertFalse(session.playing)
        assertTrue(session.held.isEmpty())
        session.run(2000)
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun close() {
        val session = session()
        session.play()
        session.run(100)
        link.clear()
        session.close()
        assertEquals(listOf(off(60), pedalUp), sent())
    }

    @Test
    fun closeIsIdempotentAndDetaches() {
        val session = session()
        session.close()
        assertNull(link.onMessage)
        link.clear()
        session.close()
        session.play()
        session.seek(2_000_000)
        session.roles = Roles()
        session.setLoop(0, 2_000_000)
        session.pause()
        session.tick()
        session.linkLost()
        assertFalse(session.playing)
        assertNull(session.loop)
        assertTrue(link.sent.isEmpty())
    }

    /** The right hand is the player's, waiting for each note. */
    private fun waiting(song: Arrangement = arr, countIn: Boolean = false) = session(countIn, song).also {
        it.roles = Roles()
        it.waitMode = true
        link.clear()
    }

    private fun press(pitch: Int) = link.feed(0x90, pitch, 80)
    private fun release(pitch: Int) = link.feed(0x80, pitch, 0)

    @Test
    fun waitModeFreezesUntilTheKeyIsPressed() {
        val session = waiting()
        session.play()
        session.run(500)
        assertEquals(0L, session.positionUs)
        press(61)
        session.run(100)
        assertEquals(0L, session.positionUs)
        press(60)
        assertEquals(Mark.PERFECT, session.markOf(0))
        session.run(3000)
        assertEquals(2_000_000L, session.positionUs)
        assertEquals(0, session.stats()!!.missed)
        press(62)
        session.run(10)
        assertEquals(2_010_000L, session.positionUs) // the time spent waiting is not made up
        assertEquals(2, session.stats()!!.perfect)
        assertEquals(1, session.stats()!!.wrong)
    }

    @Test
    fun waitModeWithAllPianoRolesRunsThrough() {
        for (roles in listOf(Roles(Role.PIANO, Role.PIANO), Roles(Role.MUTE, Role.MUTE, Role.MUTE))) {
            val session = waiting()
            session.roles = roles
            assertNull(session.stats())
            assertEquals(Mark.PENDING, session.markOf(0))
            session.play()
            session.run(9001)
            assertTrue(session.ended)
            assertFalse(session.playing)
        }
    }

    @Test
    fun waitModeWithASelfHandWithoutNotesRunsThrough() {
        val session = waiting()
        session.roles = Roles(right = Role.PIANO) // the left hand has no notes
        session.play()
        session.run(9001)
        assertTrue(session.ended)
        assertFalse(session.playing)
    }

    @Test
    fun earlyPressWithinWindowPassesWithoutStopping() {
        val session = waiting()
        session.play()
        press(60)
        session.run(1800)
        press(62)
        assertEquals(Mark.GOOD, session.markOf(1))
        session.run(500)
        assertEquals(2_300_000L, session.positionUs)
    }

    /** The player has the right hand, the piano the left: a long note, then one with the player's second. */
    private val duet = Arrangement(
        Song(
            480, listOf(Track(0, "", 0), Track(1, "", 0)),
            listOf(
                note(72, 0, 500), Note(48, 0, 2_000_000, 90, 1, 0), Note(50, 1_000_000, 500_000, 90, 1, 0),
                note(74, 1000, 1500),
            ),
            emptyList(), listOf(Measure(1, 0, 0)), emptyList(), emptyList(), emptyList(), 2_000_000,
        ),
        Hands(right = 0, left = 1),
    )

    @Test
    fun frozenTimeSendsNothingNewAndResumesCleanly() {
        val session = waiting(duet)
        session.roles = Roles(left = Role.PIANO)
        link.clear()
        session.play()
        session.run(100)
        assertTrue(link.sent.isEmpty()) // the piano's note sounds with the player's
        press(72)
        session.run(2000)
        assertEquals(1_000_000L, session.positionUs)
        assertEquals(listOf(on(48)), sent()) // still sounding, and nothing of the waited-for time
        assertEquals(setOf(48), session.soundingPitches)
        press(74)
        session.run(1100)
        assertEquals(listOf(on(48), on(50), off(50), off(48)), sent())
    }

    @Test
    fun countInIsNotHeldByWaitModeAndForgivesKeys() {
        val session = waiting(countIn = true)
        session.seek(2_000_000)
        session.play()
        press(70) // fiddling during the count-in
        release(70)
        session.run(1000)
        assertEquals(1_000_000L, session.positionUs)
        session.run(2000)
        assertEquals(2_000_000L, session.positionUs)
        assertEquals(0, session.stats()!!.wrong)
    }

    @Test
    fun seekWhileFrozenGoesWhereAsked() {
        val session = waiting()
        session.play()
        session.run(100)
        session.seek(4_000_000)
        assertEquals(4_000_000L, session.positionUs)
        session.run(100)
        assertEquals(4_000_000L, session.positionUs)
        session.seek(1_000_000)
        session.run(2000)
        assertEquals(2_000_000L, session.positionUs)
    }

    @Test
    fun rolesChangeDoesNotBringBackPastNotes() {
        val session = waiting()
        session.play()
        press(60)
        session.run(1000)
        session.roles = Roles(left = Role.MUTE)
        assertEquals(1_000_000L, session.positionUs)
        session.run(3000)
        assertEquals(2_000_000L, session.positionUs)
    }

    @Test
    fun turningWaitModeOffLetsTimeRun() {
        val session = waiting()
        session.play()
        session.run(100)
        session.waitMode = false
        session.run(500)
        assertEquals(500_000L, session.positionUs)
        assertEquals(Mark.MISSED, session.markOf(0))
    }

    @Test
    fun keysWhilePausedAreNotJudged() {
        val session = waiting()
        press(60)
        press(61)
        assertEquals(Mark.PENDING, session.markOf(0))
        assertEquals(0, session.stats()!!.wrong)
    }

    @Test
    fun loopWrapKeepsTheLastPassStats() {
        val session = session()
        session.roles = Roles()
        session.setLoop(2_000_000, 4_000_000)
        session.play()
        assertNull(session.lastStats)
        press(62)
        session.run(500)
        release(62)
        session.run(1500)
        assertEquals(1, session.lastStats!!.perfect)
        assertEquals(500_000L, session.lastStats!!.heldUs)
        assertEquals(0, session.stats()!!.perfect)
        assertEquals(Mark.PENDING, session.markOf(1))
        session.run(2000)
        assertEquals(1, session.lastStats!!.missed)
    }

    @Test
    fun songEndKeepsTheStats() {
        val session = session()
        session.roles = Roles()
        session.seek(6_000_000)
        session.play()
        press(65)
        session.run(3001)
        assertFalse(session.playing)
        assertEquals(1, session.lastStats!!.perfect)
        assertEquals(2_000_000L, session.lastStats!!.heldUs) // still down, capped
        assertEquals(session.lastStats, session.stats())
    }

    @Test
    fun clearingTheLoopJudgesTheRestOfTheSong() {
        val session = waiting()
        session.setLoop(2_000_000, 4_000_000)
        session.play()
        press(62)
        session.run(100)
        session.clearLoop()
        session.run(3000)
        assertEquals(4_000_000L, session.positionUs)
    }

    @Test
    fun pauseThenPlayKeepsStatsAndMarks() {
        val session = session(countIn = true)
        session.roles = Roles()
        session.play()
        session.run(2000) // the count-in
        press(60)
        session.run(500)
        session.pause()
        val before = session.stats()!!
        session.play()
        assertEquals(-1_500_000L, session.positionUs)
        press(70) // during the count-in
        release(70)
        session.run(2200)
        assertEquals(Mark.PERFECT, session.markOf(0))
        assertEquals(before.copy(heldUs = 500_000), session.stats())
        release(60)
        assertEquals(700_000L, session.stats()!!.heldUs) // the count-in neither adds nor takes
    }

    @Test
    fun aKeyReleasedWhilePausedKeepsItsHeldTime() {
        val session = session()
        session.roles = Roles()
        session.play()
        press(60)
        session.run(400)
        session.pause()
        release(60)
        assertEquals(400_000L, session.stats()!!.heldUs)
    }

    @Test
    fun pauseThenPlayKeepsAHalfPressedChord() {
        val chord = Arrangement(
            Song(
                480, listOf(Track(0, "", 0)), listOf(note(60, 0, 500), note(64, 0, 500)),
                emptyList(), listOf(Measure(1, 0, 0)), emptyList(), emptyList(), emptyList(), 500_000,
            ),
            Hands(right = 0, left = null),
        )
        val session = waiting(chord, countIn = true)
        session.play()
        session.run(2000) // the count-in
        press(60)
        session.pause()
        session.play()
        session.run(2000)
        press(64)
        session.run(500)
        assertEquals(500_000L, session.positionUs)
    }

    @Test
    fun seekStartsANewPass() {
        val session = session()
        session.roles = Roles()
        session.play()
        press(60)
        session.run(100)
        session.pause()
        session.seek(0)
        assertEquals(Mark.PENDING, session.markOf(0))
        assertEquals(0, session.stats()!!.perfect)
    }

    @Test
    fun loopChangeStartsANewPass() {
        val session = session()
        session.roles = Roles()
        session.play()
        press(60)
        session.run(100)
        session.pause()
        session.setLoop(0, 4_000_000)
        session.play()
        assertEquals(0, session.stats()!!.perfect)
    }

    @Test
    fun aLoopSetBehindThePositionReportsNoEmptyPass() {
        val session = session()
        session.roles = Roles()
        session.play()
        session.run(5000)
        session.setLoop(0, 2_000_000)
        session.tick()
        assertNull(session.lastStats)
    }

    @Test
    fun sameKeyOnTwoChannelsIsJudgedOnce() {
        val session = session()
        session.roles = Roles()
        var keys = 0
        session.onKey = { _, _, _, _ -> keys++ }
        session.play()
        link.feed(0x90, 60, 80)
        link.feed(0x91, 60, 80)
        assertEquals(1, session.stats()!!.perfect)
        assertEquals(0, session.stats()!!.wrong)
        session.run(200)
        link.feed(0x80, 60, 0)
        session.run(200)
        link.feed(0x81, 60, 0)
        assertEquals(200_000L, session.stats()!!.heldUs)
        assertEquals(2, keys)
    }

    @Test
    fun anEarlyPressBeforeTheStartScores() {
        val session = session(countIn = true)
        session.roles = Roles()
        session.seek(2_000_000)
        session.play()
        session.run(1850)
        press(62)
        assertEquals(Mark.GOOD, session.markOf(1))
        assertEquals(0, session.stats()!!.wrong)
    }

    @Test
    fun windowsFollowTheSpeed() {
        val session = session()
        session.roles = Roles()
        session.speed = 0.5
        session.play()
        session.run(3600) // 200 ms of song before the second note
        press(62)
        release(62)
        assertEquals(Mark.PENDING, session.markOf(1))
        session.run(200)
        press(62)
        assertEquals(Mark.GOOD, session.markOf(1))
        assertEquals(1, session.stats()!!.wrong)
    }

    @Test
    fun enablingWaitModeNeverMovesTimeBackwards() {
        val session = session()
        session.roles = Roles()
        session.play()
        session.run(2100) // the second note is late but still within reach
        session.waitMode = true
        assertEquals(2_100_000L, session.positionUs)
        assertEquals(Mark.MISSED, session.markOf(1))
        session.run(3000)
        assertEquals(4_000_000L, session.positionUs)
    }

    @Test
    fun enablingWaitModeWhilePausedDoesNotHoldTheCountIn() {
        val session = session(countIn = true)
        session.roles = Roles()
        session.seek(0)
        session.play()
        session.run(4100)
        session.pause()
        session.waitMode = true
        session.play()
        session.run(2500)
        assertEquals(2_600_000L, session.positionUs)
    }

    @Test
    fun heldFollowsIncomingNotes() {
        val session = session()
        val keys = mutableListOf<List<Any>>()
        session.onKey = { pitch, down, velocity, songUs -> keys += listOf(pitch, down, velocity, songUs) }
        session.seek(2_000_000)
        link.feed(0x93, 60, 40)
        val snapshot = session.held
        assertEquals(setOf(60), snapshot)
        link.feed(0x83, 60, 64)
        assertTrue(session.held.isEmpty())
        assertEquals(setOf(60), snapshot)
        link.feed(0x90, 61, 30)
        link.feed(0x90, 61, 0)
        assertTrue(session.held.isEmpty())
        link.feed(0xB0, 64, 127)
        assertEquals(
            listOf(
                listOf(60, true, 40, 2_000_000L), listOf(60, false, 0, 2_000_000L),
                listOf(61, true, 30, 2_000_000L), listOf(61, false, 0, 2_000_000L),
            ),
            keys,
        )
    }

    @Test
    fun neverEchoesIncoming() {
        val session = session()
        session.play()
        session.run(100)
        link.clear()
        link.feed(0x90, 72, 100)
        link.feed(0x80, 72, 0)
        link.feed(0xB0, 64, 127)
        session.tick()
        assertTrue(link.sent.isEmpty())
    }

    @Test
    fun hitsAreReportedForJudgedKeys() {
        val session = session()
        session.roles = Roles()
        val hits = ArrayList<Pair<Int, Hit>>()
        session.onHit = { pitch, hit -> hits += pitch to hit }
        press(61) // paused: not judged
        release(61)
        session.play()
        press(60)
        press(61)
        release(60)
        assertEquals(listOf(60 to Hit.PERFECT, 61 to Hit.WRONG), hits)
    }

    @Test
    fun playCanSkipTheCountInOnce() {
        val session = session(countIn = true)
        session.seek(2_000_000)
        session.play(countingIn = false)
        assertEquals(2_000_000L, session.positionUs)
        session.pause()
        assertTrue(session.countIn)
        session.play()
        assertEquals(0L, session.positionUs) // one measure early again
    }


    @Test
    fun missesAreReportedOnceAndOutsideTheLock() {
        val session = session()
        session.roles = Roles()
        val missed = ArrayList<Int>()
        var free = true
        session.onMiss = { pitch ->
            missed += pitch
            // Another thread can use the session while the listener runs.
            val other = Thread { session.positionUs }
            other.start()
            other.join(1000)
            free = free && !other.isAlive
        }
        session.play()
        session.run(300)
        assertEquals(emptyList<Int>(), missed)
        session.run(2)
        assertEquals(listOf(60), missed)
        session.run(100)
        assertEquals(listOf(60), missed)
        assertTrue(free)
    }

    @Test
    fun missesAtTheEndOfAPassAreReported() {
        val session = session()
        session.roles = Roles()
        val missed = ArrayList<Int>()
        session.onMiss = { missed += it }
        session.seek(6_000_000)
        session.play()
        session.run(100)
        session.setLoop(6_000_000, 6_100_000) // judged anew from here: nothing left to miss
        session.clearLoop()
        session.seek(6_000_000)
        now += 5_000_000_000 // one late tick ends the song
        session.tick()
        assertEquals(listOf(65), missed)
    }

    @Test
    fun marksAreCopiedForARange() {
        val session = session()
        session.roles = Roles()
        session.play()
        press(60)
        session.run(2_400)
        val marks = Array(4) { Mark.GOOD }
        session.marksInto(0, 3, marks)
        assertEquals(listOf(Mark.PERFECT, Mark.MISSED, Mark.PENDING, Mark.GOOD), marks.toList())
        session.marksInto(1, 4, marks)
        assertEquals(listOf(Mark.MISSED, Mark.PENDING, Mark.PENDING), marks.take(3))
    }


    @Test
    fun aRolesChangeWhilePlayingPressesAHeldPedal() {
        val session = session(song = arrangement(Pedal(0, true), Pedal(5_000_000, false)))
        session.roles = Roles() // nothing for the piano
        session.play()
        session.run(500)
        link.clear()
        session.roles = Roles(right = Role.PIANO)
        session.run(10)
        assertEquals(listOf(pedalDown), sent()) // nothing was pressed, so only the chase
    }

    @Test
    fun aRolesChangeChasesNothingWhereThePedalIsUp() {
        val session = session()
        session.play()
        session.run(1700)
        link.clear()
        session.roles = Roles(left = Role.PIANO, right = Role.PIANO)
        session.run(10)
        assertFalse(pedalDown in sent())
    }

    @Test
    fun aFailingLinkIsReportedOnce() {
        val broken = object : MidiLink by link {
            override fun send(status: Int, data1: Int, data2: Int, atNs: Long) = throw IllegalStateException()
        }
        val errors = ArrayList<Throwable>()
        val session = Session(arr, broken, { now }, pump = false) { errors += it }
        session.roles = Roles(right = Role.PIANO)
        session.countIn = false
        session.play()
        session.tick()
        session.play()
        session.tick()
        assertEquals(listOf(IllegalStateException::class.java), errors.map { it.javaClass })
    }
}
