package com.mybuds.protocol

/** The numbered on/off settings used here, out of those the buds report. See PROTOCOL.md. */
object SwitchId {
    const val GAME_MODE = 0x06
    const val TAP_FOR_PHOTO = 0x0D
    const val DUAL_CONNECTION = 0x11
    const val BASS_WAVE = 0x1D

    val USED = listOf(GAME_MODE, TAP_FOR_PHOTO, DUAL_CONNECTION, BASS_WAVE)
}

/** The built-in equalisers of the Nord Buds 3, by number. Other models number them differently. */
val PRESETS = linkedMapOf(0x03 to "Balanced", 0x04 to "Serenade", 0x05 to "Bass")

data class BassLevel(val min: Int, val max: Int, val value: Int)

data class EqBand(val hertz: Int, val decibels: Int)

data class CustomEq(
    val id: Int,
    val name: String,
    val min: Int,
    val max: Int,
    val bands: List<EqBand>,
)

/** What one gesture does. Bud is 1 for left and 2 for right. */
data class TouchControl(val bud: Int, val button: Int, val gesture: Int, val action: Int) {
    fun sameGesture(other: TouchControl) = bud == other.bud && button == other.button && gesture == other.gesture
}

object Gesture {
    const val SINGLE_TAP = 1
    const val DOUBLE_TAP = 2
    const val TRIPLE_TAP = 3
    const val HOLD = 4
    const val LONG_HOLD = 6
}

object TouchAction {
    const val NONE = 0x00
    const val PLAY_PAUSE = 0x01
    const val ASSISTANT = 0x03
    const val PREVIOUS = 0x05
    const val NEXT = 0x06
    const val NOISE_MODE = 0x08
    const val VOLUME_UP = 0x0B
    const val VOLUME_DOWN = 0x0C
    const val GAME_MODE = 0x11
}

/** A phone or computer the buds know. Its address is dropped, as nothing here needs it. */
data class LinkedDevice(val name: String, val connected: Boolean, val thisPhone: Boolean)

/** Reads the replies about settings. Each gives null for a refusal or a reply it can't make sense of. */
object SettingsReplies {
    /** Status, count, then (setting, 0 or 1) pairs. */
    fun switches(frame: Frame): Map<Int, Boolean>? = read(frame, Command.SWITCHES) {
        List(u8()) { u8() to (u8() == 1) }.toMap()
    }

    fun preset(frame: Frame): Int? = read(frame, Command.EQ_GET) { u8() }

    /** Status, lowest, highest, current. */
    fun bass(frame: Frame): BassLevel? = read(frame, Command.BASS_GET) { BassLevel(s8(), s8(), s8()) }

    /** Status, count, then for each: in use, lowest, highest, id, name, bands. */
    fun customEqs(frame: Frame): List<CustomEq>? = read(frame, Command.CUSTOM_EQ) {
        List(u8()) {
            u8() // Whether it is in use. The preset reply says the same.
            val min = s8()
            val max = s8()
            val id = u8()
            val name = text(u8())
            CustomEq(id, name, min, max, List(u8()) { EqBand(u8() or (u8() shl 8), s8()) })
        }
    }

    fun touchControls(frame: Frame): List<TouchControl>? = read(frame, Command.BUTTONS) {
        List(u8()) { TouchControl(u8(), u8(), u8(), u8()) }
    }

    /** The noise modes that touch and hold goes through, as mode codes added together. */
    fun holdModes(frame: Frame): Int? = read(frame, Command.MODE_GET) {
        if (u8() == HOLD_MODES && u8() == 1) u8() else null
    }

    /**
     * Status, count, then for each: address, length of the rest, state, flags, name.
     * The buds' own announcement is the same with a 6 in place of the status.
     */
    fun linkedDevices(frame: Frame): List<LinkedDevice>? =
        if (Replies.announcesDevices(frame)) parse(frame) { devices() } else read(frame, Command.LINKED_DEVICES) { devices() }

    private fun Reader.devices() =
        List(u8()) {
            skip(ADDRESS_SIZE)
            val rest = u8()
            val state = u8()
            val flags = u8()
            val nameLength = u8()
            val name = text(nameLength)
            skip(rest - nameLength - 3)
            LinkedDevice(name, connected = state == CONNECTED, thisPhone = flags and 1 != 0)
        }

    /** True if a change was accepted, null if this isn't the reply to [command]. */
    fun accepted(frame: Frame, command: Int): Boolean? =
        if (frame.command != command or Command.REPLY) null else frame.payload.firstOrNull() == 0.toByte()

    private fun <T> read(frame: Frame, command: Int, content: Reader.() -> T?): T? =
        if (accepted(frame, command) == true) parse(frame, content) else null

    private fun <T> parse(frame: Frame, content: Reader.() -> T?): T? = try {
        Reader(frame.payload, 1).content()
    } catch (_: IndexOutOfBoundsException) {
        null // Shorter than it said it would be.
    }

    private class Reader(private val bytes: ByteArray, private var at: Int) {
        fun s8() = bytes[at++].toInt()
        fun u8() = s8() and 0xFF
        fun text(length: Int) = String(bytes.copyOfRange(at, at + length).also { skip(length) })
        fun skip(count: Int) {
            if (count < 0 || at + count > bytes.size) throw IndexOutOfBoundsException()
            at += count
        }
    }

    private const val ADDRESS_SIZE = 6

    /** Numbered like Android's own Bluetooth states. */
    private const val CONNECTED = 2
}

/** Starts a mode request about the modes touch and hold goes through. 1 is for the mode in use. */
internal const val HOLD_MODES = 2
