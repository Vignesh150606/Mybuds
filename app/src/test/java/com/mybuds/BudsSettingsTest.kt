package com.mybuds

import com.mybuds.protocol.BassLevel
import com.mybuds.protocol.Command
import com.mybuds.protocol.EqBand
import com.mybuds.protocol.Frame
import com.mybuds.protocol.Gesture
import com.mybuds.protocol.LinkedDevice
import com.mybuds.protocol.Replies
import com.mybuds.protocol.SettingsReplies
import com.mybuds.protocol.SwitchId
import com.mybuds.protocol.TouchAction
import com.mybuds.protocol.TouchControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BudsSettingsTest {
    private val log = ArrayList<String>()

    @Test fun `nothing is known until it has been read`() = runTest {
        assertEquals(BudsSettings(), connect(FakeBuds("good")).state.value.settings)
    }

    @Test fun `reads how the sound is set up`() = runTest {
        val session = connect(FakeBuds("good"))
        session.readSound()
        advanceUntilIdle()
        val settings = session.state.value.settings
        assertEquals(5, settings.preset)
        assertEquals(BassLevel(0, 10, 4), settings.bass)
        assertEquals(true, settings.switches[SwitchId.BASS_WAVE])
        assertEquals(false, settings.switches[SwitchId.GAME_MODE])

        val custom = settings.customEqs!!.single()
        assertEquals(7, custom.id)
        assertEquals("Custom1", custom.name)
        assertEquals(-6 to 6, custom.min to custom.max)
        assertEquals(
            listOf(EqBand(62, 3), EqBand(250, 0), EqBand(1000, -1), EqBand(4000, -1), EqBand(8000, -3), EqBand(16000, 3)),
            custom.bands,
        )
    }

    @Test fun `a switch follows what the buds say`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        session.setSwitch(SwitchId.GAME_MODE, true)
        advanceUntilIdle()
        assertEquals(1, buds.switches[SwitchId.GAME_MODE])
        assertEquals(true, session.state.value.settings.switches[SwitchId.GAME_MODE])
        assertFalse(session.state.value.changeFailed)
    }

    @Test fun `a refused change keeps the old value and says so`() = runTest {
        val session = connect(FakeBuds("good", refuses = setOf(Command.SWITCH_SET)))
        session.setSwitch(SwitchId.GAME_MODE, true)
        advanceUntilIdle()
        assertEquals(false, session.state.value.settings.switches[SwitchId.GAME_MODE])
        assertTrue(session.state.value.changeFailed)
    }

    @Test fun `an unanswered change says so, and the next good one clears it`() = runTest {
        val session = connect(FakeBuds("good", ignores = setOf(Command.BASS_SET)))
        session.setBass(BassLevel(0, 10, 9))
        advanceUntilIdle()
        assertEquals(4, session.state.value.settings.bass?.value)
        assertTrue(session.state.value.changeFailed)

        session.setPreset(3)
        advanceUntilIdle()
        assertEquals(3, session.state.value.settings.preset)
        assertFalse(session.state.value.changeFailed)
    }

    @Test fun `a late reply does not pass for the answer to a newer request`() = runTest {
        val buds = FakeBuds("good", refuses = setOf(Command.EQ_SET))
        val session = connect(buds)
        buds.lateReply = Frame(Command.EQ_SET or Command.REPLY, 0xF0, byteArrayOf(0))
        session.setPreset(3)
        advanceUntilIdle()
        assertTrue(session.state.value.changeFailed)
    }

    @Test fun `an equaliser that is gone is not asked for`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        session.useSound(9)
        advanceUntilIdle()
        assertTrue(Command.EQ_SET !in buds.received && Command.CUSTOM_EQ_SET !in buds.received)
        session.useSound(7)
        advanceUntilIdle()
        assertEquals(7, buds.preset)
    }

    @Test fun `each equaliser shows its own bass strength`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        session.readSound()
        session.setBass(BassLevel(0, 10, 9))
        advanceUntilIdle()
        assertEquals(9, session.state.value.settings.bass?.value)
        session.setPreset(3)
        advanceUntilIdle()
        assertEquals(4, session.state.value.settings.bass?.value)
        session.useSound(7)
        advanceUntilIdle()
        session.setPreset(5)
        advanceUntilIdle()
        assertEquals(9, session.state.value.settings.bass?.value)
    }

    @Test fun `the device list follows the buds' own announcement`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        session.readConnections()
        advanceUntilIdle()
        val laptop = FakeBuds.LINKED.hexToBytes().also { it[0] = 6 }
        assertFalse(session.state.value.settings.linkedDevices!![1].connected)
        laptop[laptop.size - 9] = 2 // The laptop's state.
        val asked = buds.received.size
        buds.announce(laptop)
        advanceUntilIdle()
        assertTrue(session.state.value.settings.linkedDevices!![1].connected)
        assertEquals(asked, buds.received.size)
    }

    @Test fun `bass changes only the level`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        session.setBass(BassLevel(0, 10, 9))
        advanceUntilIdle()
        assertEquals(listOf<Byte>(0, 10, 9), buds.bass.toList())
        assertEquals(9, session.state.value.settings.bass?.value)
    }

    @Test fun `saving a custom equaliser unchanged sends back exactly what the buds had`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        session.readSound()
        advanceUntilIdle()
        val before = buds.customEqs.single().toList()
        session.useCustomEq(session.state.value.settings.customEqs!!.single())
        advanceUntilIdle()
        assertEquals(before, buds.customEqs.single().toList())
        assertEquals(7, session.state.value.settings.preset)
    }

    @Test fun `custom equalisers can be added and deleted without touching the others`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        session.readSound()
        advanceUntilIdle()
        val first = session.state.value.settings.customEqs!!.single()
        session.addCustomEq(first.copy(id = 0, name = "Night é"))
        advanceUntilIdle()
        val added = session.state.value.settings.customEqs!!
        assertEquals(listOf(first, first.copy(id = 8, name = "Night é")), added)

        session.deleteCustomEq(added[1])
        advanceUntilIdle()
        assertEquals(listOf(first), session.state.value.settings.customEqs)
    }

    @Test fun `changing one gesture leaves the other nine alone`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        session.readTouch()
        advanceUntilIdle()
        val before = session.state.value.settings.touch!!
        assertEquals(10, before.size)

        val changed = TouchControl(1, 1, Gesture.DOUBLE_TAP, TouchAction.GAME_MODE)
        session.setTouch(changed)
        advanceUntilIdle()
        val after = session.state.value.settings.touch!!
        assertEquals(listOf(changed), after - before.toSet())
        assertEquals(before.filterNot { it.sameGesture(changed) }, after - changed)
    }

    @Test fun `the modes for touch and hold are not mistaken for the current mode`() = runTest {
        val session = connect(FakeBuds("good"))
        session.setHoldModes(5)
        advanceUntilIdle()
        assertEquals(5, session.state.value.settings.holdModes)
        assertEquals(1, session.state.value.reportedMode)
        assertNull(Replies.mode(Frame(Command.MODE_GET or Command.REPLY, 0, byteArrayOf(0, 2, 1, 7))))
    }

    @Test fun `linked devices are shown but never logged`() = runTest {
        val session = connect(FakeBuds("good"))
        session.readConnections()
        advanceUntilIdle()
        assertEquals(
            listOf(LinkedDevice("Phone", connected = true, thisPhone = true), LinkedDevice("Laptop", connected = false, thisPhone = false)),
            session.state.value.settings.linkedDevices,
        )
        // The names and the first address, as bytes.
        assertTrue(log.none { "50 68 6F 6E 65" in it || "4C 61 70" in it || "01 02 03 04 05 06" in it })
    }

    @Test fun `find stops when told to`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        session.startFinding()
        advanceTimeBy(5_000)
        assertTrue(buds.finding && session.state.value.finding)
        session.stopFinding()
        advanceTimeBy(1_000)
        assertFalse(buds.finding || session.state.value.finding)
    }

    @Test fun `find stops by itself after half a minute`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        session.startFinding()
        advanceTimeBy(29_000)
        assertTrue(buds.finding)
        advanceTimeBy(2_000)
        assertFalse(buds.finding || session.state.value.finding)
    }

    @Test fun `a find that isn't answered can still be stopped, and a refused one isn't shown as playing`() = runTest {
        val silent = connect(FakeBuds("silent", ignores = setOf(Command.FIND)))
        silent.startFinding()
        advanceTimeBy(10_000)
        assertTrue(silent.state.value.finding)

        val refusing = connect(FakeBuds("refusing", refuses = setOf(Command.FIND)))
        refusing.startFinding()
        advanceTimeBy(1_000)
        assertFalse(refusing.state.value.finding)
    }

    @Test fun `find is stopped after the connection drops and comes back`() = runTest {
        val first = FakeBuds("first")
        val session = connect(first)
        session.startFinding()
        advanceTimeBy(1_000)
        first.incoming.close()
        advanceTimeBy(1_000)
        val second = FakeBuds("second").apply { finding = true }
        session.connect(listOf({ second }))
        advanceTimeBy(5_000)
        assertFalse(second.finding)
    }

    @Test fun `knows whether a bud is in an ear`() {
        val reply = Command.WEAR_STATUS or Command.REPLY
        assertEquals(true, Replies.inEar(Frame(reply, 0, "00 03 01 03 02 03 03 04".hexToBytes())))
        assertEquals(true, Replies.inEar(Frame(Command.NOTIFICATION, 0, "02 03 01 01 02 03 03 04".hexToBytes())))
        assertEquals(false, Replies.inEar(Frame(reply, 0, "00 03 01 01 02 00 03 06".hexToBytes())))
        assertNull(Replies.inEar(Frame(Command.NOTIFICATION, 0, "01 03 01 32 02 32 03 01".hexToBytes())))
    }

    @Test fun `a cut-off reply is ignored`() {
        val whole = ("00 01 00 " + FakeBuds.CUSTOM_EQ).hexToBytes()
        for (size in 1 until whole.size) {
            assertNull(SettingsReplies.customEqs(Frame(Command.CUSTOM_EQ or Command.REPLY, 0, whole.copyOf(size))))
        }
        assertNull(SettingsReplies.linkedDevices(Frame(Command.LINKED_DEVICES or Command.REPLY, 0, FakeBuds.LINKED.hexToBytes().copyOf(20))))
    }

    @Test fun `a mode change goes ahead between reads`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        buds.received.clear()
        session.readSound()
        session.setMode(4)
        advanceUntilIdle()
        assertTrue(buds.received.indexOf(Command.MODE_SET) < buds.received.indexOf(Command.BASS_GET))
    }

    private fun TestScope.connect(buds: FakeBuds): BudsSession {
        // Not backgroundScope: advanceUntilIdle() does not wait for work in it.
        val session = BudsSession(CoroutineScope(StandardTestDispatcher(testScheduler)), log::add)
        session.connect(listOf({ buds }))
        advanceUntilIdle()
        return session
    }
}
