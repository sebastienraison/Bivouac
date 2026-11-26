package com.bivouac.app.route

import com.bivouac.app.data.elevation.ElevationModel
import com.bivouac.app.data.elevation.GeoPosition
import com.bivouac.app.data.gpx.GeoMath
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-23 (lot F1) : tronçons droits construits dans l'app, et classement de leur altitude. */
class StraightLegTest {

    /** Faux modèle : altitude = f(position), ou null partout ; compte les appels. */
    private class FakeModel(private val value: ((GeoPosition) -> Double)?) : ElevationModel {
        var calls = 0

        override suspend fun elevationAt(latitude: Double, longitude: Double): Double? =
            elevationsAt(listOf(GeoPosition(latitude, longitude))).single()

        override suspend fun elevationsAt(points: List<GeoPosition>): List<Double?> {
            calls++
            return points.map { p -> value?.invoke(p) }
        }
    }

    private fun dist(a: TrackPoint, b: TrackPoint) = GeoMath.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)

    // --- Géométrie ---

    @Test
    fun aPointEveryThirtyMetresAndAShorterLastInterval() {
        val pts = straightLegGeometry(A, B)
        val length = GeoMath.haversineMeters(A.latitude, A.longitude, B.latitude, B.longitude)
        assertEquals("environ 1 112 m : 37 pas pleins et un reste", 39, pts.size)
        assertEquals(A.latitude, pts.first().latitude, 0.0)
        assertEquals(B.latitude, pts.last().latitude, 0.0)
        for (i in 0 until pts.size - 2) assertEquals(30.0, dist(pts[i], pts[i + 1]), 0.01)
        assertEquals(length - 37 * 30.0, dist(pts[pts.size - 2], pts.last()), 0.01)
        assertTrue(pts.all { it.elevationMeters == null && it.time == null })
    }

    @Test
    fun aVeryShortOrNullLegHasOnlyItsTwoEnds() {
        assertEquals(2, straightLegGeometry(A, RoutePoint(A.latitude + 0.0001, A.longitude)).size)
        assertEquals(2, straightLegGeometry(A, A).size)
    }

    // --- Construction avec le modèle ---

    @Test
    fun interiorPointsTakeTheModelAndBothEndsStayWithout() = runBlocking {
        val model = FakeModel { 2000.0 + it.latitude }
        val pts = StraightLegBuilder(model) { true }.build(A, B)
        assertEquals(1, model.calls)
        assertNull(pts.first().elevationMeters)
        assertNull(pts.last().elevationMeters)
        val interior = pts.subList(1, pts.size - 1)
        assertTrue(interior.all { it.elevationMeters == 2000.0 + it.latitude })
    }

    @Test
    fun aModelWithoutAnswerLeavesTheInteriorEmpty() = runBlocking {
        val pts = StraightLegBuilder(FakeModel(null)) { true }.build(A, B)
        assertEquals(39, pts.size)
        assertTrue(pts.all { it.elevationMeters == null })
    }

    @Test
    fun theNonFreeSwitchKeepsTheModelUnconsultedAndIsReadAtEveryLeg() = runBlocking {
        val model = FakeModel { 1.0 }
        var enabled = false
        val builder = StraightLegBuilder(model) { enabled }
        assertTrue(builder.build(A, B).all { it.elevationMeters == null })
        assertEquals(0, model.calls)
        enabled = true
        builder.build(A, B)
        assertEquals(1, model.calls)
    }

    @Test
    fun theControllerComputesAStraightLegEvenWhenTheModelFails() {
        val h = ControllerHarness(StraightLegBuilder(FakeModel(null)) { true })
        listOf(A, B).forEach { h.controller.addPoint(it) }
        h.succeedAll()
        val calls = h.engine.calls.size
        h.controller.setLegMode(0, LegMode.STRAIGHT)
        assertEquals("en calcul pendant la lecture du modèle", LegState.Computing, h.draft.legs[0].state)
        h.run()
        val pts = (h.draft.legs[0].state as LegState.Computed).points
        assertEquals(39, pts.size)
        assertTrue(pts.all { it.elevationMeters == null })
        assertEquals("BRouter n'est pas appelé", calls, h.engine.calls.size)
    }

    @Test
    fun theControllerFillsTheInteriorFromTheModel() {
        val h = ControllerHarness(StraightLegBuilder(FakeModel { 1500.0 }) { true })
        listOf(A, B).forEach { h.controller.addPoint(it) }
        h.controller.setLegMode(0, LegMode.STRAIGHT)
        h.run()
        val pts = (h.draft.legs[0].state as LegState.Computed).points
        assertNull(pts.first().elevationMeters)
        assertNull(pts.last().elevationMeters)
        assertTrue(pts.subList(1, pts.size - 1).all { it.elevationMeters == 1500.0 })
        assertEquals(StraightLegElevation.MODEL, h.draft.straightLegElevation(0))
    }

    // --- Classement (décision 2) ---

    private fun tp(p: RoutePoint, e: Double?) = TrackPoint(p.latitude, p.longitude, e, null)

    private fun trails(id: Long, from: RoutePoint, to: RoutePoint, eFrom: Double? = 1000.0, eTo: Double? = 1100.0) =
        RouteLeg(id, LegMode.TRAILS, LegState.Computed(listOf(tp(from, eFrom), tp(to, eTo))))

    private fun straight(id: Long, from: RoutePoint, to: RoutePoint, interior: Double? = null) =
        RouteLeg(id, LegMode.STRAIGHT, LegState.Computed(listOf(tp(from, null), tp(from, interior), tp(to, null))))

    @Test
    fun threeCasesAndTheCountOfLegsWithoutElevation() {
        val d = RoutePoint(45.02, 6.02)
        val draft = RouteDraft(
            listOf(A, B, C, d),
            listOf(straight(1, A, B, interior = 1200.0), trails(2, B, C), straight(3, C, d)),
        )
        assertEquals(StraightLegElevation.MODEL, draft.straightLegElevation(0))
        assertNull("par les sentiers : pas de classement", draft.straightLegElevation(1))
        assertEquals("bout final sans voisin routé", StraightLegElevation.MISSING, draft.straightLegElevation(2))
        assertEquals(1, draft.missingElevationLegCount())

        val sandwiched = RouteDraft(
            listOf(A, B, C, d),
            listOf(trails(1, A, B), straight(2, B, C), trails(3, C, d)),
        )
        assertEquals(StraightLegElevation.UNIFORM_SLOPE, sandwiched.straightLegElevation(1))
        assertEquals(0, sandwiched.missingElevationLegCount())

        val noElevationNeighbour = RouteDraft(
            listOf(A, B, C, d),
            listOf(trails(1, A, B, eTo = null), straight(2, B, C), trails(3, C, d)),
        )
        assertEquals(StraightLegElevation.MISSING, noElevationNeighbour.straightLegElevation(1))

        val computing = RouteDraft(listOf(A, B, C, d), listOf(trails(1, A, B), straight(2, B, C), RouteLeg(3, LegMode.TRAILS, LegState.Computing)))
        assertEquals("voisin en calcul : pas encore d'altitude", StraightLegElevation.MISSING, computing.straightLegElevation(1))
        assertNull("tronçon droit en calcul : pas de classement", RouteDraft(listOf(A, B), listOf(RouteLeg(1, LegMode.STRAIGHT, LegState.Computing))).straightLegElevation(0))
    }

    @Test
    fun onAClosedLoopTheFirstAndLastLegsTouch() {
        val loop = RouteDraft(
            listOf(A, B, C, A),
            listOf(straight(1, A, B), trails(2, B, C), trails(3, C, A)),
        )
        assertEquals(StraightLegElevation.UNIFORM_SLOPE, loop.straightLegElevation(0))
        val open = RouteDraft(listOf(A, B, C), listOf(straight(1, A, B), trails(2, B, C)))
        assertEquals(StraightLegElevation.MISSING, open.straightLegElevation(0))
    }

    // --- Lot H : tronçon droit sans point intérieur ---

    @Test
    fun aTwoPointStraightLegBetweenTwoStraightLegsIsNeverMissing() {
        // Environ 11 m entre B et b2 : deux points, aucun point intérieur.
        val b2 = RoutePoint(B.latitude + 0.0001, B.longitude)
        val d = RoutePoint(45.02, 6.02)
        val short = RouteLeg(2, LegMode.STRAIGHT, LegState.Computed(straightLegGeometry(B, b2)))
        val draft = RouteDraft(
            listOf(A, B, b2, d),
            listOf(straight(1, A, B), short, straight(3, b2, d)),
        )
        assertEquals(2, (draft.legs[1].state as LegState.Computed).points.size)
        assertEquals(StraightLegElevation.UNIFORM_SLOPE, draft.straightLegElevation(1))
        assertEquals("seuls les deux longs, sans voisin routé, sont « sans altitude »", 2, draft.missingElevationLegCount())
    }

    @Test
    fun aLongStraightLegWithoutModelAndWithoutRoutedNeighbourStaysMissing() {
        val draft = RouteDraft(listOf(A, B), listOf(RouteLeg(1, LegMode.STRAIGHT, LegState.Computed(straightLegGeometry(A, B)))))
        assertEquals(StraightLegElevation.MISSING, draft.straightLegElevation(0))
        assertEquals(1, draft.missingElevationLegCount())
    }
}
