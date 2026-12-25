package com.mybuds.automation

import com.mybuds.protocol.Battery
import com.mybuds.protocol.ANC_MODE
import com.mybuds.protocol.BatteryLevel
import com.mybuds.protocol.OFF_MODE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryClockTest {
    private var saved: Double? = null
    private val clock = BatteryClock(null) { saved = it }

    private fun at(minute: Int, percent: Int?) = clock.onReading(percent?.let(::both), minute * 60_000L)
    private fun both(percent: Int) = LowestBud(percent, left = true, right = true)
    private fun left(minute: Int) = clock.minutesLeft(minute * 60_000L)

    /** 40 minutes for each 10%, from the drop to 80 at minute 10. */
    private fun learned() {
        at(0, 90)
        at(10, 80)
        at(50, 70)
    }

    @Test fun `says nothing until it has timed a whole step`() {
        at(0, 90)
        assertNull(left(5))
        // 90 had begun before this started watching, so its length is unknown.
        at(10, 80)
        assertNull(left(10))
        at(50, 70)
        assertEquals(280, left(50))
        assertEquals(4 * 60_000.0, saved!!, 0.1)
    }

    @Test fun `shows a first guess for the noise mode until it has timed these buds`() {
        at(0, 90)
        // In the middle of the step: 85% of 8 hours with ANC or transparency, and of 12 without.
        assertEquals(TimeLeft(408, timed = false), clock.timeLeft(0, ANC_MODE))
        assertEquals(TimeLeft(408, timed = false), clock.timeLeft(0, null))
        assertEquals(TimeLeft(612, timed = false), clock.timeLeft(0, OFF_MODE))
        assertEquals(TimeLeft(398, timed = false), clock.timeLeft(10 * 60_000L, ANC_MODE))
        // A guess is never used for the warning.
        assertNull(left(0))
        at(10, 80)
        at(50, 70)
        assertEquals(TimeLeft(280, timed = true), clock.timeLeft(50 * 60_000L, OFF_MODE))
        at(51, null)
        assertNull(clock.timeLeft(51 * 60_000L, ANC_MODE))
    }

    @Test fun `counts down between drops but not past the end of the step`() {
        learned()
        assertEquals(260, left(70))
        assertEquals(240, left(90))
        // The step is lasting longer than usual, and 60 hasn't been reported.
        assertEquals(240, left(130))
    }

    @Test fun `one odd step moves the average only a little`() {
        learned()
        at(70, 60)
        // 40 minutes at 70% and 20 at 30% is 34.
        assertEquals(204, left(70))
    }

    @Test fun `charging in the case starts the step again without forgetting the rate`() {
        learned()
        at(60, null)
        assertNull(left(60))
        at(80, 100)
        assertEquals(380, left(80))
        at(90, 90)
        // That was only part of a step, so it taught nothing.
        assertEquals(360, left(90))
    }

    @Test fun `the same level after a long time away is not one long step`() {
        learned()
        at(60, null)
        at(300, 70)
        at(310, 60)
        assertEquals(240, left(310))
    }

    @Test fun `a short drop in the link changes nothing`() {
        learned()
        at(60, null)
        at(61, 70)
        at(90, 60)
        assertEquals(240, left(90))
    }

    @Test fun `a jump that can't be real is ignored`() {
        learned()
        clock.onReading(both(20), 50 * 60_000L + 1_000)
        assertEquals(80, left(50))
    }

    @Test fun `putting one bud away and taking it out again is not a drain`() {
        learned()
        fun levels(left: BatteryLevel?, right: Int) = BatteryClock.lowest(Battery(left, BatteryLevel(right, false), null))
        val before = saved
        clock.onReading(levels(BatteryLevel(70, true), 80), 60 * 60_000L)
        assertEquals(300, left(60))
        clock.onReading(levels(BatteryLevel(70, false), 80), 70 * 60_000L)
        clock.onReading(levels(BatteryLevel(60, false), 80), 75 * 60_000L)
        assertEquals(before, saved)
    }

    @Test fun `a bud that reads 0 is one that can't be reached`() {
        val right = BatteryLevel(40, false)
        assertEquals(LowestBud(40, left = false, right = true), BatteryClock.lowest(Battery(BatteryLevel(0, false), right, null)))
        assertNull(BatteryClock.lowest(Battery(BatteryLevel(0, false), null, right)))
    }

    @Test fun `a saved rate works from the first reading`() {
        val later = BatteryClock(240_000.0) {}
        later.onReading(both(50), 0)
        assertEquals(180, later.minutesLeft(0))
    }

    @Test fun `warns once until charged`() {
        val warnings = ArrayList<Int>()
        val alert = TimeAlert { warnings += it }
        for (minutes in listOf(null, 45, 31, 30, 29, 35, 30)) alert.check(minutes, true)
        assertEquals(listOf(30), warnings)
        alert.check(200, true)
        alert.check(25, true)
        alert.check(10, false)
        assertEquals(listOf(30, 25), warnings)
    }

    @Test fun `time is rounded so it doesn't look exact`() {
        assertEquals(
            listOf("less than 5 min left", "about 5 min left", "about 30 min left", "about 1 h left", "about 1 h left", "about 3 h 20 min left"),
            listOf(3, 6, 31, 58, 64, 202).map(::timeLeftText),
        )
    }
}
