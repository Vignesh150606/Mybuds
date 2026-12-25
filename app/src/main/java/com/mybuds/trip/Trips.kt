package com.mybuds.trip

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class Trip(
    val stop: Stop,
    /** Null until the first position. */
    val metresLeft: Double? = null,
    val lost: Boolean = false,
    val arrived: Boolean = false,
)

/** The saved stops and the trip that is running. Kept on the phone only, and never written to the log. */
class Trips(private val prefs: SharedPreferences) {
    private val _stops = MutableStateFlow(load())
    val stops: StateFlow<List<Stop>> = _stops
    private val _trip = MutableStateFlow<Trip?>(null)
    val trip: StateFlow<Trip?> = _trip

    /** Survives the app being closed by the phone, so the trip can be picked up again. */
    var activeId: Long?
        get() = prefs.getLong(KEY_ACTIVE, 0).takeIf {
            // A trip cut off yesterday is over.
            it != 0L && System.currentTimeMillis() - prefs.getLong(KEY_ACTIVE_SINCE, 0) < LONGEST_MS
        }
        set(value) = prefs.edit {
            putLong(KEY_ACTIVE, value ?: 0)
            putLong(KEY_ACTIVE_SINCE, System.currentTimeMillis())
        }

    fun save(stop: Stop) {
        val old = _stops.value
        store(if (old.any { it.id == stop.id }) old.map { if (it.id == stop.id) stop else it } else old + stop)
    }

    fun delete(stop: Stop) = store(_stops.value.filterNot { it.id == stop.id })

    internal fun show(trip: Trip?) {
        _trip.value = trip
    }

    private fun store(stops: List<Stop>) {
        _stops.value = stops
        val json = JSONArray()
        stops.forEach {
            json.put(
                JSONObject().put("id", it.id).put("name", it.name).put("lat", it.spot.latitude)
                    .put("lon", it.spot.longitude).put("alert", it.alertMetres),
            )
        }
        prefs.edit { putString(KEY_STOPS, json.toString()) }
    }

    private fun load(): List<Stop> {
        val json = JSONArray(prefs.getString(KEY_STOPS, null) ?: return emptyList())
        return List(json.length()) { i ->
            json.getJSONObject(i).run {
                Stop(getLong("id"), getString("name"), Spot(getDouble("lat"), getDouble("lon")), getInt("alert"))
            }
        }
    }

    private companion object {
        const val KEY_STOPS = "stops"
        const val KEY_ACTIVE = "active_trip"
        const val KEY_ACTIVE_SINCE = "active_trip_since"
        const val LONGEST_MS = 12 * 60 * 60_000L
    }
}
