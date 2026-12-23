package com.mybuds

import com.mybuds.link.BudsLink
import com.mybuds.protocol.Command
import com.mybuds.protocol.Frame
import com.mybuds.protocol.FrameParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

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
        buds.incoming.send(Frame(Command.NOTIFICATION, 0, byteArrayOf(3)).encode())
        advanceUntilIdle()
        assertEquals(4, session.state.value.reportedMode)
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

    /** Behaves like buds at the other end of the link. */
    private class FakeBuds(
        override val label: String,
        private val opens: Boolean = true,
        private val answers: Boolean = true,
        private val needsToken: Boolean = false,
        private val accepted: Set<Int> = setOf(1, 2, 4, 8),
    ) : BudsLink {
        override val incoming = Channel<ByteArray>(Channel.UNLIMITED)
        val received = ArrayList<Int>()
        var closed = false
        var mode = 1
        private var unlocked = !needsToken

        override suspend fun open() {
            if (!opens) throw IOException("refused")
        }

        override suspend fun write(bytes: ByteArray) {
            val frame = FrameParser().feed(bytes).single()
            received += frame.command
            if (frame.command == Command.REGISTER) unlocked = true
            if (!answers || !unlocked) return
            val payload = when (frame.command) {
                Command.BATTERY -> byteArrayOf(0, 3, 1, 100, 2, 100, 3, 70)
                Command.MODE_GET -> byteArrayOf(0, 1, 1, mode.toByte())
                Command.MODE_SET -> {
                    val code = frame.payload[2].toInt()
                    if (code in accepted) mode = code
                    byteArrayOf(if (code in accepted) 0 else 1)
                }
                else -> byteArrayOf(0)
            }
            incoming.trySend(Frame(frame.command or Command.REPLY, frame.seq, payload).encode())
        }

        override fun close() {
            closed = true
            incoming.close()
        }
    }
}
