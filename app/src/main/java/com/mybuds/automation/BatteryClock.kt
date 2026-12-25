package com.mybuds.automation

import com.mybuds.protocol.Battery
import com.mybuds.protocol.BatteryLevel
import com.mybuds.protocol.OFF_MODE
import kotlin.math.roundToInt

/** [timed] is false while it is only a first guess from OnePlus's figures. */
data class TimeLeft(val minutes: Int, val timed: Boolean)

/** The level of the bud that will run out first, and which buds that was chosen from. */
data class LowestBud(val percent: Int, val left: Boolean, val right: Boolean) {
    fun sameBuds(other: LowestBud) = left == other.left && right == other.right
}

/**
 * Works out how long the buds will last from how fast they drain.
 *
 * They only report steps of 10%, so a level by itself is vague: 60% can mean 60 or 51. The moment it drops
 * is exact, though. So this times the gap from one drop to the next, and counts down between them.
 *
 * Times are in milliseconds from a clock that keeps going while the phone sleeps.
 */
class BatteryClock(
    /** How long one percent lasts. Null until a whole step has been seen. */
    msPerPercent: Double?,
    private val save: (Double) -> Unit,
) {
    var msPerPercent = msPerPercent
        private set
    private var level: LowestBud? = null

    /** When [level] began. Null if the buds were already part way through it. */
    private var droppedAt: Long? = null
    /** When this level was first seen, to count down from when the drop itself was missed. */
    private var seenAt = 0L
    private var lostAt: Long? = null

    /** A new reading, or null while the buds are away or charging. */
    fun onReading(reading: LowestBud?, now: Long) {
        if (reading == null) {
            if (lostAt == null) lostAt = now
            return
        }
        val away = lostAt?.let { now - it } ?: 0
        lostAt = null
        val before = level
        if (before == null || reading.percent > before.percent || away > SHORT_GAP_MS || !reading.sameBuds(before)) {
            // They may have been charged, or one was put away and this is another bud. Nothing before this counts.
            level = reading
            droppedAt = null
            seenAt = now
        } else if (reading.percent < before.percent) {
            droppedAt?.let { learn((now - it).toDouble() / (before.percent - reading.percent)) }
            level = reading
            droppedAt = now
            seenAt = now
        }
    }

    private fun learn(measured: Double) {
        if (measured !in POSSIBLE) return
        // One odd hour moves the average a little and doesn't replace it.
        msPerPercent = (msPerPercent?.let { it * (1 - NEW_WEIGHT) + measured * NEW_WEIGHT } ?: measured).also(save)
    }

    /** What to show. Until these buds have been timed it goes by what OnePlus says for the noise mode in use. */
    fun timeLeft(now: Long, mode: Int?): TimeLeft? {
        val timed = msPerPercent
        return minutesLeft(now, timed ?: ratedFor(mode))?.let { TimeLeft(it, timed != null) }
    }

    fun minutesLeft(now: Long, rate: Double? = msPerPercent): Int? {
        if (rate == null) return null
        val level = level?.percent ?: return null
        if (lostAt != null) return null
        // Without the drop, assume the middle of the step.
        val start = if (droppedAt != null) level.toDouble() else level - STEP / 2.0
        // Still on this step, so it can't be lower than the end of it.
        val left = (start * rate - (now - seenAt)).coerceAtLeast((level - STEP).coerceAtLeast(0) * rate)
        return (left / MINUTE_MS).roundToInt()
    }

    companion object {
        private const val STEP = 10
        private const val MINUTE_MS = 60_000.0
        /** Long enough for a dropped link, too short to charge much. */
        private const val SHORT_GAP_MS = 2 * 60_000L
        private const val NEW_WEIGHT = 0.3

        /** OnePlus's figures for the Nord Buds 3: 12 hours, or 8 with ANC. It gives none for transparency, which also keeps the microphones on. */
        private fun ratedFor(mode: Int?) = (if (mode == OFF_MODE) 12 else 8) * 60 * MINUTE_MS / 100
        /** A full charge lasting between 1 and 25 hours. Anything else is a bad reading. */
        private val POSSIBLE = 36_000.0..900_000.0

        /** Leaves out buds that are charging, and those at 0, which is what they send for a part they can't reach. */
        fun lowest(battery: Battery?): LowestBud? {
            fun counted(bud: BatteryLevel?) = bud?.takeIf { !it.charging && it.percent > 0 }?.percent
            val left = counted(battery?.left)
            val right = counted(battery?.right)
            return LowestBud(listOfNotNull(left, right).minOrNull() ?: return null, left != null, right != null)
        }
    }
}

/** Warns once when little time is left, then stays quiet until the buds have been charged. */
class TimeAlert(private val warn: (minutes: Int) -> Unit) {
    private var warned = false

    fun check(minutesLeft: Int?, on: Boolean) {
        if (!on) warned = false
        if (!on || minutesLeft == null) return
        if (minutesLeft > WARN_AT * 2) warned = false
        if (minutesLeft <= WARN_AT && !warned) {
            warned = true
            warn(minutesLeft)
        }
    }

    companion object {
        const val WARN_AT = 30
    }
}

/** Rounded, because the estimate isn't exact to the minute. */
fun timeLeftText(minutes: Int): String {
    if (minutes < 5) return "less than 5 min left"
    if (minutes < 58) return "about ${(minutes / 5.0).roundToInt() * 5} min left"
    val tens = (minutes / 10.0).roundToInt()
    return "about ${tens / 6} h" + (if (tens % 6 == 0) "" else " ${tens % 6 * 10} min") + " left"
}
