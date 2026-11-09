package com.bivouac.app.route.revec

import com.bivouac.app.data.model.TrackPoint
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-23 (lot G1) : géométrie pure de la revectorisation. Coordonnées inventées, sur l'équateur :
 * 0,001 degré vaut environ 111,2 m dans les deux sens.
 */
class RevecGeometryTest {

    private fun p(lat: Double, lon: Double) = TrackPoint(lat, lon, null, null)

    /** [n] points alignés vers l'est, espacés de 0,001 degré. */
    private fun line(n: Int) = (0 until n).map { p(0.0, it * 0.001) }

    private fun proj(points: List<TrackPoint>) = LocalProjection.centeredOn(points)

    // --- Douglas-Peucker ---

    @Test
    fun aStraightLineKeepsOnlyItsTwoEnds() {
        assertEquals(listOf(0, 20), douglasPeuckerIndices(line(21), 50.0))
    }

    @Test
    fun aBendBeyondTheToleranceIsKeptAndOneWithinIsDropped() {
        // Coude de 0,001 degré (~111 m) : gardé à 50 m comme à 25 m.
        val far = listOf(p(0.0, 0.0), p(0.001, 0.002), p(0.0, 0.004))
        assertEquals(listOf(0, 1, 2), douglasPeuckerIndices(far, 50.0))
        assertEquals(listOf(0, 1, 2), douglasPeuckerIndices(far, 25.0))
        // Coude de 0,0004 degré (~44 m) : écarté à 50 m, gardé à 25 m.
        val near = listOf(p(0.0, 0.0), p(0.0004, 0.002), p(0.0, 0.004))
        assertEquals(listOf(0, 2), douglasPeuckerIndices(near, 50.0))
        assertEquals(listOf(0, 1, 2), douglasPeuckerIndices(near, 25.0))
    }

    @Test
    fun indicesAreIncreasingWithFirstAndLastAndFiveThousandPointsDoNotOverflowTheStack() {
        // Sinusoïde inventée de 5 000 points, amplitude ~555 m, période 100 points.
        val pts = (0 until 5000).map { i -> p(0.005 * sin(i * 2 * Math.PI / 100), i * 0.0002) }
        val kept = douglasPeuckerIndices(pts, 25.0)
        assertEquals(0, kept.first())
        assertEquals(4999, kept.last())
        assertTrue(kept.zipWithNext().all { (x, y) -> x < y })
        assertTrue("au moins les crêtes et les creux", kept.size > 100)
    }

    @Test
    fun confoundedPointsAndAClosedLoopAreHandled() {
        assertEquals(listOf(0, 1), douglasPeuckerIndices(listOf(p(0.0, 0.0), p(0.0, 0.0)), 50.0))
        assertEquals(listOf(0, 2), douglasPeuckerIndices(List(3) { p(0.0, 0.0) }, 50.0))
        // Boucle fermée : départ et arrivée confondus, la distance au « segment » est celle au point.
        val loop = listOf(p(0.0, 0.0), p(0.002, 0.0), p(0.002, 0.002), p(0.0, 0.002), p(0.0, 0.0))
        val kept = douglasPeuckerIndices(loop, 50.0)
        assertEquals(0, kept.first())
        assertEquals(4, kept.last())
        assertTrue(2 in kept)
    }

    // --- Hausdorff ---

    @Test
    fun identicalPolylinesAreAtZero() {
        val a = listOf(p(0.0, 0.0), p(0.001, 0.002), p(0.0, 0.004))
        assertEquals(0.0, hausdorffMeters(a, a, proj(a)), 1e-9)
    }

    @Test
    fun aShortcutSeenFromOneSideOnlyIsCaughtBySymmetry() {
        // Origine : aller-retour vers une pointe à 0,01 degré (~1 112 m) ; recalcul : tout droit.
        val origin = listOf(p(0.0, 0.0), p(0.0, 0.01), p(0.01, 0.01), p(0.0, 0.01), p(0.0, 0.02))
        val recalc = listOf(p(0.0, 0.0), p(0.0, 0.02))
        val pr = proj(origin)
        assertEquals(0.0, directedHausdorffMeters(recalc, origin, pr), 1e-6)
        assertEquals(1112.0, directedHausdorffMeters(origin, recalc, pr), 1.0)
        assertEquals(1112.0, hausdorffMeters(recalc, origin, pr), 1.0)
    }

