package com.bivouac.app.ui.route

import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.LegMode
import com.bivouac.app.route.LegState
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RouteLeg
import com.bivouac.app.route.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-23 (lot D3) : la logique pure de l'indicateur de calcul (pointillés gris animés). */
class ComputingLegDashesTest {

    private val a = RoutePoint(45.0, 6.0)
    private val b = RoutePoint(45.01, 6.0)
    private val c = RoutePoint(45.01, 6.01)
    private val geometry = listOf(TrackPoint(45.0, 6.0, 1000.0, null), TrackPoint(45.01, 6.0, 1100.0, null))

    private fun draft(vararg states: LegState) = RouteDraft(
        listOf(a, b, c).take(states.size + 1),
        states.mapIndexed { i, s -> RouteLeg(i + 1L, LegMode.TRAILS, s) },
    )

    @Test
    fun aComputingLegIsDetectedOnlyWhileOneIsComputing() {
        assertTrue(ComputingLegDashes.hasComputingLeg(draft(LegState.Computed(geometry), LegState.Computing)))
        assertFalse(ComputingLegDashes.hasComputingLeg(draft(LegState.Computed(geometry), LegState.Computed(geometry))))
        assertFalse("un échec n'est pas un calcul", ComputingLegDashes.hasComputingLeg(draft(LegState.Computed(geometry), LegState.Failed(com.bivouac.app.route.RoutingResult.NotReady))))
        assertFalse(ComputingLegDashes.hasComputingLeg(RouteDraft.EMPTY))
    }

    @Test
    fun noAnimationWithoutACalculationOrWhenAndroidDisablesAnimations() {
        assertTrue(ComputingLegDashes.shouldAnimate(hasComputingLeg = true, durationScale = 1f))
        assertTrue(ComputingLegDashes.shouldAnimate(hasComputingLeg = true, durationScale = 0.5f))
        assertFalse("rien ne calcule : arrêt, rien ne tourne", ComputingLegDashes.shouldAnimate(hasComputingLeg = false, durationScale = 1f))
        assertFalse("animations désactivées (échelle 0) : pointillés fixes", ComputingLegDashes.shouldAnimate(hasComputingLeg = true, durationScale = 0f))
        assertFalse(ComputingLegDashes.shouldAnimate(hasComputingLeg = false, durationScale = 0f))
    }

    @Test
    fun theDashesStayStillWhenNotAnimating() {
        assertEquals(ComputingLegDashes.STILL_PHASE_PX, ComputingLegDashes.phasePx(0, 3f, animating = false), 0f)
        assertEquals(ComputingLegDashes.STILL_PHASE_PX, ComputingLegDashes.phasePx(123_456, 3f, animating = false), 0f)
    }

    @Test
    fun thePhaseAdvancesTowardTheEndOfTheLegAndLoopsOnOnePeriod() {
        val density = 2f
        val period = ComputingLegDashes.PERIOD_DP * density
        val start = ComputingLegDashes.phasePx(0, density, animating = true)
        assertEquals("au départ : une période pleine", period, start, 1e-4f)

        // Un motif par 500 ms (deux par seconde) : la phase décroît (le motif avance vers l'arrivée)...
        val quarter = ComputingLegDashes.phasePx(125, density, animating = true)
        assertTrue(quarter < start)
        assertEquals(period * 0.75f, quarter, 1e-3f)
        // ... et boucle exactement toutes les 500 ms.
        assertEquals(start, ComputingLegDashes.phasePx(500, density, animating = true), 1e-3f)
        assertEquals(quarter, ComputingLegDashes.phasePx(625, density, animating = true), 1e-3f)
    }

    @Test
    fun thePhaseAlwaysStaysInsideOnePeriodWhateverTheClock() {
        val density = 2.625f
        val period = ComputingLegDashes.PERIOD_DP * density
        for (t in listOf(0L, 1L, 49L, 50L, 499L, 500L, 12_345L, 3_600_000L, Long.MAX_VALUE / 1000)) {
            val phase = ComputingLegDashes.phasePx(t, density, animating = true)
            assertTrue("t=$t phase=$phase", phase > 0f && phase <= period)
        }
        assertEquals("horloge négative ramenée à zéro", period, ComputingLegDashes.phasePx(-10, density, animating = true), 1e-4f)
    }

    @Test
    fun theCadenceIsTwentyFramesASecond() {
        assertEquals(20L, 1000L / ComputingLegDashes.FRAME_INTERVAL_MS)
    }
}
