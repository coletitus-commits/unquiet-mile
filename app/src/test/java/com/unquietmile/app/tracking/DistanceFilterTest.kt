package com.unquietmile.app.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DistanceFilterTest {
    // About 1.11 m per 0.00001 degrees of latitude.
    private fun fix(t: Long, northM: Double, acc: Float = 5f) =
        Fix(t * 1000, 38.4 + northM / 111_195.0, -122.82, acc)

    @Test
    fun walkingCountsFullDistance() {
        val f = DistanceFilter()
        var total = 0.0
        for (i in 0..100) total += f.onFix(fix(i.toLong(), i * 1.4)).addedM // 1.4 m/s
        assertEquals(140.0, total, 8.0)
    }

    @Test
    fun runningCountsTheSameAsWalking() {
        val walk = DistanceFilter(); val run = DistanceFilter()
        var w = 0.0; var r = 0.0
        for (i in 0..200) w += walk.onFix(fix(i.toLong(), i * 1.0)).addedM
        for (i in 0..50) r += run.onFix(fix(i.toLong(), i * 4.0)).addedM
        assertEquals(w, r, 10.0)
    }

    @Test
    fun stationaryDriftIsIgnored() {
        val f = DistanceFilter()
        var total = 0.0
        val jitter = listOf(0.0, 3.0, -2.0, 4.0, -3.5, 1.0, 2.5, -4.0)
        for (i in 0 until 300) total += f.onFix(fix(i.toLong(), jitter[i % jitter.size], acc = 8f)).addedM
        assertEquals(0.0, total, 0.001)
    }

    @Test
    fun drivingIsNotCounted() {
        val f = DistanceFilter()
        var total = 0.0
        for (i in 0..60) total += f.onFix(fix(i.toLong(), i * 15.0)).addedM // 15 m/s ≈ 34 mph
        assertEquals(0.0, total, 0.001)
    }

    @Test
    fun movementWithoutStepsIsNotCounted() {
        val f = DistanceFilter().apply { hasStepSensor = true }
        var total = 0.0
        for (i in 0..60) total += f.onFix(fix(i.toLong(), i * 2.0)).addedM
        assertEquals(0.0, total, 0.001)
        for (i in 61..120) {
            f.onSteps(i * 1000L, 2)
            total += f.onFix(fix(i.toLong(), i * 2.0)).addedM
        }
        assertTrue(total > 100)
    }

    @Test
    fun badFixesAreSkipped() {
        val f = DistanceFilter()
        f.onFix(fix(0, 0.0))
        assertEquals(FixVerdict.INACCURATE, f.onFix(fix(5, 500.0, acc = 80f)).verdict)
    }
}
