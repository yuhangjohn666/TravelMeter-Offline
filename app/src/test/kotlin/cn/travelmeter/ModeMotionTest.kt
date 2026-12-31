package cn.travelmeter

import cn.travelmeter.core.Mode
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class ModeMotionTest {
    private fun forEachMove(test: (Mode, Mode, ModeMotion) -> Unit) {
        for (from in Mode.entries) for (to in Mode.entries) {
            if (from != to) test(from, to, ModeMotion(ModePose(from), to))
        }
    }

    @Test fun everyMoveStartsAndEndsWithTheSameWhiteTab() = forEachMove { from, to, motion ->
        val start = motion.at(0f)
        val end = motion.at(1f)
        assertEquals(ModePose(from), start)
        assertEquals(ModePose(to), end)
        for (width in listOf(42f, 54.5f)) {
            val outline = start.outline(width, 20f)
            assertEquals(outline, end.outline(width, 20f))
            assertEquals(width, outline.nose.tip, .0001f)
            assertEquals(outline.nose, outline.tail)
            assertEquals(20f, outline.radius, .0001f)
        }
        for (i in 0..2) {
            assertEquals(1f, start.labelAlpha(i), 0f)
            assertEquals(1f, end.labelAlpha(i), 0f)
        }
    }

    @Test fun detailsAndWingsOnlyAppearAfterTheSurfaceBeginsToRise() = forEachMove { _, to, motion ->
        val lifting = motion.at(.08f)
        assertTrue(lifting.depth > 0f)
        assertEquals(0f, lifting.detail, 0f)
        assertEquals(0f, lifting.span, 0f)
        val cruise = motion.at(.5f)
        assertEquals(to, cruise.vehicle)
        assertEquals(1f, cruise.formation, 0f)
        assertEquals(1f, cruise.detail, 0f)
        assertEquals(1f, cruise.span, 0f)
        assertEquals(0f, motion.at(.94f).detail, 0f)
        for (i in 0..200) {
            val p = motion.at(i / 200f)
            for (tab in 0..2) {
                val visibility = p.labelAlpha(tab)
                assertTrue(visibility in 0f..1f)
                if (abs(tab - p.position) < .56f && p.detail > 0f) assertEquals(0f, visibility, 0f)
            }
        }
    }

    @Test fun allSixDirectionsStayContinuousAndEndAtTheRequestedPosition() = forEachMove { from, to, motion ->
        var prev = motion.at(0f)
        val d = to.ordinal - from.ordinal
        for (i in 1..500) {
            val p = motion.at(i / 500f)
            assertTrue((p.position - prev.position) * d >= 0f)
            assertTrue(abs(p.position - prev.position) < .01f)
            if (p.formation > 0f) assertTrue(p.facing * d > 0f)
            val old = prev.outline(54f, 20f)
            val next = p.outline(54f, 20f)
            assertTrue(abs(next.radius - old.radius) < .20f)
            assertTrue(abs(next.nose.tip - old.nose.tip) < .26f)
            assertTrue(abs(next.tail.tip - old.tail.tip) < .26f)
            prev = p
        }
    }

    @Test fun changingDestinationMidFlightRetainsTheVisibleGeometry() = forEachMove { _, to, motion ->
        for (i in 1..19) for (next in Mode.entries) {
            if (next == to) continue
            val mid = motion.at(i / 20f)
            val interrupted = ModeMotion(mid, next)
            assertEquals(mid, interrupted.at(0f))
            val first = interrupted.at(.001f)
            assertEquals(mid.position, first.position, .001f)
            assertEquals(mid.formation, first.formation, .02f)
            assertEquals(ModePose(next), interrupted.at(1f))
        }
    }

    @Test fun interruptedFlightDoesNotFlashTheMiddleCaption() {
        val direct = ModeMotion(ModePose(Mode.CAR), Mode.PLANE)
        val flight = direct.at(.505f)
        assertEquals(1f, flight.position, .001f)
        val redirect = ModeMotion(flight, Mode.CAR)
        assertTrue(redirect.durationMs < ModeMotion(ModePose(Mode.TRAIN), Mode.CAR).durationMs)
        for (i in 0..100) {
            val current = redirect.at(i / 100f)
            if (abs(current.position - 1f) < .5f) assertEquals(0f, current.labelAlpha(1), 0f)
        }
    }
}
