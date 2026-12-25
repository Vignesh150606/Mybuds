package com.mybuds.trip

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class Spot(val latitude: Double, val longitude: Double) {
    /** Along the ground in a straight line, in metres. */
    fun metresTo(other: Spot): Double {
        val north = Math.toRadians(other.latitude - latitude)
        val east = Math.toRadians(other.longitude - longitude)
        val a = sin(north / 2).pow(2) +
            cos(Math.toRadians(latitude)) * cos(Math.toRadians(other.latitude)) * sin(east / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a))
    }

    companion object {
        private const val EARTH_RADIUS_M = 6_371_000.0
        private val PAIR = Regex("""(-?\d{1,2}\.\d{3,})\s*,\s*(-?\d{1,3}\.\d{3,})""")

        /** Finds "13.0827, 80.2707" in a text. Maps copies places this way. */
        fun find(text: String): Spot? {
            val (latitude, longitude) = PAIR.find(text)?.destructured ?: return null
            return Spot(latitude.toDouble(), longitude.toDouble()).takeIf { it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
        }
    }
}

/** A place to be woken at. [alertMetres] is how far before it. */
data class Stop(val id: Long, val name: String, val spot: Spot, val alertMetres: Int = 1_000)

val ALERT_KM = 0.1..100.0

/** Reads a distance typed in km, or null if it can't be used. */
fun parseKm(text: String): Int? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in ALERT_KM }?.let { (it * 1000).roundToInt() }

/** For the text field, without needless zeros. */
fun kmText(metres: Int): String = (metres / 1000.0).toBigDecimal().stripTrailingZeros().toPlainString()

fun distanceText(metres: Double): String = when {
    metres < 995 -> "${(metres / 10).roundToInt() * 10} m"
    metres < 9_950 -> String.format(Locale.US, "%.1f km", metres / 1000).replace(".0 ", " ")
    else -> "${(metres / 1000).roundToInt()} km"
}

/** What to look up from a place shared by a maps app: its name and address, without the link. */
fun sharedPlaceQuery(text: String): String? {
    if (Spot.find(text) != null) return text.trim()
    val lines = text.lines().map { it.replace(Regex("""https?://\S+"""), "").trim() }.filter { it.isNotEmpty() }
    // The words around a dropped pin only describe the area, so they would give the wrong place.
    if (lines.isEmpty() || lines.first().startsWith("Dropped pin", ignoreCase = true)) return null
    return lines.take(2).joinToString(", ")
}
