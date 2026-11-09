package com.bivouac.app.ui.route

import com.bivouac.app.R
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.route.ControllerHarness
import com.bivouac.app.route.EngineAvailability
import com.bivouac.app.route.Pts
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RoutingResult
import com.bivouac.app.route.StraightLegElevation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-23 : les règles pures de l'écran de création : chiffres du bandeau, dialogues, détail de « Supprimer ». */
class RouteCreationLogicTest {

    private val stats = TrackStats(4900.0, 824.0, 100.0, 120)

    private fun draftOf(vararg points: com.bivouac.app.route.RoutePoint): RouteDraft {
        val h = ControllerHarness()
        points.forEach { h.controller.addPoint(it) }
        h.run()
        return h.draft
    }

    // --- Q47 : chiffres du bandeau ---

    @Test
    fun aKnownTotalReplacesWhatWasShown() {
        val newer = stats.copy(distanceMeters = 6000.0)
        assertSame(newer, nextShownStats(stats, newer, draftOf(Pts.A, Pts.B)))
    }

    @Test
    fun duringAComputationTheLastFiguresStay() {
        assertSame(stats, nextShownStats(stats, null, draftOf(Pts.A, Pts.B, Pts.C)))
    }

    @Test
    fun beforeTheFirstTotalTheLineIsAbsent() {
        assertNull(nextShownStats(null, null, draftOf(Pts.A, Pts.B)))
    }

    @Test
    fun thePartialMentionFollowsTheShownFigures() {
        assertEquals(2, nextShownMissingElevationLegs(0, stats, 2, draftOf(Pts.A, Pts.B)))
        assertEquals("pendant un calcul, le dernier compte reste", 2, nextShownMissingElevationLegs(2, null, 0, draftOf(Pts.A, Pts.B)))
        assertEquals(0, nextShownMissingElevationLegs(2, null, 0, RouteDraft.EMPTY))
    }

    @Test
    fun theStraightLegMentionIsAbsentOnAUniformSlope() {
        assertEquals(R.string.route_segment_elevation_model, straightLegElevationText(StraightLegElevation.MODEL))
        assertEquals(R.string.route_segment_elevation_missing, straightLegElevationText(StraightLegElevation.MISSING))
        assertNull(straightLegElevationText(StraightLegElevation.UNIFORM_SLOPE))
        assertNull(straightLegElevationText(null))
    }

    @Test
    fun withoutAnyLegThereIsNoLine() {
        assertNull(nextShownStats(stats, null, draftOf(Pts.A)))
        assertNull(nextShownStats(stats, null, RouteDraft.EMPTY))
    }

    // --- Dialogues BRouter ---

    @Test
    fun everyRefusalHasItsDialogAndASuccessHasNone() {
        assertEquals(BRouterDialogKind.NotInstalled, brouterDialogKind(RoutingResult.NotInstalled))
        assertEquals(BRouterDialogKind.NotReady, brouterDialogKind(RoutingResult.NotReady))
        assertEquals(BRouterDialogKind.MissingData("E0_N40"), brouterDialogKind(RoutingResult.MissingTile("E0_N40")))
        assertEquals(BRouterDialogKind.Error("raw"), brouterDialogKind(RoutingResult.OtherError("raw")))
        assertNull(brouterDialogKind(RoutingResult.Success(emptyList())))
    }

    @Test
    fun entryDialogDependsOnTheBindingState() {
        assertEquals(BRouterDialogKind.NotInstalled, brouterEntryDialogKind(EngineAvailability.NOT_INSTALLED))
        assertEquals(BRouterDialogKind.NotReady, brouterEntryDialogKind(EngineAvailability.NOT_BINDABLE))
        assertNull(brouterEntryDialogKind(EngineAvailability.BOUND))
    }

    // --- Supprimer ---

    @Test
    fun deleteDetailIsOnlyTrueForAnInteriorPoint() {
        val draft = draftOf(Pts.A, Pts.B, Pts.C, Pts.D)
        assertFalse(deleteDetailApplies(draft, 0))
        assertTrue(deleteDetailApplies(draft, 1))
        assertTrue(deleteDetailApplies(draft, 2))
        assertFalse(deleteDetailApplies(draft, 3))
    }

    @Test
    fun deleteDetailIsFalseForTheStartFinishOfALoop() {
        val h = ControllerHarness()
        listOf(Pts.A, Pts.B, Pts.C).forEach { h.controller.addPoint(it) }
        h.controller.closeLoop()
        h.run()
        assertTrue(h.draft.isLoop)
        assertFalse(deleteDetailApplies(h.draft, 0))
        assertTrue(deleteDetailApplies(h.draft, 1))
        assertFalse(deleteDetailApplies(h.draft, h.draft.points.lastIndex))
    }
}
