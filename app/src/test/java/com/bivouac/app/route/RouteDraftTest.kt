package com.bivouac.app.route

import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.gpximport.planificationTotalStats
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-23 : assemblage, chiffres et squelette du brouillon, sur des états construits à la main. */
class RouteDraftTest {

    private val cal = SpeedCalibration.DEFAULT

    private fun tp(lat: Double, lon: Double, ele: Double) = TrackPoint(lat, lon, ele, null)

    private fun leg(id: Long, vararg pts: TrackPoint, mode: LegMode = LegMode.TRAILS) =
        RouteLeg(id, mode, LegState.Computed(pts.toList()))

    // A -> B -> C, jonctions exactement aux mêmes positions.
    private val ab = arrayOf(tp(45.00, 6.00, 1000.0), tp(45.005, 6.001, 1080.0), tp(45.01, 6.00, 1150.0))
    private val bc = arrayOf(tp(45.01, 6.00, 1150.0), tp(45.01, 6.005, 1120.0), tp(45.01, 6.01, 1100.0))
    private val draft = RouteDraft(listOf(A, B, C), listOf(leg(1, *ab), leg(2, *bc)))

    @Test
    fun assemblyDropsTheDuplicateAtEachJunction() {
        val track = draft.toHikeTrack("Parcours test")!!
        assertEquals("Parcours test", track.name)
        assertEquals((ab + bc.drop(1)).toList(), track.points)
        assertEquals(5, track.points.size)
        track.points.zipWithNext().forEach { (p, q) ->
            assertTrue("deux points consécutifs identiques", p.latitude != q.latitude || p.longitude != q.longitude)
        }
    }

    @Test
    fun assemblyKeepsBothPointsWhenTheJunctionDoesNotCoincide() {
        val shifted = arrayOf(tp(45.0101, 6.00, 1150.0), tp(45.01, 6.01, 1100.0))
        val d = RouteDraft(listOf(A, B, C), listOf(leg(1, *ab), leg(2, *shifted)))
        assertEquals(5, d.assembledPoints()!!.size)
    }

    @Test
    fun assemblyIsRefusedWhileALegIsComputingOrFailed() {
        val computing = draft.copy(legs = listOf(draft.legs[0], RouteLeg(2, LegMode.TRAILS, LegState.Computing)))
        val failed = draft.copy(legs = listOf(draft.legs[0], RouteLeg(2, LegMode.TRAILS, LegState.Failed(RoutingResult.NotReady))))
        assertNull(computing.toHikeTrack("x"))
        assertNull(failed.toHikeTrack("x"))
        assertNull(failed.totalStats(cal))
        assertNull(RouteDraft(listOf(A), emptyList()).toHikeTrack("x"))
        assertNull(RouteDraft.EMPTY.toHikeTrack("x"))
    }

    @Test
    fun totalAndLegStatsUseThePlanificationComputation() {
        val total = draft.totalStats(cal)
        assertEquals(planificationTotalStats(draft.assembledPoints()!!, cal), total)
        assertEquals(planificationTotalStats(bc.toList(), cal), draft.legStats(1, cal))
        val leg0 = draft.legStats(0, cal)!!
        assertTrue(leg0.distanceMeters > 1000.0)
        assertTrue(leg0.elevationGainMeters > 0.0)
        assertNull(draft.legStats(2, cal))
        assertNotNull(total)
    }

    @Test
    fun pointElevationComesFromTheTouchingLegs() {
        assertEquals(1000.0, draft.pointElevation(0)!!, 0.0)
        assertEquals(1150.0, draft.pointElevation(1)!!, 0.0)
        assertEquals(1100.0, draft.pointElevation(2)!!, 0.0)
        val partial = draft.copy(legs = listOf(RouteLeg(1, LegMode.TRAILS, LegState.Computing), draft.legs[1]))
        assertNull(partial.pointElevation(0))
        assertEquals("repli sur le tronçon qui part du point", 1150.0, partial.pointElevation(1)!!, 0.0)
    }

    @Test
    fun skeletonRoundTripsExactlyInAFewBytes() {
        val loop = RouteSkeleton(
            listOf(A, B, RoutePoint(45.0123456789, 6.0987654321), A),
            listOf(LegMode.TRAILS, LegMode.STRAIGHT, LegMode.TRAILS),
        )
        val bytes = loop.encode()
        assertEquals("version 2 : un octet de mode, un d'itinéraire par tronçon, un de mode en cours", 5 + 16 * 4 + 3 + 3 + 1, bytes.size)
        val back = RouteSkeleton.decode(bytes)
        assertEquals(loop, back)
        assertEquals("la boucle reste exacte", back!!.points.first(), back.points.last())

        assertEquals(RouteSkeleton(emptyList(), emptyList()), RouteSkeleton.decode(RouteSkeleton(emptyList(), emptyList()).encode()))
        assertArrayEquals(loop.encode(), back.encode())
    }

    @Test
    fun unreadableSkeletonDecodesToNull() {
        val good = RouteSkeleton(listOf(A, B), listOf(LegMode.TRAILS)).encode()
        assertNull(RouteSkeleton.decode(ByteArray(0)))
        assertNull(RouteSkeleton.decode(good.copyOf(good.size - 1)))
        assertNull(RouteSkeleton.decode(good.copyOf().also { it[0] = 9 }))
        assertNull(RouteSkeleton.decode(good.copyOf().also { it[it.size - 1] = 7 }))
    }
}
