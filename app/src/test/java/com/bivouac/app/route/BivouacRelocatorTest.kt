package com.bivouac.app.route

import com.bivouac.app.data.gpx.GeoMath
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-23 (lot C) : replacement des bivouacs sur un tracé modifié. Coordonnées génériques. */
class BivouacRelocatorTest {

    // Un mètre vers le nord, en degrés de latitude, sur la sphère de GeoMath.
    private val degPerMeter = Math.toDegrees(1.0 / 6_371_000.0)

    private fun north(meters: Double, east: Double = 6.0) = TrackPoint(45.0 + meters * degPerMeter, east, 1000.0, null)

    private fun track(vararg pts: TrackPoint) = HikeTrack("t", pts.toList())

    // Ancienne trace : un point tous les 100 m vers le nord, sur 1 km.
    private val old = track(*Array(11) { north(it * 100.0) })

    // Même trace décalée vers l'est d'environ [meters] mètres.
    private fun shiftedEast(meters: Double): HikeTrack {
        val degPerMeterEast = degPerMeter / Math.cos(Math.toRadians(45.0))
        return track(*Array(11) { north(it * 100.0, 6.0 + meters * degPerMeterEast) })
    }

    @Test
    fun withinTwoHundredMetersTheBivouacIsMovedToTheNearestPoint() {
        val moved = shiftedEast(150.0)
        val d = GeoMath.haversineMeters(old.points[3].latitude, old.points[3].longitude, moved.points[3].latitude, moved.points[3].longitude)
        assertTrue("décalage de l'essai : $d m", d in 140.0..160.0)
        val r = BivouacRelocator.relocate(old, listOf(3, 7), moved)
        assertEquals(listOf(3, 7), r.trackPointIndices)
        assertEquals(emptyList<Int>(), r.removedRanks)

        // Nouvelle trace plus dense : le plus proche n'a plus le même indice.
        val dense = track(*Array(21) { north(it * 50.0) })
        assertEquals(listOf(6, 14), BivouacRelocator.relocate(old, listOf(3, 7), dense).trackPointIndices)
    }

    @Test
    fun beyondTwoHundredMetersTheBivouacIsRemovedAndNamedByItsRank() {
        // Après 400 m, le tracé part à 300 m vers l'est : le 2e bivouac (indice 7, à 700 m) est à
        // 300 m de tout point.
        val pts = (0..4).map { north(it * 100.0) } + shiftedEast(300.0).points.subList(5, 11)
        val r = BivouacRelocator.relocate(old, listOf(3, 7), track(*pts.toTypedArray()))
        assertEquals(listOf(3), r.trackPointIndices)
        assertEquals(listOf(2), r.removedRanks)
    }

    @Test
    fun theLimitIsTwoHundredMetersIncluded() {
        val oldNearLimit = track(north(0.0), north(199.5), north(200.5), north(1_000.0))
        val far = track(north(0.0), north(1_500.0))
        val r = BivouacRelocator.relocate(oldNearLimit, listOf(1, 2), far)
        assertEquals("199,5 m : gardé", listOf(0), r.trackPointIndices)
        assertEquals("200,5 m : retiré", listOf(2), r.removedRanks)
        assertEquals(200.0, BivouacRelocator.MAX_DISTANCE_METERS, 0.0)
    }

    @Test
    fun twoBivouacsOnTheSamePointKeepOnlyTheFirst() {
        // Nouveau tracé de deux points seulement (une ligne droite) : les bivouacs 4 et 5 tombent sur le même.
        val straight = track(north(0.0), north(450.0), north(1_000.0))
        val r = BivouacRelocator.relocate(old, listOf(4, 5), straight)
        assertEquals(listOf(1), r.trackPointIndices)
        assertEquals("le second est retiré", listOf(2), r.removedRanks)
    }

    @Test
    fun orderIsKeptAndTheResultIsAscending() {
        val dense = track(*Array(41) { north(it * 25.0) })
        val r = BivouacRelocator.relocate(old, listOf(2, 5, 9), dense)
        assertEquals(listOf(8, 20, 36), r.trackPointIndices)
        assertEquals(emptyList<Int>(), r.removedRanks)
    }

    @Test
    fun anIndexOutsideTheOldTrackIsRemoved() {
        val r = BivouacRelocator.relocate(old, listOf(3, 42), old)
        assertEquals(listOf(3), r.trackPointIndices)
        assertEquals(listOf(2), r.removedRanks)
    }

    @Test
    fun aBivouacNearAStraightLegCanBeFarFromAnyPoint() {
        // Cas documenté au rapport : un tronçon en ligne droite n'a que ses deux extrémités. Le
        // bivouac est sur la ligne même, mais à 500 m de chacun de ses points : il est retiré.
        val straight = track(north(0.0), north(1_000.0))
        val r = BivouacRelocator.relocate(old, listOf(5), straight)
        assertEquals(emptyList<Int>(), r.trackPointIndices)
        assertEquals(listOf(1), r.removedRanks)
    }
}
