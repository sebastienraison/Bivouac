package com.bivouac.app.ui.route

import com.bivouac.app.R
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.LegMode
import com.bivouac.app.route.LegState
import com.bivouac.app.route.RouteLeg
import com.bivouac.app.route.RoutePoint
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.route.ControllerHarness
import com.bivouac.app.route.EngineAvailability
import com.bivouac.app.route.Pts
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RoutingResult
import com.bivouac.app.route.StraightLegElevation
import com.bivouac.app.route.straightLegElevation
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
    fun theStraightLegMentionOnlyMarksAbsence() {
        assertNull(straightLegElevationText(StraightLegElevation.MODEL))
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

    // --- Lot P2 : les points du profil ---

    private fun tp(lat: Double, ele: Double?) = TrackPoint(lat, 6.0, ele, null)

    /** Trois tronçons : par les sentiers (altitudes), droit avec altitudes du modèle, droit sans altitude. */
    private fun mixedDraft(): RouteDraft {
        val trails = listOf(tp(45.00, 1000.0), tp(45.01, 1100.0))
        val straightWithElevation = listOf(tp(45.01, null), tp(45.015, 1150.0), tp(45.02, null))
        val straightWithout = listOf(tp(45.02, null), tp(45.025, null), tp(45.03, null))
        val legs = listOf(
            RouteLeg(1, LegMode.TRAILS, LegState.Computed(trails)),
            RouteLeg(2, LegMode.STRAIGHT, LegState.Computed(straightWithElevation)),
            RouteLeg(3, LegMode.STRAIGHT, LegState.Computed(straightWithout)),
        )
        return RouteDraft(listOf(RoutePoint(45.00, 6.0), RoutePoint(45.01, 6.0), RoutePoint(45.02, 6.0), RoutePoint(45.03, 6.0)), legs)
    }

    @Test
    fun theProfilePointsAreTheLegsEndToEndWithEachJunctionMergedOnce() {
        val draft = mixedDraft()
        assertEquals(StraightLegElevation.MODEL, draft.straightLegElevation(1))
        assertEquals(StraightLegElevation.MISSING, draft.straightLegElevation(2))
        val shown = nextShownProfilePoints(null, draft)!!
        assertEquals(listOf(45.00, 45.01, 45.015, 45.02, 45.025, 45.03), shown.map { it.latitude })
        // Les altitudes sont celles des tronçons : rien n'est inventé ici, le trou reste un trou.
        assertEquals(listOf(1000.0, 1100.0, 1150.0, null, null, null), shown.map { it.elevationMeters })
        // Ce sont exactement les points dont les statistiques sont tirées.
        assertEquals(draft.assembledPoints(), shown)
    }

    @Test
    fun theProfileHasNothingToShowBeforeTheSecondPoint() {
        assertNull(nextShownProfilePoints(null, RouteDraft.EMPTY))
        assertNull(nextShownProfilePoints(listOf(tp(45.0, 1.0)), RouteDraft.EMPTY))
        assertNull(nextShownProfilePoints(null, draftOf(Pts.A)))
    }

    @Test
    fun duringAComputationTheLastProfileStays() {
        val previous = listOf(tp(45.0, 1000.0), tp(45.1, 1100.0))
        val computing = RouteDraft(listOf(Pts.A, Pts.B), listOf(RouteLeg(1, LegMode.TRAILS, LegState.Computing)))
        assertSame(previous, nextShownProfilePoints(previous, computing))
        assertNull("rien à garder avant le premier tronçon calculé", nextShownProfilePoints(null, computing))
    }
}
