package com.bivouac.app.route

import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import org.junit.Assert.assertEquals
import org.junit.Test

/** RIC-23, lot N : les points que le cadrage de l'écran de création doit faire entrer. */
class RouteDraftFitPointsTest {

    private fun tp(lat: Double, lon: Double) = TrackPoint(lat, lon, 1000.0, null)

    private val computed = LegState.Computed(listOf(tp(45.0, 6.0), tp(44.99, 6.004), tp(45.01, 6.0)))

    @Test
    fun emptyDraftHasNothingToFit() {
        assertEquals(emptyList<RoutePoint>(), RouteDraft.EMPTY.fitPoints())
    }

    @Test
    fun placedPointsAreFollowedByThePointsOfComputedLegs() {
        val draft = RouteDraft(listOf(A, B), listOf(RouteLeg(1, LegMode.TRAILS, computed)))
        val expected = listOf(A, B) + computed.points.map { RoutePoint(it.latitude, it.longitude) }
        assertEquals(expected, draft.fitPoints())
    }

    @Test
    fun computingAndFailedLegsAddNothing() {
        val draft = RouteDraft(
            listOf(A, B, C),
            listOf(
                RouteLeg(1, LegMode.TRAILS, LegState.Computing),
                RouteLeg(2, LegMode.TRAILS, LegState.Failed(RoutingResult.NotReady)),
            ),
        )
        assertEquals(listOf(A, B, C), draft.fitPoints())
    }

    @Test
    fun mixedStatesKeepOnlyTheComputedLegPoints() {
        val draft = RouteDraft(
            listOf(A, B, C),
            listOf(RouteLeg(1, LegMode.TRAILS, computed), RouteLeg(2, LegMode.TRAILS, LegState.Computing)),
        )
        assertEquals(3 + computed.points.size, draft.fitPoints().size)
    }
}
