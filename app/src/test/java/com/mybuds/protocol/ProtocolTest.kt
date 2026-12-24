package com.mybuds.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    private val batteryReply = hex("AA0F000006810208000003016402640346")

    // Captured Nord Buds 3 Pro packets.

    @Test fun `set mode matches captured packets`() {
        assertEquals("AA 0A 00 00 04 04 42 03 00 01 01 02", Frame(Command.MODE_SET, 0x42, hex("010102")).encode().toHex())
        assertEquals("AA 0A 00 00 04 04 44 03 00 01 01 01", Frame(Command.MODE_SET, 0x44, hex("010101")).encode().toHex())
    }

    @Test fun `register and battery match captured packets`() {
        assertEquals("AA 0C 00 00 00 85 41 05 00 00 B5 50 A0 69", Frame(Command.REGISTER, 0x41, hex("00B550A069")).encode().toHex())
        assertEquals("AA 07 00 00 06 01 25 00 00", Frame(Command.BATTERY, 0x25).encode().toHex())
    }

    @Test fun `requests carry the right payload and count up`() {
        val requests = RequestFactory()
        assertEquals("AA 0A 00 00 04 04 00 03 00 01 01 08", requests.setMode(8).encode().toHex())
        assertEquals("AA 09 00 00 0C 01 01 02 00 01 01", requests.readMode().encode().toHex())
        repeat(254) { requests.battery() }
        assertEquals(0, requests.battery().seq)
    }

    @Test fun `long frames use a two byte length and survive a round trip`() {
        val payload = ByteArray(200) { it.toByte() }
        val bytes = Frame(0x0402, 7, payload).encode()
        assertEquals("AA CF 01", bytes.copyOf(3).toHex())
        assertEquals(payload.toHex(), FrameParser().feed(bytes).single().payload.toHex())
    }

    // Parser.

    @Test fun `joined frames are separated`() {
        val frames = FrameParser().feed(batteryReply + Frame(Command.HELLO, 1).encode())
        assertEquals(listOf(0x8106, 0x0100), frames.map { it.command })
    }

    @Test fun `frames split at any point are reassembled`() {
        for (cut in 1 until batteryReply.size) {
            val parser = FrameParser()
            assertTrue("cut $cut", parser.feed(batteryReply.copyOf(cut)).isEmpty())
            assertEquals("cut $cut", 0x8106, parser.feed(batteryReply.copyOfRange(cut, batteryReply.size)).single().command)
        }
    }

    @Test fun `garbage and stray preambles are skipped`() {
        val frames = FrameParser().feed(hex("0102AAFFFFAA50BB") + batteryReply)
        assertEquals(0x8106, frames.single().command)
    }

    @Test fun `outer length wins when the inner one is wrong`() {
        val frame = FrameParser().feed(hex("AA0900000402033500F47B")).single()
        assertEquals("F4 7B", frame.payload.toHex())
    }

    // Replies.

    @Test fun `battery reads left, right and case`() {
        val battery = Replies.battery(FrameParser().feed(batteryReply).single())
        assertEquals(Battery(BatteryLevel(100, false), BatteryLevel(100, false), BatteryLevel(70, false)), battery)
    }

    @Test fun `battery handles charging and missing parts`() {
        val battery = Replies.battery(Frame(0x8106, 0, hex("000101D0")))
        assertEquals(Battery(BatteryLevel(80, true), null, null), battery)
    }

    @Test fun `mode is read from both reply lengths`() {
        assertEquals(2, Replies.mode(Frame(0x810C, 0, hex("00010102"))))
        assertEquals(8, Replies.mode(Frame(0x810C, 0, hex("000108"))))
    }

    // Captured from real Nord Buds 3.

    @Test fun `mode is read from a reply and an announcement`() {
        val frames = FrameParser().feed(hex("AA0B00000C81F4040000010102" + "AA0B00000402FF040003010102"))
        assertEquals(listOf(2, 2), frames.map(Replies::mode))
    }

    @Test fun `battery is read from a reply and an announcement`() {
        val frames = FrameParser().feed(hex("AA0F000006810008000003013C023C0301" + "AA0F000004021808000103013C023C0301"))
        val expected = Battery(BatteryLevel(60, false), BatteryLevel(60, false), BatteryLevel(1, false))
        assertEquals(listOf(expected, expected), frames.map(Replies::battery))
    }

    @Test fun `other settings, errors and commands are not read as a mode`() {
        assertNull(Replies.mode(Frame(0x810C, 0, hex("0002010A"))))
        assertNull(Replies.mode(Frame(0x810C, 0, hex("01010102"))))
        assertNull(Replies.mode(Frame(0x8106, 0, hex("00010102"))))
    }

    @Test fun `mode change reports accepted or refused`() {
        assertEquals(true, Replies.modeAccepted(Frame(0x8404, 0, hex("00"))))
        assertFalse(Replies.modeAccepted(Frame(0x8404, 0, hex("01")))!!)
        assertNull(Replies.modeAccepted(Frame(0x8106, 0, hex("00"))))
    }

    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
