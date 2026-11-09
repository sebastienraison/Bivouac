package com.bivouac.app.gpximport

import com.bivouac.app.R
import com.bivouac.app.route.revec.RevecEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-23 (lot G2) : la logique pure du dialogue de progression, depuis les trois événements du moteur. */
class RevecProgressTest {

    private fun run(vararg events: RevecEvent) = events.fold(RevecProgress.START) { p, e -> p.next(e) }

    @Test
    fun beforeTheFirstLegOnlyTheAttemptIsShownAndTheBarIsEmpty() {
        val p = run(RevecEvent.AttemptStarted(1, 50.0))
        assertEquals(1, p.attempt)
        assertEquals(RevecPhase.BASE, p.phase)
        assertFalse(p.showsStepLine)
        assertEquals(0f, p.fraction)
    }

    @Test
    fun phaseOneShowsLegIOverNAndFillsTheBarAccordingly() {
        val p = run(RevecEvent.AttemptStarted(1, 50.0), RevecEvent.BaseLeg(1, 1, 4), RevecEvent.BaseLeg(1, 3, 4))
        assertEquals(RevecPhase.BASE, p.phase)
        assertTrue(p.showsStepLine)
        assertEquals(R.string.revec_progress_leg, p.stepLineRes)
        assertEquals(3, p.done)
        assertEquals(4, p.total)
        assertEquals(0.75f, p.fraction)
    }

    @Test
    fun phaseTwoShowsRefineJOverMAndRestartsTheBar() {
        val p = run(RevecEvent.AttemptStarted(1, 50.0), RevecEvent.BaseLeg(1, 2, 2), RevecEvent.Refining(1, 0, 12))
        assertEquals(RevecPhase.REFINE, p.phase)
        assertEquals(R.string.revec_progress_refine, p.stepLineRes)
        assertEquals(0f, p.fraction)
        val q = p.next(RevecEvent.Refining(1, 3, 12))
        assertEquals(3, q.done)
        assertEquals(12, q.total)
        assertEquals(0.25f, q.fraction)
    }

    @Test
    fun withoutDivergentLegsPhaseTwoIsNotShown() {
        val p = run(RevecEvent.AttemptStarted(1, 50.0), RevecEvent.BaseLeg(1, 2, 2), RevecEvent.Refining(1, 0, 0))
        assertEquals(RevecPhase.BASE, p.phase)
        assertEquals(R.string.revec_progress_leg, p.stepLineRes)
        assertEquals("la phase 1 reste affichée, complète", 1f, p.fraction)
    }

    @Test
    fun aSecondAttemptStartsAgainInPhaseOne() {
        val p = run(
            RevecEvent.AttemptStarted(1, 50.0), RevecEvent.BaseLeg(1, 1, 1), RevecEvent.Refining(1, 6, 6),
            RevecEvent.AttemptStarted(2, 25.0),
        )
        assertEquals(2, p.attempt)
        assertEquals(RevecPhase.BASE, p.phase)
        assertFalse(p.showsStepLine)
        val q = p.next(RevecEvent.BaseLeg(2, 1, 3))
        assertEquals(2, q.attempt)
        assertEquals(1f / 3, q.fraction)
    }
}
