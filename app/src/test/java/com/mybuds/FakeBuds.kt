package com.mybuds

import com.mybuds.link.BudsLink
import com.mybuds.protocol.Command
import com.mybuds.protocol.Frame
import com.mybuds.protocol.FrameParser
import kotlinx.coroutines.channels.Channel
import java.io.IOException

/** Behaves like buds at the other end of the link. */
class FakeBuds(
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
    var leftPercent = 100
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
            Command.BATTERY -> byteArrayOf(0, 3, 1, leftPercent.toByte(), 2, 100, 3, 70)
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
