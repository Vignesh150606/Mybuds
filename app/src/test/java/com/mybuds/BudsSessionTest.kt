package com.mybuds

import com.mybuds.protocol.Command
import com.mybuds.protocol.Frame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BudsSessionTest {
    private val log = ArrayList<String>()

    @Test fun `skips refused and silent links and uses the one that answers`() = runTest {
        val refused = FakeBuds("refused", opens = false)
        val silent = FakeBuds("silent", answers = false)
        val good = FakeBuds("good")
        val session = connect(refused, silent, good)

        assertEquals(Connection.Ready("good"), session.state.value.connection)
        assertEquals(70, session.state.value.battery?.case?.percent)
        assertEquals(1, session.state.value.reportedMode)
        assertTrue(refused.closed && silent.closed && !good.closed)
    }

    @Test fun `asks for the battery before sending any greeting`() = runTest {
        val good = FakeBuds("good")
        connect(good)
        assertEquals(Command.BATTERY, good.received.first())
        assertTrue(Command.HELLO !in good.received && Command.REGISTER !in good.received)
    }

    @Test fun `sends the token when the buds need it`() = runTest {
        val session = connect(FakeBuds("locked", needsToken = true))
        assertEquals(Connection.Ready("locked"), session.state.value.connection)
    }

    @Test fun `tells refused and silent buds apart`() = runTest {
        assertEquals(Connection.Failed(Failure.REFUSED), connect(FakeBuds("a", opens = false)).state.value.connection)
        assertEquals(Connection.Failed(Failure.SILENT), connect(FakeBuds("b", answers = false)).state.value.connection)
    }

    @Test fun `mode changes only once the buds report it`() = runTest {
        val buds = FakeBuds("good", accepted = setOf(1, 2))
        val session = connect(buds)
        session.setMode(2)
        advanceUntilIdle()
        assertEquals(2, session.state.value.reportedMode)
        assertNull(session.state.value.refusedMode)

        session.setMode(8)
        advanceUntilIdle()
        assertEquals(2, session.state.value.reportedMode)
        assertEquals(8, session.state.value.refusedMode)
    }

    @Test fun `a change made on the buds is picked up`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        buds.mode = 4
        buds.announceMode()
        advanceUntilIdle()
        assertEquals(4, session.state.value.reportedMode)
    }

    @Test fun `announcements are never answered with another request`() = runTest {
        val buds = FakeBuds("good")
        connect(buds)
        assertEquals(1, buds.received.count { it == Command.MODE_GET })
        buds.announceMode()
        advanceUntilIdle()
        assertEquals(1, buds.received.count { it == Command.MODE_GET })
    }

    @Test fun `names of other paired devices stay out of the log`() = runTest {
        val buds = FakeBuds("good")
        connect(buds)
        val message = Frame(Command.NOTIFICATION, 0, byteArrayOf(6) + "Pixel".toByteArray()).encode()
        // Split, because the first half alone can't be recognised.
        buds.incoming.send(message.copyOf(12))
        buds.incoming.send(message.copyOfRange(12, message.size))
        advanceUntilIdle()
        assertTrue(log.any { "not logged" in it })
        assertTrue(log.none { "50 69" in it || "78 65 6C" in it })
    }

    @Test fun `checking features only reads`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        buds.received.clear()
        session.checkFeatures()
        advanceUntilIdle()
        assertTrue(log.last() == "Feature check finished")
        // Commands that change something start at 0x0400.
        assertTrue(buds.received.isNotEmpty() && buds.received.all { it < 0x0400 })
    }

    @Test fun `a dropped connection is reported`() = runTest {
        val buds = FakeBuds("good")
        val session = connect(buds)
        buds.incoming.close()
        advanceUntilIdle()
        assertEquals(Connection.Failed(Failure.DROPPED), session.state.value.connection)
        assertTrue(buds.closed)
    }

    private fun TestScope.connect(vararg buds: FakeBuds): BudsSession {
        // Not backgroundScope: advanceUntilIdle() does not wait for work in it.
        val session = BudsSession(CoroutineScope(StandardTestDispatcher(testScheduler)), log::add)
        session.connect(buds.map { { it } })
        advanceUntilIdle()
        return session
    }
}
