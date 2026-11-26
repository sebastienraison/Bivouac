package com.bivouac.app.gpximport

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.db.BankedTrackRepository
import com.bivouac.app.data.db.BivouacDatabase
import com.bivouac.app.data.db.PlanificationGpxStore
import com.bivouac.app.data.elevation.ElevationModel
import com.bivouac.app.data.elevation.GeoPosition
import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.operations.ExclusiveOperations
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-23 (lot Q) : « Inverser le parcours » côté ViewModel, sans réseau. Coordonnées génériques,
 * inventées.
 */
@RunWith(RobolectricTestRunner::class)
class GpxImportReverseTest {

    private object NoModel : ElevationModel {
        override suspend fun elevationAt(latitude: Double, longitude: Double): Double? = null
        override suspend fun elevationsAt(points: List<GeoPosition>): List<Double?> = points.map { null }
    }

    private val application: Application = ApplicationProvider.getApplicationContext()
    private lateinit var viewModel: GpxImportViewModel
    private val t0 = Instant.parse("2026-06-01T08:00:00Z")

    private val route = HikeTrack(
        name = "Parcours test",
        points = List(8) { i -> TrackPoint(45.0 + i * 0.001, 6.0 + i * 0.002, 1000.0 + i * i * 5, t0.plusSeconds(i * 60L)) },
        anchors = listOf(
            RouteAnchor(0, 45.0, 6.0, AnchorNext.TRAIL),
            RouteAnchor(2, 45.002, 6.004, AnchorNext.TRAIL),
            RouteAnchor(5, 45.005, 6.010, AnchorNext.STRAIGHT),
            RouteAnchor(7, 45.007, 6.014, null),
        ),
    )

    @Before
    fun setUp() {
        BivouacDatabase.closeAndReset()
        application.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        PlanificationGpxStore.dir(application).deleteRecursively()
        ExclusiveOperations.resetForTests()
        viewModel = GpxImportViewModel(application, NoModel)
    }

    @After
    fun tearDown() {
        ExclusiveOperations.resetForTests()
        BivouacDatabase.closeAndReset()
        application.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        PlanificationGpxStore.dir(application).deleteRecursively()
    }

    private fun loaded() = viewModel.uiState.value as GpxImportUiState.Loaded

    private fun openRoute(): String {
        viewModel.openCreatedRoute(route, "Parcours test", bivouacTrackPointIndices = listOf(2))
        waitUntil { viewModel.currentBankedId.value != null && ExclusiveOperations.current.value == null }
        return viewModel.currentBankedId.value!!
    }

    private fun bankFile(id: String) = PlanificationGpxStore.resolve(application, PlanificationGpxStore.bankedRelativePath(id))

    @Test
    fun reversingMakesTheTraceUnsavedAndWritesNothing() {
        val id = openRoute()
        assertFalse(viewModel.dirty.value)
        val bytes = bankFile(id).readBytes()
        val before = loaded()

        viewModel.reverseOpenTrack()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(viewModel.dirty.value)
        assertEquals(id, viewModel.currentBankedId.value)
        assertEquals(before.track.points.reversed().map { it.latitude }, loaded().track.points.map { it.latitude })
        assertTrue(loaded().track.points.all { it.time == null })
        // D+ et D- s'échangent (tracé monotone : lissage mis à part, l'un devient l'autre).
        assertTrue(before.stats.elevationGainMeters > 0.0 && loaded().stats.elevationGainMeters < before.stats.elevationGainMeters)
        assertTrue(loaded().stats.elevationLossMeters > 0.0)
        assertTrue("le fichier de la banque est intact", bytes.contentEquals(bankFile(id).readBytes()))
        // Le bivouac (point 2 sur 8) est revenu au même endroit : point 5.
        assertEquals(listOf(5), viewModel.bivouacPoints.value.map { it.trackPointIndex })
    }

    @Test
    fun savingWritesTheReversedTraceWithItsAnchors() {
        val id = openRoute()
        viewModel.reverseOpenTrack()
        shadowOf(Looper.getMainLooper()).idle()

        viewModel.requestSave()
        shadowOf(Looper.getMainLooper()).idle()
        waitUntil { !viewModel.dirty.value }

        val (saved, bivouacs) = runBlocking { BankedTrackRepository(application).open(id)!! }
        assertEquals(route.points.reversed().map { it.latitude to it.longitude }, saved.points.map { it.latitude to it.longitude })
        assertTrue(saved.points.all { it.time == null })
        assertEquals(
            listOf(AnchorNext.STRAIGHT, AnchorNext.TRAIL, AnchorNext.TRAIL, null),
            saved.anchors?.map { it.next },
        )
        assertEquals(listOf(0, 2, 5, 7), saved.anchors?.map { it.pointIndex })
        assertEquals(listOf(5), bivouacs.map { it.trackPointIndex })
    }

    @Test
    fun anImportedTraceWithoutAnchorsCanBeReversedToo() {
        viewModel.openCreatedRoute(route.copy(anchors = null), "Importée")
        waitUntil { viewModel.currentBankedId.value != null && ExclusiveOperations.current.value == null }
        viewModel.reverseOpenTrack()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(viewModel.dirty.value)
        assertEquals(null, loaded().track.anchors)
        assertNotNull(loaded().track.points.first())
    }

    private fun waitUntil(timeoutMillis: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) {
                shadowOf(Looper.getMainLooper()).idle()
                return
            }
            Thread.sleep(5)
        }
        fail("condition jamais atteinte")
    }
}
