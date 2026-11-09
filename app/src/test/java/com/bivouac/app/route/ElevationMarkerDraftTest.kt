package com.bivouac.app.route

import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-23 (lot F2) : la création pose le marqueur « altitudes Copernicus » sur la trace qu'elle
 * remet (RouteDraft.toHikeTrack, l'unique endroit où le brouillon devient une trace) quand au moins
 * un tronçon droit est classé MODEL.
 */
class ElevationMarkerDraftTest {

    private fun tp(p: RoutePoint, e: Double?) = TrackPoint(p.latitude, p.longitude, e, null)

    private fun trails(id: Long, from: RoutePoint, to: RoutePoint) =
        RouteLeg(id, LegMode.TRAILS, LegState.Computed(listOf(tp(from, 1000.0), tp(to, 1100.0))))

    private fun straight(id: Long, from: RoutePoint, to: RoutePoint, interior: Double?) =
        RouteLeg(id, LegMode.STRAIGHT, LegState.Computed(listOf(tp(from, null), tp(from, interior), tp(to, null))))

    @Test
    fun aStraightLegFromTheModelMarksTheTrack() {
        val draft = RouteDraft(listOf(A, B, C), listOf(trails(1, A, B), straight(2, B, C, interior = 1200.0)))
        assertTrue(draft.toHikeTrack("Parcours test")!!.elevationEstimated)
    }

    @Test
    fun oneModelLegAmongSeveralIsEnough() {
        val d = RoutePoint(45.02, 6.02)
        val draft = RouteDraft(
            listOf(A, B, C, d),
            listOf(straight(1, A, B, interior = null), trails(2, B, C), straight(3, C, d, interior = 1300.0)),
        )
        assertTrue(draft.toHikeTrack("Parcours test")!!.elevationEstimated)
    }

    @Test
    fun noMarkerOnATrailsOnlyRoute() {
        val draft = RouteDraft(listOf(A, B, C), listOf(trails(1, A, B), trails(2, B, C)))
        assertFalse(draft.toHikeTrack("Parcours test")!!.elevationEstimated)
    }

    @Test
    fun noMarkerWhenTheStraightLegsHaveNoModelElevation() {
        // Pente uniforme (voisins routés) et « sans altitude » : aucune altitude du modèle.
        val sandwiched = RouteDraft(listOf(A, B, C, RoutePoint(45.02, 6.02)), listOf(trails(1, A, B), straight(2, B, C, null), trails(3, C, RoutePoint(45.02, 6.02))))
        assertNotNull(sandwiched.toHikeTrack("Parcours test"))
        assertFalse(sandwiched.toHikeTrack("Parcours test")!!.elevationEstimated)
        val missing = RouteDraft(listOf(A, B), listOf(straight(1, A, B, null)))
        assertFalse(missing.toHikeTrack("Parcours test")!!.elevationEstimated)
    }
}
