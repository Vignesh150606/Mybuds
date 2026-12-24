package com.mybuds.automation

import com.mybuds.protocol.Battery
import com.mybuds.protocol.BatteryLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryAlertTest {
    private val warnings = ArrayList<Int>()
    private val alert = BatteryAlert { warnings += it }

    @Test fun `warns once at the threshold, using the lower bud`() {
        check(left = 25, right = 40)
        check(left = 20, right = 40)
        check(left = 15, right = 40)
        assertEquals(listOf(20), warnings)
    }

    @Test fun `warns again only after a real charge`() {
        check(left = 20)
        check(left = 22)
        check(left = 20)
        assertEquals(listOf(20), warnings)
        check(left = 80)
        check(left = 19)
        assertEquals(listOf(20, 19), warnings)
    }

    @Test fun `ignores charging buds, unknown levels and the off setting`() {
        alert.check(Battery(BatteryLevel(5, true), null, BatteryLevel(5, false)), 20)
        alert.check(null, 20)
        alert.check(Battery(BatteryLevel(5, false), null, null), 0)
        assertEquals(emptyList<Int>(), warnings)
    }

    private fun check(left: Int, right: Int = 100) =
        alert.check(Battery(BatteryLevel(left, false), BatteryLevel(right, false), null), 20)
}
