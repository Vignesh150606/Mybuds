package com.mybuds.protocol

/** Command codes shared by OnePlus, Oppo and Realme buds. Replies set the top bit. */
object Command {
    const val HELLO = 0x0100
    const val FIRMWARE = 0x0105
    const val BATTERY = 0x0106
    const val WEAR_STATUS = 0x0109
    const val MODE_GET = 0x010C
    const val NOTIFICATION = 0x0204
    const val SUBSCRIBE = 0x0205
    const val MODE_SET = 0x0404
    const val REGISTER = 0x8500

    const val REPLY = 0x8000

    fun name(code: Int): String {
        val base = when (code and REPLY.inv()) {
            HELLO -> "hello"
            FIRMWARE -> "firmware"
            BATTERY -> "battery"
            WEAR_STATUS -> "wear status"
            MODE_GET -> "read mode"
            NOTIFICATION -> "notification"
            SUBSCRIBE -> "subscribe"
            MODE_SET -> "set mode"
            else -> return if (code == REGISTER) "register" else "unknown %04X".format(code)
        }
        return if (code and REPLY != 0) "$base reply" else base
    }
}

/** Numbers each request so replies can be matched to it. */
class RequestFactory {
    private var seq = 0

    fun hello() = request(Command.HELLO)
    fun battery() = request(Command.BATTERY)
    fun firmware() = request(Command.FIRMWARE)
    fun wearStatus() = request(Command.WEAR_STATUS)
    fun readMode() = request(Command.MODE_GET, 0x01, 0x01)
    fun setMode(code: Int) = request(Command.MODE_SET, 0x01, 0x01, code)

    /** Asks the buds to report battery, wear and mode changes on their own. */
    fun subscribe() = request(Command.SUBSCRIBE, 0x09, 0x01, 0x02, 0x03)

    /** Published for one pair of Nord Buds 3 Pro. It may not be valid for other buds. */
    fun register() = request(Command.REGISTER, 0x00, 0xB5, 0x50, 0xA0, 0x69)

    private fun request(command: Int, vararg payload: Int): Frame {
        val frame = Frame(command, seq, ByteArray(payload.size) { payload[it].toByte() })
        seq = (seq + 1) and 0xFF
        return frame
    }
}

data class BatteryLevel(val percent: Int, val charging: Boolean)

data class Battery(val left: BatteryLevel?, val right: BatteryLevel?, val case: BatteryLevel?)

/** The one mode code that every published source agrees on. */
const val TRANSPARENCY_MODE = 0x02

object Replies {
    /** Payload: status, count, then (part, level) pairs. The level's top bit means charging. */
    fun battery(frame: Frame): Battery? {
        val p = frame.payload
        if (frame.command != Command.BATTERY or Command.REPLY || p.size < 2 || p[0] != 0.toByte()) return null
        val levels = HashMap<Int, BatteryLevel>()
        for (i in 2 until p.size - 1 step 2) {
            val raw = p[i + 1].toInt() and 0xFF
            levels[p[i].toInt()] = BatteryLevel(raw and 0x7F, raw and 0x80 != 0)
        }
        return Battery(levels[1], levels[2], levels[3])
    }

    /** The current mode code, or null if this isn't a successful mode reply. */
    fun mode(frame: Frame): Int? {
        val p = frame.payload
        if (frame.command != Command.MODE_GET or Command.REPLY) return null
        if (p.size !in 3..4 || p[0] != 0.toByte() || p[1] != 1.toByte()) return null
        return p.last().toInt() and 0xFF
    }

    /** True if accepted, false if refused, null if this isn't the reply to a mode change. */
    fun modeAccepted(frame: Frame): Boolean? =
        if (frame.command != Command.MODE_SET or Command.REPLY) null
        else frame.payload.firstOrNull() == 0.toByte()
}
