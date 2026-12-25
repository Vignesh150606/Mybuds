package com.mybuds.room

import com.mybuds.room.RoomFlow.Step
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import java.util.Random

class RoomSoundTest {
    private val rate = 16_000
    private val piece = 640
    private val random = Random(4)

    /** A fan: hum from its motor, and a steady rush of air. */
    private fun fan(seconds: Double, loud: Double): DoubleArray {
        var low = 0.0
        return DoubleArray((seconds * rate).toInt()) {
            low += 0.35 * (random.nextGaussian() - low)
            (low + 0.4 * sin(2 * PI * 100 * it / rate) + 0.3 * sin(2 * PI * 300 * it / rate)) * loud
        }
    }

    /** Something like speech: syllables of a gliding voice, with a breath every 2 seconds. */
    private fun voice(seconds: Double, loud: Double): DoubleArray {
        var phase = 0.0
        return DoubleArray((seconds * rate).toInt()) {
            val t = it.toDouble() / rate
            phase += 2 * PI * (150 + 30 * sin(2 * PI * 0.7 * t)) / rate
            val syllable = if (t % 2 > 1.7) 0.0 else maxOf(0.0, sin(2 * PI * 4 * t))
            (1..18).sumOf { h -> sin(h * phase) / (1 + abs(h - 5) * 0.4) } * syllable * loud / 2
        }
    }

    private fun SoundCleaner.play(sound: DoubleArray): Pair<DoubleArray, List<Boolean>> {
        val out = ShortArray(sound.size)
        val quiet = ArrayList<Boolean>()
        for (at in 0..sound.size - piece step piece) {
            val part = ShortArray(piece) { (sound[at + it] * 32_767).coerceIn(-32_768.0, 32_767.0).toInt().toShort() }
            quiet += process(part, piece)
            part.copyInto(out, at)
        }
        return DoubleArray(out.size) { out[it] / 32_768.0 } to quiet
    }

    private fun DoubleArray.from(second: Double, to: Double = size.toDouble() / rate) = copyOfRange((second * rate).toInt(), (to * rate).toInt())
    private fun level(sound: DoubleArray) = 20 * log10(sqrt(sound.sumOf { it * it } / sound.size) + 1e-9)

    @Test fun `a fan alone comes out much quieter, at any boost`() {
        for (boost in listOf(0, 6, 10)) {
            val room = fan(6.0, 0.02)
            val (out, quiet) = SoundCleaner(rate, boost).play(room)
            val less = level(room.from(3.0)) - level(out.from(3.0))
            assertTrue("$boost: $less dB", less > 15)
            assertTrue(quiet.drop(75).count { it } > 70)
        }
    }

    @Test fun `a voice stands out far more from the fan than it did`() {
        for (loud in listOf(0.01, 0.02, 0.04)) {
            val fan = fan(12.0, 0.01)
            val voice = voice(12.0, loud)
            val mixed = DoubleArray(fan.size) { fan[it] + (if (it < 2 * rate) 0.0 else voice[it]) }
            val (out, quiet) = SoundCleaner(rate, 6).play(mixed)
            // Loudest syllables against the breaths, before and after.
            fun gap(sound: DoubleArray): Double {
                val parts = (0 until 4).map { 4 + 2.0 * it }
                val spoken = parts.map { level(sound.from(it + 0.02, it + 1.6)) }.average()
                return spoken - parts.map { level(sound.from(it + 1.78, it + 1.98)) }.average()
            }
            assertTrue(gap(out) > gap(mixed) + 8)
            assertTrue("heard as speech", quiet.drop(100).count { !it } > 40)
            assertTrue("not quieter than it was", level(out.from(4.0)) > level(voice.from(4.0)))
        }
    }

    @Test fun `never rests while a very faint voice goes on`() {
        val fan = fan(40.0, 0.01)
        val voice = voice(40.0, 0.005)
        val quiet = SoundCleaner(rate, 6).play(DoubleArray(fan.size) { fan[it] + voice[it] }).second
        var run = 0
        val longest = quiet.maxOf { run = if (it) run + 1 else 0; run }
        assertTrue("$longest pieces", longest < 250)
    }

