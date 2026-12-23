package com.mybuds.protocol

/**
 * One message to or from the buds.
 *
 * On the wire: `AA | length | flags(2) | command(2, LE) | seq | payload length(2, LE) | payload`.
 * `length` is a LEB128 varint counting everything after itself.
 */
class Frame(val command: Int, val seq: Int, val payload: ByteArray = ByteArray(0)) {

    fun encode(): ByteArray {
        val body = byteArrayOf(
            0, 0,
            command.toByte(), (command shr 8).toByte(),
            seq.toByte(),
            payload.size.toByte(), (payload.size shr 8).toByte(),
        ) + payload
        return byteArrayOf(PREAMBLE) + encodeVarint(body.size) + body
    }

    override fun toString() = "Frame(%04X, seq=%02X, [%s])".format(command, seq, payload.toHex())

    companion object {
        const val PREAMBLE: Byte = 0xAA.toByte()
        const val HEADER_SIZE = 7

        private fun encodeVarint(value: Int): ByteArray {
            var rest = value
            val out = ArrayList<Byte>(2)
            do {
                val low = rest and 0x7F
                rest = rest ushr 7
                out += (if (rest != 0) low or 0x80 else low).toByte()
            } while (rest != 0)
            return out.toByteArray()
        }
    }
}

/** Reassembles frames from a byte stream that may split, join or corrupt them. */
class FrameParser {
    private var buffer = ByteArray(0)

    fun feed(bytes: ByteArray): List<Frame> {
        buffer += bytes
        val frames = ArrayList<Frame>()
        while (true) {
            val start = buffer.indexOf(Frame.PREAMBLE)
            if (start < 0) {
                buffer = ByteArray(0)
                return frames
            }
            if (start > 0) buffer = buffer.copyOfRange(start, buffer.size)

            when (val result = readFrame()) {
                Result.NeedMore -> return frames
                Result.Invalid -> buffer = buffer.copyOfRange(1, buffer.size)
                is Result.Complete -> {
                    frames += result.frame
                    buffer = buffer.copyOfRange(result.size, buffer.size)
                }
            }
        }
    }

    private sealed interface Result {
        data object NeedMore : Result
        data object Invalid : Result
        class Complete(val frame: Frame, val size: Int) : Result
    }

    private fun readFrame(): Result {
        if (buffer.size < 2) return Result.NeedMore
        var length = u8(1) and 0x7F
        var body = 2
        if (u8(1) and 0x80 != 0) {
            if (buffer.size < 3) return Result.NeedMore
            if (u8(2) and 0x80 != 0) return Result.Invalid
            length = length or (u8(2) shl 7)
            body = 3
        }
        if (length < Frame.HEADER_SIZE || length > MAX_BODY) return Result.Invalid
        // Check the flags as soon as they arrive, so a stray AA can't stall the stream.
        if (buffer.size > body && u8(body) != 0 && u8(body) != 4) return Result.Invalid
        if (buffer.size > body + 1 && u8(body + 1) != 0) return Result.Invalid
        if (buffer.size < body + length) return Result.NeedMore

        // Some firmware reports a wrong payload length, so the outer length decides.
        val payload = buffer.copyOfRange(body + Frame.HEADER_SIZE, body + length)
        val frame = Frame(u8(body + 2) or (u8(body + 3) shl 8), u8(body + 4), payload)
        return Result.Complete(frame, body + length)
    }

    private fun u8(index: Int) = buffer[index].toInt() and 0xFF

    private companion object {
        const val MAX_BODY = 2048
    }
}

fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }
