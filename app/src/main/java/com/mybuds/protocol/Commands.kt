package com.mybuds.protocol

/** Command codes shared by OnePlus, Oppo and Realme buds. Replies set the top bit. */
object Command {
    const val HELLO = 0x0100
    const val FIRMWARE = 0x0105
    const val BATTERY = 0x0106
    const val BUTTONS = 0x0108
    const val WEAR_STATUS = 0x0109
    const val MODE_GET = 0x010C
    const val SWITCHES = 0x010D
    const val EQ_GET = 0x010F
    const val LINKED_DEVICES = 0x0112
    const val CUSTOM_EQ = 0x0122
    const val BASS_GET = 0x0124
    const val EVENTS = 0x0200
    const val NOTIFICATION = 0x0204
    const val SUBSCRIBE = 0x0205
    const val FIND = 0x0400
    const val BUTTONS_SET = 0x0401
    const val SWITCH_SET = 0x0403
    const val MODE_SET = 0x0404
    const val EQ_SET = 0x0406
    const val CUSTOM_EQ_SET = 0x0418
    const val BASS_SET = 0x041B
    const val REGISTER = 0x8500

    const val REPLY = 0x8000

    fun name(code: Int): String {
        val base = when (code and REPLY.inv()) {
            HELLO -> "features"
            FIRMWARE -> "firmware"
            BATTERY -> "battery"
            BUTTONS -> "buttons"
            WEAR_STATUS -> "wear status"
            MODE_GET -> "read mode"
            SWITCHES -> "switches"
            EQ_GET -> "equaliser"
            LINKED_DEVICES -> "linked devices"
            CUSTOM_EQ -> "custom equaliser"
            BASS_GET -> "bass"
            EVENTS -> "events"
            NOTIFICATION -> "notification"
            SUBSCRIBE -> "subscribe"
            FIND -> "find"
            BUTTONS_SET -> "set button"
            SWITCH_SET -> "set switch"
            MODE_SET -> "set mode"
            EQ_SET -> "set equaliser"
            CUSTOM_EQ_SET -> "set custom equaliser"
            BASS_SET -> "set bass"
            else -> return if (code == REGISTER) "register" else "unknown %04X".format(code)
        }
        return if (code and REPLY != 0) "$base reply" else base
    }
}

/** Numbers each request so replies can be matched to it. */
class RequestFactory {
    private var seq = 0

    /** Also a greeting: the answer lists what the buds support, one bit per feature. */
    fun hello() = request(Command.HELLO)
    fun battery() = request(Command.BATTERY)
    fun firmware() = request(Command.FIRMWARE)
    fun wearStatus() = request(Command.WEAR_STATUS)
    fun readMode() = request(Command.MODE_GET, 0x01, 0x01)
    fun holdModes() = request(Command.MODE_GET, HOLD_MODES, 0x01)
    fun events() = request(Command.EVENTS)
    fun equaliser() = request(Command.EQ_GET)
    fun customEqualiser() = request(Command.CUSTOM_EQ)
    fun bass() = request(Command.BASS_GET)
    fun linkedDevices() = request(Command.LINKED_DEVICES)

    /** What each touch gesture does, for the case (3), left (1) and right (2). */
    fun buttons() = request(Command.BUTTONS, 0x03, 0x02, 0x03, 0x01)

    /** Whether each numbered setting is on. */
    fun switches(ids: List<Int>) = request(Command.SWITCHES, ids.size, *ids.toIntArray())
    fun setMode(code: Int) = request(Command.MODE_SET, 0x01, 0x01, code)
    fun setHoldModes(codes: Int) = request(Command.MODE_SET, HOLD_MODES, 0x01, codes)
    fun setSwitch(id: Int, on: Boolean) = request(Command.SWITCH_SET, id, if (on) 1 else 0)
    fun setPreset(id: Int) = request(Command.EQ_SET, id)
    fun setBass(level: BassLevel) = request(Command.BASS_SET, level.min, level.max, level.value)
    fun setTouch(control: TouchControl) =
        request(Command.BUTTONS_SET, 1, control.bud, control.button, control.gesture, control.action)

