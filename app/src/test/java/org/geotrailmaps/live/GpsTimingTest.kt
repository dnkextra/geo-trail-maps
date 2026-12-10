package org.geotrailmaps.live

import org.geotrailmaps.geo.Geodesy
import org.geotrailmaps.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsTimingTest {
    private val minute = 60_000L

    private fun check(recording: Boolean = false, onRoute: Boolean = false, unsure: Boolean = false, distance: Double? = null, still: Long = 0) =
        slowCheck(recording, onRoute, unsure, distance, still)

    @Test
    fun neverSlowsWhileRecordingOrUnsure() {
        assertNull(check(recording = true, distance = 90_000.0, still = 600 * minute))
        assertNull(check(recording = true, onRoute = true, still = 600 * minute))
        assertNull(check(unsure = true, distance = 90_000.0, still = 600 * minute))
        assertNull("not known yet", check(still = 600 * minute))
    }

    @Test
    fun farAwayDependsOnDistance() {
        assertNull(check(distance = 3_900.0))
        assertEquals(123_000.0, check(distance = 4_100.0)!!.toDouble(), 1.0)
        assertEquals(5 * minute, check(distance = 10_000.0))
        assertEquals(30 * minute, check(distance = 299_000.0))
        assertEquals(120 * minute, check(distance = 300_000.0))
        assertEquals(120 * minute, check(distance = 5_000_000.0))
    }

    @Test
    fun failedChecksOnlyWaitLongerWhileStillVeryFarAway() {
        assertEquals("never found", 10 * minute, failedCheckWait(null, 0))
        assertEquals(10 * minute, failedCheckWait(299_000.0, 0))
        assertEquals(120 * minute, failedCheckWait(500_000.0, 60 * minute))
        assertEquals("could be closer now", 10 * minute, failedCheckWait(500_000.0, 120 * minute))
    }

    @Test
    fun stillWaitsLongerUnlessFarAwayWaitsLongerStill() {
        assertNull(check(distance = 100.0, still = 5 * minute - 1))
        assertEquals(10 * minute, check(distance = 100.0, still = 5 * minute))
        assertEquals(10 * minute, check(distance = 10_000.0, still = 5 * minute))
        assertEquals(30 * minute, check(distance = 200_000.0, still = 5 * minute))
        assertEquals(120 * minute, check(distance = 500_000.0, still = 5 * minute))
    }

    @Test
    fun onTheRouteOnlySlowsAfterAnHour() {
        assertNull(check(onRoute = true, distance = 90_000.0, still = 60 * minute - 1))
        assertEquals(5 * minute, check(onRoute = true, distance = 90_000.0, still = 60 * minute))
    }

    @Test
    fun jitterIsStayingButWalkingIsNot() {
        val home = LatLon(45.0, -110.0)
        fun p(meters: Double, accuracy: Double, time: Long) = CheckedPosition(Geodesy.destination(home, 90.0, meters), accuracy, time)
        val start = null.next(p(0.0, 10.0, 1))
        assertEquals(1L, start.next(p(25.0, 10.0, 2)).since)
        assertEquals("within its accuracy", 1L, start.next(p(45.0, 48.0, 2)).since)
        assertEquals(2L, start.next(p(35.0, 10.0, 2)).since)
    }

    @Test
    fun plannedPausesAreNotLost() {
        val on = GpsWatch().turnedOn(0)
        assertFalse(on.overdue(LOST_MS - 1, LOST_MS))
        assertTrue(on.overdue(LOST_MS, LOST_MS))
        assertFalse(on.usable(minute).overdue(LOST_MS, LOST_MS))
        val paused = on.turnedOff()
        assertFalse(paused.overdue(60 * minute, LOST_MS))
        assertFalse(paused.turnedOn(60 * minute).overdue(61 * minute, LOST_MS))
    }

    @Test
    fun lostBuzzesAtMostEveryHalfHour() {
        val lost = GpsWatch().turnedOn(0).reported(5 * minute, canBuzz = true)
        assertEquals(5 * minute, lost.buzzedAt)
        val again = lost.usable(10 * minute).reported(20 * minute, canBuzz = true)
        assertEquals(5 * minute, again.buzzedAt)
        assertEquals(40 * minute, again.usable(30 * minute).reported(40 * minute, canBuzz = true).buzzedAt)
        assertNull("muted", GpsWatch().turnedOn(0).reported(5 * minute, canBuzz = false).buzzedAt)
    }

    @Test
    fun comingBackBuzzesOnlyIfLosingItDidAndOnceItIsClear() {
        val back = GpsWatch().turnedOn(0).reported(5 * minute, canBuzz = true).usable(6 * minute)
        val time = 6 * minute + SETTLE_MS
        assertFalse(back.buzzDue(time - 1))
        assertTrue(back.buzzDue(time))
        assertFalse(back.buzzedBack().buzzDue(time))
        val muted = GpsWatch().turnedOn(0).reported(5 * minute, canBuzz = false).usable(6 * minute)
        assertFalse(muted.buzzDue(time))
    }

    @Test
    fun stillRemindersAfterAnHourUnlessPutOff() {
        val track = StillItem("track:a", stillSince = 0)
        val route = StillItem("route:b", stillSince = 30 * minute)
        val none = { _: String -> 0L }
        assertTrue(stillDue(listOf(track, route), none, 59 * minute).isEmpty())
        assertEquals(listOf(track), stillDue(listOf(track, route), none, 60 * minute))
        assertEquals(listOf(track, route), stillDue(listOf(track, route), none, 90 * minute))
        val continued = { key: String -> if (key == track.key) 12 * 60 * minute else 0L }
        assertEquals(listOf(route), stillDue(listOf(track, route), continued, 90 * minute))
        assertEquals(listOf(track, route), stillDue(listOf(track, route), continued, 12 * 60 * minute))
    }

    @Test
    fun nextStillCheckIsTheSoonestThatCouldBeDue() {
        val track = StillItem("track:a", stillSince = 0)
        val route = StillItem("route:b", stillSince = 30 * minute)
        val none = { _: String -> 0L }
        assertEquals(60 * minute, nextStillCheck(listOf(track, route), none, 10 * minute))
        assertEquals("the track's already due", 90 * minute, nextStillCheck(listOf(track, route), none, 70 * minute))
        assertNull(nextStillCheck(listOf(track, route), none, 90 * minute))
        assertNull(nextStillCheck(emptyList(), none, 0))
        assertEquals("put off", 12 * 60 * minute, nextStillCheck(listOf(track), { 12 * 60 * minute }, 70 * minute))
    }
}
