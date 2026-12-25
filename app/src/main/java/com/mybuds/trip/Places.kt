package com.mybuds.trip

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class Place(val name: String, val address: String, val spot: Spot, val metresAway: Double?)

/** Finds places with what Android already has, so the app needs no internet permission of its own. */
@SuppressLint("MissingPermission") // Checked first.
class Places(private val context: Context) {
    private val locations = context.getSystemService(LocationManager::class.java)

    fun mayLocate() = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun locationOn() = locations.isLocationEnabled

    /** Null if there is no good position within half a minute. */
    suspend fun here(): Spot? = withTimeoutOrNull(30_000) {
        suspendCancellableCoroutine<Location?> { done ->
            val cancel = CancellationSignal()
            done.invokeOnCancellation { cancel.cancel() }
            val request = LocationRequest.Builder(0).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
            locations.getCurrentLocation(locations.bestProvider(), request, cancel, context.mainExecutor) { done.resume(it) }
        }
    }?.takeIf { it.accuracy <= GOOD_ENOUGH_M }?.let { Spot(it.latitude, it.longitude) }

    /** Nearest first, if the phone knows where it is. Null if the search itself failed. */
    suspend fun find(text: String): List<Place>? {
        val near = if (mayLocate()) locations.getLastKnownLocation(locations.bestProvider())?.let { Spot(it.latitude, it.longitude) } else null
        Spot.find(text)?.let { return listOf(Place("Your stop", "From the numbers you gave", it, near?.metresTo(it))) }
        if (!Geocoder.isPresent()) return null
        val found = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine<List<Address>?> { done ->
                Geocoder(context).getFromLocationName(
                    text, MAX_RESULTS,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) = done.resume(addresses)
                        override fun onError(message: String?) = done.resume(null)
                    },
                )
            }
        } ?: return null
        return found.filter { it.hasLatitude() && it.hasLongitude() }.map {
            val spot = Spot(it.latitude, it.longitude)
            val name = it.featureName?.takeIf { name -> name.any(Char::isLetter) } ?: text.substringBefore(',').trim()
            Place(name, it.getAddressLine(0).orEmpty(), spot, near?.metresTo(spot))
        }.sortedBy { it.metresAway ?: 0.0 }
    }

    private companion object {
        const val MAX_RESULTS = 5
        const val GOOD_ENOUGH_M = 200
    }
}

/** Combines satellites, Wi-Fi and phone masts where the phone can. */
internal fun LocationManager.bestProvider() =
    if (hasProvider(LocationManager.FUSED_PROVIDER)) LocationManager.FUSED_PROVIDER else LocationManager.GPS_PROVIDER
