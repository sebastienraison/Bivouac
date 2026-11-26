package com.bivouac.app.data.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-23 (lot Q) : inverser un parcours, fonction pure. Coordonnées génériques, inventées. */
class TrackReversalTest {

    private val t0 = Instant.parse("2026-06-01T08:00:00Z")

    // Huit points, altitudes distinctes, horodatés.
    private val points = List(8) { i ->
        TrackPoint(45.0 + i * 0.001, 6.0 + i * 0.002, 1000.0 + i * 10, t0.plusSeconds(i * 60L))
    }

    // Trois tronçons : 0 -> 2 par les sentiers, 2 -> 5 par les sentiers, 5 -> 7 en ligne droite.
    private val anchors = listOf(
        RouteAnchor(0, 45.0, 6.0, AnchorNext.TRAIL),
        RouteAnchor(2, 45.002, 6.004, AnchorNext.TRAIL),
        RouteAnchor(5, 45.005, 6.010, AnchorNext.STRAIGHT),
        RouteAnchor(7, 45.007, 6.014, null),
    )

    private val created = HikeTrack("Parcours", points, anchors, elevationEstimated = true)

    @Test
    fun pointsComeBackInReverseOrderWithPositionAndElevationAndNoTimestamp() {
        val reversed = reversedTrack(created)
        assertEquals(points.reversed().map { it.latitude to it.longitude }, reversed.points.map { it.latitude to it.longitude })
        assertEquals(points.reversed().map { it.elevationMeters }, reversed.points.map { it.elevationMeters })
        assertTrue(reversed.points.all { it.time == null })
        assertEquals(8, reversed.points.size)
    }

    @Test
    fun nameAndElevationOriginAreKept() {
        val reversed = reversedTrack(created)
        assertEquals("Parcours", reversed.name)
        assertTrue(reversed.elevationEstimated)
        assertEquals(false, reversedTrack(created.copy(elevationEstimated = false)).elevationEstimated)
    }

    @Test
    fun anchorsAreFlippedAndEachLegKeepsItsMode() {
        val reversed = reversedTrack(created)
        // Nouveau sens : 0 -> 2 en ligne droite (l'ancien 5 -> 7), puis 2 -> 5 et 5 -> 7 par les sentiers.
        assertEquals(
            listOf(
                RouteAnchor(0, 45.007, 6.014, AnchorNext.STRAIGHT),
                RouteAnchor(2, 45.005, 6.010, AnchorNext.TRAIL),
                RouteAnchor(5, 45.002, 6.004, AnchorNext.TRAIL),
                RouteAnchor(7, 45.0, 6.0, null),
            ),
            reversed.anchors,
        )
    }

    @Test
    fun reversedAnchorsStillSatisfyTheInvariants() {
        val reversed = reversedTrack(created)
        assertNotNull(reversed.anchors)
        assertEquals(reversed.anchors, RouteAnchor.validOrNull(reversed.anchors, reversed.points.size))
    }

    @Test
    fun anAnchorlessTrackStaysAnchorless() {
        assertNull(reversedTrack(HikeTrack("GPX", points)).anchors)
    }

    @Test
    fun twoAnchorsOnly() {
        val track = HikeTrack("Deux", points, listOf(RouteAnchor(0, 45.0, 6.0, AnchorNext.STRAIGHT), RouteAnchor(7, 45.007, 6.014, null)))
        assertEquals(
            listOf(RouteAnchor(0, 45.007, 6.014, AnchorNext.STRAIGHT), RouteAnchor(7, 45.0, 6.0, null)),
            reversedTrack(track).anchors,
        )
    }

    @Test
    fun reversingTwiceGivesTheStartingTrackExceptTimestamps() {
        val twice = reversedTrack(reversedTrack(created))
        assertEquals(created.copy(points = points.map { it.copy(time = null) }), twice)
        assertEquals(created.anchors, twice.anchors)
    }

    @Test
    fun bivouacsStayInPlaceTheirOrderFlipsAndIdsAreKept() {
        val bivouacs = listOf(BivouacPoint("a", 2), BivouacPoint("b", 5))
        assertEquals(
            listOf(BivouacPoint("b", 2), BivouacPoint("a", 5)),
            reversedBivouacPoints(bivouacs, 8),
        )
        assertEquals(bivouacs, reversedBivouacPoints(reversedBivouacPoints(bivouacs, 8), 8))
    }

    @Test
    fun aBivouacKeepsItsLocation() {
        val bivouacs = listOf(BivouacPoint("a", 3))
        val reversed = reversedTrack(created)
        val moved = reversedBivouacPoints(bivouacs, 8).single()
        assertEquals(points[3].latitude, reversed.points[moved.trackPointIndex].latitude, 0.0)
        assertEquals(points[3].longitude, reversed.points[moved.trackPointIndex].longitude, 0.0)
    }

    // --- RIC-258 (lot R1a) : itinéraire des tronçons et passages difficiles ---

    private val withVariants = listOf(
        RouteAnchor(0, 45.0, 6.0, AnchorNext.TRAIL, RouteVariant.MARKED),
        RouteAnchor(2, 45.002, 6.004, AnchorNext.TRAIL, RouteVariant.SHORTEST),
        RouteAnchor(5, 45.005, 6.010, AnchorNext.STRAIGHT),
        RouteAnchor(7, 45.007, 6.014, null),
    )

    private val passages = listOf(DifficultPassage(0, 2, 4, 150.0), DifficultPassage(3, 5, 6, 90.0))

    private val routed = HikeTrack("Parcours", points, withVariants, difficultPassages = passages)

    @Test
    fun theVariantStaysOnTheSameLegLikeTheMode() {
        val reversed = reversedTrack(routed)
        // Nouveau sens : 0 -> 2 droit (ancien 5 -> 7), 2 -> 5 était 2 -> 5 (SHORTEST), 5 -> 7 était 0 -> 2 (MARKED).
        assertEquals(
            listOf(RouteVariant.CLASSIC, RouteVariant.SHORTEST, RouteVariant.MARKED, RouteVariant.CLASSIC),
            reversed.anchors!!.map { it.variant },
        )
        assertEquals(listOf(AnchorNext.STRAIGHT, AnchorNext.TRAIL, AnchorNext.TRAIL, null), reversed.anchors!!.map { it.next })
    }

    @Test
    fun eachPassageKeepsItsGradeAndLengthAndItsStartBecomesItsOldEnd() {
        val reversed = reversedTrack(routed)
        // n - 1 = 7 : (0, 2) devient (5, 7) ; (3, 5) devient (2, 4) ; triés par début.
        assertEquals(listOf(DifficultPassage(2, 4, 6, 90.0), DifficultPassage(5, 7, 4, 150.0)), reversed.difficultPassages)
    }

    @Test
    fun twoReversalsGiveBackTheStartingTrackWithItsVariantsAndPassages() {
        val twice = reversedTrack(reversedTrack(routed))
        assertEquals(routed.anchors, twice.anchors)
        assertEquals(routed.difficultPassages, twice.difficultPassages)
        assertEquals(routed.points.map { it.latitude to it.longitude }, twice.points.map { it.latitude to it.longitude })
    }

    @Test
    fun aTrackWithoutPassageNorVariantStaysWithout() {
        val reversed = reversedTrack(created)
        assertTrue(reversed.difficultPassages.isEmpty())
        assertTrue(reversed.anchors!!.all { it.variant == RouteVariant.CLASSIC })
    }
}
