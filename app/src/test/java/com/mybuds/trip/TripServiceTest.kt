package com.mybuds.trip

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import com.mybuds.MybudsApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TripServiceTest {
    private val app = RuntimeEnvironment.getApplication() as MybudsApp
    private val trips get() = app.hub.trips
    private val locations = app.getSystemService(LocationManager::class.java)
    private val notes = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val stop = Stop(7, "Home", Spot(12.0, 80.0), 1_000)
    private lateinit var service: ServiceController<TripService>

    @Before fun set() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(locations).setLocationEnabled(true)
        shadowOf(locations).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        trips.save(stop)
        trips.activeId = stop.id
        service = Robolectric.buildService(TripService::class.java, Intent(app, TripService::class.java)).create().startCommand(0, 1)
        pass(1)
    }

    @After fun close() { service.destroy() }

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    /** The phone finds itself [km] south of the stop. */
    private fun at(km: Double, accuracy: Float = 10f, ageMs: Long = 0) {
        val location = Location(locations.bestProvider()).apply {
            latitude = 12.0 - km / 111.195
            longitude = 80.0
            this.accuracy = accuracy
            time = System.currentTimeMillis() - ageMs
            elapsedRealtimeNanos = (SystemClock.elapsedRealtime() - ageMs) * 1_000_000
        }
        shadowOf(locations).simulateLocation(location)
        pass(0)
    }

    private fun titles() = notes.allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE) }
    private val stopped get() = shadowOf(service.get()).isStoppedBySelf

    @Test fun `rings once near the stop and keeps on until answered`() {
        at(8.0)
        assertEquals(8_000.0, trips.trip.value!!.metresLeft!!, 20.0)
        assertFalse("Your stop is close" in titles())
        pass(170)
        at(0.9)
        assertTrue(trips.trip.value!!.arrived)
        assertTrue("Your stop is close" in titles())
        assertNull(trips.activeId)
        pass(60)
        assertFalse(stopped)
        service.get().onStartCommand(Intent(TripService.AWAKE), 0, 2)
        assertTrue(stopped)
        assertFalse("Your stop is close" in titles())
        assertNull(trips.trip.value)
    }

    @Test fun `gives up after a while if nobody answers, but leaves the message`() {
        at(8.0)
        pass(170)
        at(0.9)
        pass(15 * 60)
        assertTrue(stopped)
        assertTrue("Your stop is close" in titles())
    }

    @Test fun `says when it can't tell where the phone is, and carries on after`() {
        at(8.0)
        pass(10 * 60)
        assertTrue(trips.trip.value!!.lost)
        assertTrue("Can't tell where you are" in titles())
        at(5.0)
        assertFalse(trips.trip.value!!.lost)
        assertFalse("Can't tell where you are" in titles())
        pass(80)
        at(0.8)
        assertTrue("Your stop is close" in titles())
    }

    @Test fun `starting next to the stop says so instead of ringing`() {
        at(0.5)
        assertTrue("You're already close" in titles())
        assertFalse("Your stop is close" in titles())
        assertTrue(stopped)
    }

    @Test fun `a first position found late and close still rings`() {
        pass(90)
        at(0.5)
        assertTrue("Your stop is close" in titles())
    }

    @Test fun `an old position is not used`() {
        at(0.5, ageMs = 10 * 60_000)
        assertNull(trips.trip.value!!.metresLeft)
    }

    @Test fun `stops are kept, and a trip cut off is picked up`() {
        assertEquals(listOf(stop), Trips(app.getSharedPreferences("mybuds", 0)).stops.value)
        assertEquals(stop.id, trips.activeId)
        service.get().onStartCommand(Intent(TripService.END), 0, 2)
        assertNull(trips.activeId)
    }

    @Test fun `the log never says where`() {
        at(8.0)
        pass(170)
        at(0.9)
        val log = app.hub.state.value.log.joinToString()
        assertTrue("Trip" in log)
        assertFalse("Home" in log || "80." in log || Regex("""1[12]\.\d{3}""").containsMatchIn(log.replace(Regex("""\d\d:\d\d:\d\d\.\d{3}"""), "")))
    }
}
