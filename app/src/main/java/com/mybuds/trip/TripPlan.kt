package com.mybuds.trip

/**
 * Decides when to look at the position again and when the stop is close.
 *
 * Looking is what uses the battery, so it waits as long as even a fast train would need to reach the alert distance.
 * Far away that is minutes, and near the stop it is seconds.
 */
class TripPlan(private val alertMetres: Int) {
    data class Next(val checkInMs: Long, val precise: Boolean, val arrived: Boolean = false) {
        /** How long to go without a position before saying so. */
        val lostAfterMs get() = checkInMs * 2 + 90_000
    }

    private var vagueInside = 0

    /** Before the first position. */
    val first = Next(MIN_CHECK_MS, precise = true)

    /** [accuracy] is how many metres the position may be off. */
    fun onPosition(metres: Double, accuracy: Double): Next {
        val gap = metres - alertMetres
        val vague = accuracy > (alertMetres / 2.0).coerceIn(100.0, 1_000.0)
        vagueInside = if (vague && gap <= 0) vagueInside + 1 else 0
        // A vague position can be wrong once, but not ringing at all would be worse than ringing early.
        val arrived = gap <= 0 && (!vague || vagueInside >= ENOUGH_VAGUE)
        val sure = gap - accuracy
        return Next(
            checkInMs = (sure / FAST_M_PER_S * 1000).toLong().coerceIn(MIN_CHECK_MS, MAX_CHECK_MS),
            precise = sure < PRECISE_WITHIN_M,
            arrived = arrived,
        )
    }

    private companion object {
        /** About 160 km/h. */
        const val FAST_M_PER_S = 45.0
        const val MIN_CHECK_MS = 10_000L
        const val MAX_CHECK_MS = 180_000L
        const val PRECISE_WITHIN_M = 3_000.0
        const val ENOUGH_VAGUE = 3
    }
}