    /** Shaped like a real room with a fan, as a phone measured it: loud, mostly low, with a pulsing hum and some clicks. */
    private fun realRoom(seconds: Double): DoubleArray {
        var a = 0.0
        var b = 0.0
        val sound = DoubleArray((seconds * rate).toInt()) {
            a += 0.15 * (random.nextGaussian() - a)
            b += 0.6 * (a - b)
            val t = it.toDouble() / rate
            b * 0.12 + 0.012 * sin(2 * PI * 180 * t) * (1 + 0.9 * sin(2 * PI * 0.4 * t)) + 0.012 * sin(2 * PI * 130 * t)
        }
        // Someone types on a keyboard now and then.
        for (at in 0 until sound.size - rate step (rate * 0.9).toInt()) for (i in 0 until 160) {
            sound[at + 4000 + i] += 0.06 * random.nextGaussian() * exp(-i / 40.0)
        }
        return sound
    }

    @Test fun `full boost raises the voice and never the room`() {
        val room = realRoom(20.0)
        val alone = level(SoundCleaner(rate, 10).play(room).first.from(3.0))
        for (loud in listOf(0.03, 0.06, 0.12)) {
            val voice = voice(20.0, loud)
            val out = SoundCleaner(rate, 10).play(DoubleArray(room.size) { room[it] + if (it < 2 * rate) 0.0 else voice[it] }).first
            // The breaths, with the 40 ms the cleaning takes.
            val breaths = (2 until 9).map { level(out.from(2 * it + 1.84, 2 * it + 2.0)) }.average()
            val spoken = (2 until 9).map { level(out.from(2 * it + 0.05, 2 * it + 1.7)) }.average()
            assertTrue("breaths $breaths", breaths < level(room) - 15)
            // Fainter than the fan it can't be brought out well, but it must not vanish or bring the fan with it.
            if (loud >= 0.06) assertTrue("spoken $spoken", spoken > level(voice) + 3 && spoken > breaths + 20)
        }
        assertTrue("alone $alone", alone < level(room) - 25)
    }

    @Test fun `a clean voice comes through unharmed`() {
        val voice = voice(8.0, 0.1)
        val out = SoundCleaner(rate, 0).play(voice).first
        val late = NoiseReducer.DELAY
        val missing = DoubleArray(4 * rate) { out[3 * rate + it + late] - voice[3 * rate + it] }
        val off = level(voice.from(3.0, 7.0)) - level(missing)
        assertTrue("$off", off > 12)
    }

    @Test fun `raises a quiet voice, more with more boost`() {
        val levels = listOf(0, 4, 8).map { level(SoundCleaner(rate, it).play(voice(6.0, 0.005)).first.from(3.0)) }
        assertTrue(levels[1] > levels[0] + 8)
        assertTrue(levels[2] > levels[1] + 6)
    }

    @Test fun `never lets a sudden loud sound through, even at full boost`() {
        val cleaner = SoundCleaner(rate, 10)
        cleaner.play(voice(4.0, 0.005))
        val bang = DoubleArray(rate) { sin(2 * PI * 900 * it / rate) }
        assertTrue(cleaner.play(bang).first.maxOf { abs(it) } <= SoundCleaner.CEILING + 0.001)
    }

    @Test fun `the delay is held down, first with silence and then with anything`() {
        val flow = RoomFlow(40)
        assertEquals(Step.PLAY, flow.next(quiet = false, waitingMs = 500))
        assertEquals(Step.SKIP, flow.next(quiet = true, waitingMs = 500))
        assertEquals(Step.PLAY, flow.next(quiet = true, waitingMs = 80))
        assertEquals(Step.SKIP, flow.next(quiet = false, waitingMs = 800))
    }

    @Test fun `rests after a while of quiet and wakes with the first word`() {
        val flow = RoomFlow(40)
        val steps = List(400) { flow.next(quiet = true, waitingMs = 0) }
        assertEquals(374, steps.indexOf(Step.REST))
        assertTrue(steps.drop(374).all { it == Step.REST })
        assertEquals(Step.WAKE, flow.next(quiet = false, waitingMs = 0))
        assertEquals(Step.PLAY, flow.next(quiet = false, waitingMs = 500))
    }

    @Test fun `remembers only the latest sound, oldest first`() {
        val memory = Memory(5)
        memory.add(shortArrayOf(1, 2, 3), 3)
        memory.add(shortArrayOf(4, 5, 6, 7), 4)
        assertArrayEquals(shortArrayOf(3, 4, 5, 6, 7), memory.take())
        assertEquals(0, memory.take().size)
        memory.add(shortArrayOf(8, 9), 2)
        assertArrayEquals(shortArrayOf(8, 9), memory.take())
    }
}