    // --- Localisation et découpe ---

    @Test
    fun aBumpOfTheOriginInTheMiddle() {
        val origin = line(11).toMutableList().also { it[5] = p(0.001, 0.005) }
        val recalc = listOf(origin.first(), origin.last())
        assertEquals(4 to 6, localizeDivergence(origin, 0, 10, recalc, 60.0, proj(origin)))
    }

    @Test
    fun aDetourOfTheRecalcWhileEveryOriginPointStaysClose() {
        // Détour de 0,0007 degré (~78 m) au milieu du recalcul : tous les points d'origine sont à moins de 60 m.
        val origin = line(11)
        val recalc = listOf(p(0.0, 0.0), p(0.0, 0.0049), p(0.0007, 0.005), p(0.0, 0.0051), p(0.0, 0.010))
        assertEquals(4 to 6, localizeDivergence(origin, 0, 10, recalc, 60.0, proj(origin)))
    }

    @Test
    fun aDivergenceAtTheFirstPointGivesC1EqualToA() {
        val origin = line(11)
        val recalc = listOf(p(0.001, 0.0)) + origin.drop(1)
        assertEquals(0 to 1, localizeDivergence(origin, 0, 10, recalc, 60.0, proj(origin)))
    }

    @Test
    fun nothingDivergesGivesNullAndTheWholeLegStraight() {
        val origin = line(11)
        assertNull(localizeDivergence(origin, 0, 10, origin, 60.0, proj(origin)))
        assertEquals(listOf(RevecSpan(0, 10, true)), divergenceSpans(origin, 0, 10, origin, 60.0, proj(origin)))
    }

    @Test
    fun aDivergenceCoveringTheWholeLegGivesItStraight() {
        // Recalcul parallèle à ~111 m : tout diverge, (c1, c2) = (a, b).
        val origin = line(11)
        val recalc = origin.map { p(0.001, it.longitude) }
        assertEquals(0 to 10, localizeDivergence(origin, 0, 10, recalc, 60.0, proj(origin)))
        assertEquals(listOf(RevecSpan(0, 10, true)), divergenceSpans(origin, 0, 10, recalc, 60.0, proj(origin)))
    }

    @Test
    fun aSubRangeIsLocalizedInAbsoluteIndices() {
        val origin = line(21).toMutableList().also { it[15] = p(0.001, 0.015) }
        val recalc = listOf(origin[10], origin[20])
        assertEquals(14 to 16, localizeDivergence(origin, 10, 20, recalc, 60.0, proj(origin)))
        assertEquals(
            listOf(RevecSpan(10, 14, false), RevecSpan(14, 16, true), RevecSpan(16, 20, false)),
            divergenceSpans(origin, 10, 20, recalc, 60.0, proj(origin)),
        )
    }

    @Test
    fun emptyPiecesAreOmitted() {
        assertEquals(listOf(RevecSpan(0, 4, false), RevecSpan(4, 6, true), RevecSpan(6, 10, false)), splitAtDivergence(0, 10, 4, 6))
        assertEquals(listOf(RevecSpan(0, 6, true), RevecSpan(6, 10, false)), splitAtDivergence(0, 10, 0, 6))
        assertEquals(listOf(RevecSpan(0, 4, false), RevecSpan(4, 10, true)), splitAtDivergence(0, 10, 4, 10))
        assertEquals(listOf(RevecSpan(0, 10, true)), splitAtDivergence(0, 10, 0, 10))
    }

    @Test
    fun thePiecesCoverExactlyAB() {
        for ((c1, c2) in listOf(1 to 2, 3 to 9, 0 to 5, 5 to 10, 0 to 10)) {
            val spans = splitAtDivergence(0, 10, c1, c2)
            assertEquals(0, spans.first().start)
            assertEquals(10, spans.last().end)
            for (k in 0 until spans.size - 1) assertEquals(spans[k].end, spans[k + 1].start)
            assertTrue(spans.all { it.start < it.end })
        }
    }

    // --- Longueur ---

    @Test
    fun cumulativeLengthByHaversine() {
        val c = cumulativeLengthsMeters(line(3))
        assertEquals(0.0, c[0], 0.0)
        assertEquals(111.195, c[1], 0.01)
        assertEquals(222.39, c[2], 0.02)
    }
}
