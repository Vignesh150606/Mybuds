package com.mybuds.automation

import com.mybuds.protocol.Battery

/** Warns once when a bud runs low, then stays quiet until it has been charged. */
class BatteryAlert(private val warn: (percent: Int) -> Unit) {
    private var warned = false

    fun check(battery: Battery?, threshold: Int) {
        if (threshold == 0) {
            warned = false
            return
        }
        val lowest = listOfNotNull(battery?.left, battery?.right)
            .filterNot { it.charging }
            .minOfOrNull { it.percent } ?: return
        if (lowest > threshold + RECHARGED_BY) warned = false
        if (lowest <= threshold && !warned) {
            warned = true
            warn(lowest)
        }
    }

    private companion object {
        /** Keeps a level that wavers around the threshold from warning twice. */
        const val RECHARGED_BY = 5
    }
}
