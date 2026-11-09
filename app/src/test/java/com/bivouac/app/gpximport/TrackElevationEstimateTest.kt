package com.bivouac.app.gpximport

import com.bivouac.app.data.elevation.ElevationModel
import com.bivouac.app.data.elevation.GeoPosition
import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.TrackPoint
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-23 (lot F2) : la décision de proposer, et l'estimation pure (modèle factice, aucun réseau). */
class TrackElevationEstimateTest {

    private class FakeModel(private val answer: (Int, GeoPosition) -> Double?) : ElevationModel {
        var calls = 0

        override suspend fun elevationAt(latitude: Double, longitude: Double): Double? =
            elevationsAt(listOf(GeoPosition(latitude, longitude))).single()

        override suspend fun elevationsAt(points: List<GeoPosition>): List<Double?> {
            calls++
            return points.mapIndexed { i, p -> answer(i, p) }
        }
    }

    private val start = Instant.parse("2026-01-01T08:00:00Z")
    private val track = HikeTrack(
        "Trace test",
        listOf(
            TrackPoint(45.00, 6.00, null, start),
            TrackPoint(45.01, 6.00, 0.0, null),
            TrackPoint(45.02, 6.01, null, null),
        ),
        listOf(RouteAnchor(0, 45.0, 6.0, AnchorNext.STRAIGHT), RouteAnchor(2, 45.02, 6.01, null)),
    )

    // --- La décision de proposer : altitude exploitable x interrupteur x origine ---

    @Test
    fun anImportedFileWithoutElevationAndTheSwitchOnIsOffered() {
        assertTrue(shouldOfferElevationEstimate(elevationUsable = false, nonFreeFeaturesDisabled = false, origin = TrackLoadOrigin.IMPORTED_FILE))
    }

    @Test
    fun aUsableElevationIsNeverOffered() {
        assertFalse(shouldOfferElevationEstimate(elevationUsable = true, nonFreeFeaturesDisabled = false, origin = TrackLoadOrigin.IMPORTED_FILE))
    }

    @Test
    fun aSwitchedOffNonFreeSettingIsNeverOffered() {
        assertFalse(shouldOfferElevationEstimate(elevationUsable = false, nonFreeFeaturesDisabled = true, origin = TrackLoadOrigin.IMPORTED_FILE))
    }

    @Test
    fun onlyAnImportedFileIsOffered() {
        for (origin in TrackLoadOrigin.entries) {
            assertEquals(
                origin.name,
                origin == TrackLoadOrigin.IMPORTED_FILE,
                shouldOfferElevationEstimate(elevationUsable = false, nonFreeFeaturesDisabled = false, origin = origin),
            )
        }
    }

    // --- L'estimation ---

    @Test
    fun everyPointGetsTheModelElevationAndTheTrackIsCopiedWithTheMarker() = runBlocking {
        val model = FakeModel { i, _ -> 1000.0 + i * 10 }
        val result = estimateTrackElevation(track, model) { true }

        val done = result as ElevationEstimate.Done
        assertEquals(listOf(1000.0, 1010.0, 1020.0), done.track.points.map { it.elevationMeters })
        assertTrue(done.track.elevationEstimated)
        assertEquals("positions, heures, nom et points d'appui recopiés", track.points.map { it.latitude to it.time }, done.track.points.map { it.latitude to it.time })
        assertEquals(track.name, done.track.name)
        assertEquals(track.anchors, done.track.anchors)
        assertEquals("un seul appel par lot", 1, model.calls)
        assertFalse("la trace d'origine n'est pas modifiée", track.elevationEstimated)
        assertNull(track.points[0].elevationMeters)
    }

    @Test
    fun aSingleNullLeavesTheTrackAsItIs() = runBlocking {
        val model = FakeModel { i, _ -> if (i == 1) null else 1000.0 }
        assertSame(ElevationEstimate.Unavailable, estimateTrackElevation(track, model) { true })
        assertEquals("la trace d'origine n'a pas bougé", 0.0, track.points[1].elevationMeters!!, 0.0)
    }

    @Test
    fun aModelAnsweringTheWrongSizeIsUnavailable() = runBlocking {
        val short = object : ElevationModel {
            override suspend fun elevationAt(latitude: Double, longitude: Double): Double? = 1.0
            override suspend fun elevationsAt(points: List<GeoPosition>): List<Double?> = listOf(1.0)
        }
        assertSame(ElevationEstimate.Unavailable, estimateTrackElevation(track, short) { true })
    }

    @Test
    fun theModelIsNeverConsultedWhenTheSwitchIsOff() = runBlocking {
        val model = FakeModel { _, _ -> 1000.0 }
        assertSame(ElevationEstimate.Disabled, estimateTrackElevation(track, model) { false })
        assertEquals(0, model.calls)
    }

    @Test
    fun theSwitchIsReadAtEveryEstimate() = runBlocking {
        val model = FakeModel { _, _ -> 1000.0 }
        var enabled = true
        assertTrue(estimateTrackElevation(track, model) { enabled } is ElevationEstimate.Done)
        enabled = false
        assertSame(ElevationEstimate.Disabled, estimateTrackElevation(track, model) { enabled })
        assertEquals(1, model.calls)
    }
}
