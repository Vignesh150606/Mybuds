package com.mybuds.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripPlanTest {
    @Test fun `looks rarely when far away and often when near`() {
        val plan = TripPlan(1_000)
        val far = plan.onPosition(40_000.0, 50.0)
        assertEquals(180_000, far.checkInMs)
        assertFalse(far.precise)
        val near = plan.onPosition(1_300.0, 10.0)
        assertEquals(10_000, near.checkInMs)
        assertTrue(near.precise)
    }

    /** Rides past at [kmh], only looking when told to. Gives how far away it was when it rang. */
    private fun ride(alertMetres: Int, kmh: Double, from: Double = 60_000.0): Double {
        val plan = TripPlan(alertMetres)
        var metres = from
        repeat(10_000) {
            val next = plan.onPosition(metres, 20.0)
            if (next.arrived) return metres
            metres -= kmh / 3.6 * next.checkInMs / 1000
        }
        error("never rang")
    }

    @Test fun `rings close to the chosen distance at any speed`() {
        for (alert in listOf(100, 500, 1_000, 2_500, 20_000)) for (kmh in listOf(5.0, 40.0, 90.0, 130.0)) {
            val at = ride(alert, kmh)
            // Ten seconds is the shortest wait, so that is how late it can be.
            assertTrue("$alert m at $kmh km/h rang at $at", at <= alert && at >= alert - kmh / 3.6 * 10 - 1)
        }
    }

    @Test fun `one vague position isn't enough, but several are`() {
        val plan = TripPlan(1_000)
        assertFalse(plan.onPosition(900.0, 2_000.0).arrived)
        assertFalse(plan.onPosition(900.0, 2_000.0).arrived)
        assertTrue(plan.onPosition(900.0, 2_000.0).arrived)
        assertTrue(TripPlan(1_000).onPosition(900.0, 2_000.0).precise)
    }

    @Test fun `distances typed in km`() {
        assertEquals(listOf(500, 1_000, 2_500, 100, 100_000), listOf("0.5", "1", "2,5", " 0.1 ", "100").map(::parseKm))
        for (bad in listOf("", "0", "0.05", "101", "-1", "abc", "1.2.3", "NaN")) assertNull(bad, parseKm(bad))
        assertEquals(listOf("1", "0.5", "2.5", "100"), listOf(1_000, 500, 2_500, 100_000).map(::kmText))
    }

    @Test fun `distances shown`() {
        assertEquals(
            listOf("340 m", "990 m", "1 km", "1.2 km", "6.2 km", "13 km"),
            listOf(342.0, 994.0, 996.0, 1_230.0, 6_230.0, 12_700.0).map(::distanceText),
        )
        assertEquals("950 metres", spokenDistance(950.0))
        assertEquals("1.2 kilometres", spokenDistance(1_200.0))
    }

    @Test fun `places shared from a maps app`() {
        assertEquals("Central Station, Main Road, Chennai", sharedPlaceQuery("Central Station\nMain Road, Chennai\nhttps://maps.app.goo.gl/abc"))
        assertEquals("Central Station", sharedPlaceQuery("Central Station https://maps.app.goo.gl/abc"))
        assertNull(sharedPlaceQuery("Dropped pin\nNear Main Road\nhttps://maps.app.goo.gl/abc"))
        assertNull(sharedPlaceQuery("https://maps.app.goo.gl/abc"))
        assertEquals(Spot(13.0827, 80.2707), Spot.find("Dropped pin 13.0827, 80.2707"))
        assertNull(Spot.find("93.0827, 80.2707"))
    }

    @Test fun `distance over the ground`() {
        // One degree north is about 111 km.
        assertEquals(111_195.0, Spot(12.0, 80.0).metresTo(Spot(13.0, 80.0)), 100.0)
        assertEquals(108_760.0, Spot(12.0, 80.0).metresTo(Spot(12.0, 81.0)), 200.0)
    }
}
