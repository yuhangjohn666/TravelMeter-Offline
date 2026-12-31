package cn.travelmeter

import cn.travelmeter.core.Mode
import org.junit.Assert.*
import org.junit.Test

class SpeedEffectsTest {
    private val limits = mapOf(
        Mode.CAR to listOf(60, 80, 95, 105, 115),
        Mode.TRAIN to listOf(120, 160, 250, 300, 340),
        Mode.PLANE to listOf(290, 300, 340, 380, 800)
    )

    @Test fun limitsAreStrictInEachMode() {
        for ((mode, steps) in limits) {
            val profile = mode.speedProfile
            for ((i, limit) in steps.withIndex()) {
                assertEquals(SpeedBand.entries[i], profile.band(limit - .1))
                assertEquals(SpeedBand.entries[i], profile.band(limit.toDouble()))
                assertEquals(SpeedBand.entries[i + 1], profile.band(limit + .1))
            }
        }
    }

    @Test fun lostOrInvalidSpeedIsQuietInEveryMode() {
        for (mode in Mode.entries) {
            for (kmh in listOf(null, Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.0)) {
                assertEquals(SpeedBand.SKY, mode.speedProfile.band(kmh))
                assertEquals(0f, mode.speedProfile.meteorRate(kmh))
            }
        }
    }

    @Test fun sameSpeedChangesPaletteAndPaceWithMode() {
        val modes = listOf(Mode.CAR, Mode.TRAIN, Mode.PLANE)
        assertEquals(listOf(SpeedBand.CRUISE, SpeedBand.SKY, SpeedBand.SKY),
            modes.map { it.speedProfile.band(116.0) })
        assertEquals(listOf(SpeedBand.CRUISE, SpeedBand.LAVENDER, SpeedBand.SKY),
            modes.map { it.speedProfile.band(200.0) })
        val rates = modes.map { it.speedProfile.meteorRate(200.0) }
        assertTrue(rates[0] > rates[1] && rates[1] > rates[2])
    }

    @Test fun planeKeepsOriginalPaceAndPurpleBand() {
        val plane = Mode.PLANE.speedProfile
        assertEquals(SpeedBand.LAVENDER, plane.band(300.1))
        for (kmh in 291..800) {
            val rate = if (kmh <= 380) .34 + (kmh - 290) * .0036 else .664 + (kmh - 380) * .00125
            assertEquals(rate.toFloat(), plane.meteorRate(kmh.toDouble()), .000001f)
        }
    }

    @Test fun acceleratesUntilCruiseThenStaysCapped() {
        for ((mode, steps) in limits) {
            val profile = mode.speedProfile
            assertEquals(0f, profile.meteorRate(steps.first().toDouble()))
            for (v in steps.first() * 10..steps.last() * 10) {
                assertTrue(profile.meteorRate(v / 10.0) < profile.meteorRate((v + 1) / 10.0))
            }
            assertEquals(1.42f, profile.meteorRate(steps.last() + .1))
            assertEquals(1.42f, profile.meteorRate(mode.limit * 3.6))
        }
    }

    @Test fun eachStreakTravelsLeftAndAccumulatesAcrossChanges() {
        val plane = Mode.PLANE.speedProfile
        for (m in meteors) {
            val a=m.progress(0.0)
            val b=m.progress(.03*plane.meteorRate(320.0))
            val c=m.progress(.03*(plane.meteorRate(320.0)+plane.meteorRate(390.0)))
            assertTrue(1f-a > 1f-b)
            assertTrue(c-b>b-a)
            assertTrue(m.progress(12345.0) in 0f..1f)
        }
    }

    @Test fun flightZoomRunsOnceAndDoesNotFightTheUser() {
        val camera=FlightZoom(false)
        assertNull(camera.switch(false,16f,false))
        assertEquals(10f,camera.switch(true,16f,false))
        assertNull(camera.switch(true,12f,false))
        assertEquals(16f,camera.switch(false,12f,false))
        assertNull(camera.switch(true,7f,false))
        assertNull(camera.switch(false,7f,false))
    }

    @Test fun initialFlightAndOfflineScaleAgree() {
        assertEquals(10f,FlightZoom.initial(true))
        assertEquals(15f,FlightZoom.initial(false))
        assertEquals(32.0,FlightZoom.metersPerDp(10f)/FlightZoom.metersPerDp(15f),.001)
        for (level in listOf(5f,10.75f,15f,17.6f))
            assertEquals(level,FlightZoom.level(FlightZoom.metersPerDp(level)),.001f)
    }

    @Test fun selectedRailAndHistoricalViewsAreExempt() {
        val camera=FlightZoom(false)
        assertNull(camera.switch(true,15f,true))
        assertNull(camera.switch(false,7f,true))
    }
}