    /** Adding ignores the id: the buds choose one. */
    fun addCustomEq(eq: CustomEq) = customEq(1, eq)

    /** Also switches to it. */
    fun useCustomEq(eq: CustomEq) = customEq(2, eq)
    fun deleteCustomEq(eq: CustomEq) = customEq(3, eq)

    /** Makes the buds play a sound that is loud on purpose. */
    fun find(on: Boolean) = request(Command.FIND, if (on) 1 else 0)

    private fun customEq(action: Int, eq: CustomEq): Frame {
        val name = eq.name.toByteArray().map { it.toInt() }
        val bands = eq.bands.flatMap { listOf(it.hertz, it.hertz shr 8, it.decibels) }
        val payload = listOf(action, eq.min, eq.max, eq.id, name.size) + name + eq.bands.size + bands
        return request(Command.CUSTOM_EQ_SET, *payload.toIntArray())
    }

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

// Confirmed by ear on real Nord Buds 3. Other models use these codes differently, and the published
// ones for the Nord Buds 3 Pro have transparency and off the other way round.
const val ANC_MODE = 0x01
const val OFF_MODE = 0x02
const val TRANSPARENCY_MODE = 0x04

object Replies {
    /** Whether this lists the names and addresses of other devices paired with the buds. */
    fun isPrivate(frame: Frame) = frame.command == Command.LINKED_DEVICES or Command.REPLY || announcesDevices(frame)

    /** Sent by the buds themselves when a device connects or disconnects. */
    fun announcesDevices(frame: Frame) = frame.command == Command.NOTIFICATION && frame.payload.firstOrNull() == 6.toByte()

    /**
     * Payload: status, count, then (part, level) pairs. The level's top bit means charging.
     * The buds' own announcement is the same with a 1, for battery, in place of the status.
     */
    fun battery(frame: Frame): Battery? {
        val p = frame.payload
        val first = when (frame.command) {
            Command.BATTERY or Command.REPLY -> 0
            Command.NOTIFICATION -> 1
            else -> return null
        }
        if (p.size < 2 || p[0].toInt() != first) return null
        val levels = HashMap<Int, BatteryLevel>()
        for (i in 2 until p.size - 1 step 2) {
            val raw = p[i + 1].toInt() and 0xFF
            levels[p[i].toInt()] = BatteryLevel(raw and 0x7F, raw and 0x80 != 0)
        }
        return Battery(levels[1], levels[2], levels[3])
    }

    /** Whether either bud is in an ear. Payload: status or 2 for an announcement, count, then (part, flags) pairs. */
    fun inEar(frame: Frame): Boolean? {
        val p = frame.payload
        val first = when (frame.command) {
            Command.WEAR_STATUS or Command.REPLY -> 0
            Command.NOTIFICATION -> 2
            else -> return null
        }
        if (p.size < 4 || p[0].toInt() != first) return null
        return p.drop(2).chunked(2).any { it.size == 2 && it[0] in 1..2 && it[1].toInt() and IN_EAR != 0 }
    }

    private const val IN_EAR = 2

    /** The current mode code, from a successful reply or the buds' own announcement. */
    fun mode(frame: Frame): Int? {
        val p = frame.payload
        // Announcement: 3 for mode, then the same fields as a reply.
        if (frame.command == Command.NOTIFICATION) {
            return if (p.size == 4 && p[0] == 3.toByte() && p[1] == 1.toByte()) p[3].toInt() and 0xFF else null
        }
        if (frame.command != Command.MODE_GET or Command.REPLY) return null
        if (p.size !in 3..4 || p[0] != 0.toByte() || p[1] != 1.toByte()) return null
        return p.last().toInt() and 0xFF
    }

    /** True if accepted, false if refused, null if this isn't the reply to a mode change. */
    fun modeAccepted(frame: Frame): Boolean? =
        if (frame.command != Command.MODE_SET or Command.REPLY) null
        else frame.payload.firstOrNull() == 0.toByte()
}
