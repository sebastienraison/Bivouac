package com.bivouac.app.gpximport

import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.TrackStatsCalculator
import com.bivouac.app.data.model.BivouacPoint
import com.bivouac.app.data.model.TrackPoint
import java.time.Instant
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-265 : un parcours de la Planification est purement géométrique, ses heures ne sont pas lues.
 * Une trace horodatée dont la nuit est coupée loin du camp compte donc le saut dans le total, et la
 * somme des segments égale le total, bivouac ou non sur le trou. Traces sur un méridien : la
 * distance entre deux points vaut l'écart de leur abscisse.
 */
class PlanificationHasNoRecordingBreaksTest {

    private val degPerMeter = Math.toDegrees(1.0 / 6_371_000.0)
    private val calibration = SpeedCalibration.DEFAULT

    private fun elevation(northMeters: Double) = 1_800.0 - 0.03 * northMeters + 40.0 * sin(northMeters / 600.0)

    /**
     * 80 points espacés de 141 m. Avec [nightGapMeters], un trou est ouvert après l'index
     * [NIGHT_STOP] (20 h 30 locale, reprise à 7 h le lendemain) et les points suivants sont
     * décalés d'autant ; sans lui, la trace n'a pas d'heures.
     */
    private fun track(nightGapMeters: Double?): List<TrackPoint> {
        var north = 0.0
        return (0 until 80).map { i ->
            if (i > 0) north += 141.0 + if (nightGapMeters != null && i == NIGHT_STOP + 1) nightGapMeters else 0.0
            val time = nightGapMeters?.let {
                if (i <= NIGHT_STOP) Instant.parse("2026-07-01T18:30:00Z").minusSeconds(120L * (NIGHT_STOP - i))
                else Instant.parse("2026-07-02T05:00:00Z").plusSeconds(120L * (i - NIGHT_STOP - 1))
            }
            TrackPoint(45.0 + north * degPerMeter, 6.0, elevation(north), time)
        }
    }

    private fun assertSegmentsSumToTotal(points: List<TrackPoint>, bivouacs: List<BivouacPoint>) {
        val total = planificationTotalStats(points, calibration)
        val segments = planificationSegments(points, bivouacs, calibration)
        assertEquals(bivouacs.size + 1, segments.size)
        assertEquals(total.distanceMeters, segments.sumOf { it.stats.distanceMeters }, 1e-6)
        assertEquals(total.elevationGainMeters, segments.sumOf { it.stats.elevationGainMeters }, 1e-6)
        assertEquals(total.elevationLossMeters, segments.sumOf { it.stats.elevationLossMeters }, 1e-6)
    }

    @Test
    fun `sans heures, la somme des segments egale le total, avec ou sans bivouac`() {
        val points = track(nightGapMeters = null)
        val bivouacs = listOf(BivouacPoint("a", 20), BivouacPoint("b", NIGHT_STOP), BivouacPoint("c", 60))
        assertSegmentsSumToTotal(points, bivouacs)
        assertSegmentsSumToTotal(points, emptyList())
    }

    @Test
    fun `une nuit horodatee coupee a 2 km du camp compte le saut dans le total, bivouac sur le trou ou non`() {
        val points = track(nightGapMeters = 2_000.0)
        val geometric = TrackStatsCalculator.compute(points, calibration)
        assertEquals(geometric.distanceMeters, planificationTotalStats(points, calibration).distanceMeters, 0.0)
        // 79 pas de 141 m, plus le trou de 2 000 m : 79 * 141 + 2 000 = 13 139 m, à la filtration près.
        assertTrue("le saut de la nuit est dans le total", planificationTotalStats(points, calibration).distanceMeters > 13_000.0)

        assertSegmentsSumToTotal(points, listOf(BivouacPoint("pause", 20), BivouacPoint("nuit", NIGHT_STOP)))
        assertSegmentsSumToTotal(points, listOf(BivouacPoint("pause", 20)))
        assertSegmentsSumToTotal(points, emptyList())
    }

    @Test
    fun `poser, deplacer ou retirer un bivouac sur le trou ne change pas le total`() {
        val points = track(nightGapMeters = 2_000.0)
        val total = planificationTotalStats(points, calibration)
        for (index in listOf(NIGHT_STOP, NIGHT_STOP - 1, NIGHT_STOP + 1, 5)) {
            val segments = planificationSegments(points, listOf(BivouacPoint("b", index)), calibration)
            assertEquals(total.distanceMeters, segments.sumOf { it.stats.distanceMeters }, 1e-6)
            assertEquals(total.elevationGainMeters, segments.sumOf { it.stats.elevationGainMeters }, 1e-6)
            assertEquals(total.elevationLossMeters, segments.sumOf { it.stats.elevationLossMeters }, 1e-6)
        }
    }

    @Test
    fun `une nuit a 30 m du camp se lit comme le reste de la trace`() {
        val points = track(nightGapMeters = -111.0)
        assertSegmentsSumToTotal(points, listOf(BivouacPoint("nuit", NIGHT_STOP)))
        assertEquals(
            TrackStatsCalculator.compute(points, calibration).distanceMeters,
            planificationTotalStats(points, calibration).distanceMeters,
            0.0,
        )
    }

    private companion object {
        const val NIGHT_STOP = 39
    }
}
