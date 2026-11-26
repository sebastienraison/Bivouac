package com.bivouac.app.gpximport

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.db.BivouacDatabase
import com.bivouac.app.data.db.PlanificationGpxStore
import com.bivouac.app.data.elevation.ElevationModel
import com.bivouac.app.data.elevation.GeoPosition
import com.bivouac.app.data.gpx.GpxWriter
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.operations.ExclusiveOperations
import com.bivouac.app.data.prefs.SettingsPreferences
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-23 (lot F2) : la proposition à l'import, l'estimation et l'entrée de menu côté ViewModel, avec
 * un faux modèle de terrain (aucun réseau). Coordonnées génériques, inventées.
 */
@RunWith(RobolectricTestRunner::class)
class GpxImportEstimateElevationTest {

    private class FakeModel(var answer: (Int) -> Double?) : ElevationModel {
        var calls = 0

        override suspend fun elevationAt(latitude: Double, longitude: Double): Double? =
            elevationsAt(listOf(GeoPosition(latitude, longitude))).single()

        override suspend fun elevationsAt(points: List<GeoPosition>): List<Double?> {
            calls++
            return points.indices.map(answer)
        }
    }

    private val application: Application = ApplicationProvider.getApplicationContext()
    private val settings = SettingsPreferences(application)
    private val model = FakeModel { 1000.0 + it * 10 }
    private lateinit var viewModel: GpxImportViewModel

    private val flat = HikeTrack(
        name = "Sans altitude",
        points = listOf(
            TrackPoint(45.000, 6.000, null, null),
            TrackPoint(45.005, 6.001, null, null),
            TrackPoint(45.010, 6.000, null, null),
        ),
    )

    @Before
    fun setUp() {
        BivouacDatabase.closeAndReset()
        application.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        PlanificationGpxStore.dir(application).deleteRecursively()
        ExclusiveOperations.resetForTests()
        runBlocking { settings.setNonFreeFeaturesDisabled(false) }
        viewModel = GpxImportViewModel(application, model)
    }

    @After
    fun tearDown() {
        ExclusiveOperations.resetForTests()
        runBlocking { settings.setNonFreeFeaturesDisabled(false) }
        BivouacDatabase.closeAndReset()
        application.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        PlanificationGpxStore.dir(application).deleteRecursively()
    }

    private fun gpxFile(track: HikeTrack): Uri {
        val file = File.createTempFile("trace", ".gpx", application.cacheDir)
        file.writeText(GpxWriter.write(track, track.name ?: "Trace"))
        return Uri.fromFile(file)
    }

    private fun importFile(track: HikeTrack) {
        viewModel.importGpx(application.contentResolver, gpxFile(track))
        waitUntil { viewModel.uiState.value is GpxImportUiState.Loaded && ExclusiveOperations.current.value == null }
        // Laisse la proposition (posée après la persistance) arriver.
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun loaded() = viewModel.uiState.value as GpxImportUiState.Loaded

    // --- La proposition à l'import ---

    @Test
    fun aFileWithoutElevationIsOfferedTheEstimateOnce() {
        importFile(flat)
        waitUntil { viewModel.elevationEstimateOffer.value }
        viewModel.declineElevationEstimate()
        assertFalse(viewModel.elevationEstimateOffer.value)
        assertEquals("refuser ne consulte pas le modèle", 0, model.calls)
        assertFalse(loaded().track.elevationEstimated)
    }

    @Test
    fun aFileWithElevationIsNotOffered() {
        importFile(flat.copy(points = flat.points.mapIndexed { i, p -> p.copy(elevationMeters = 1000.0 + i * 20) }))
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(viewModel.elevationEstimateOffer.value)
    }

    @Test
    fun noOfferWhenTheNonFreeSwitchIsOff() {
        runBlocking { settings.setNonFreeFeaturesDisabled(true) }
        importFile(flat)
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(viewModel.elevationEstimateOffer.value)
    }

    @Test
    fun aCreatedRouteIsNotOffered() {
        viewModel.openCreatedRoute(flat, "Parcours test")
        waitUntil { viewModel.currentBankedId.value != null && ExclusiveOperations.current.value == null }
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(viewModel.elevationEstimateOffer.value)
    }

    // --- L'estimation ---

    @Test
    fun aSuccessfulEstimateRewritesTheTraceTheStatsAndTheBankedEntry() {
        viewModel.openCreatedRoute(flat, "Parcours test")
        waitUntil { viewModel.currentBankedId.value != null && ExclusiveOperations.current.value == null }
        val id = viewModel.currentBankedId.value!!
        assertFalse(loaded().stats.elevationAvailable)
        waitUntil { viewModel.bankedTraces.value.size == 1 }
        assertFalse(viewModel.bankedTraces.value.single().elevationAvailable == true)

        viewModel.estimateElevation()
        waitUntil { loaded().track.elevationEstimated && !viewModel.elevationEstimating.value }

        val track = loaded().track
        assertEquals(listOf(1000.0, 1010.0, 1020.0), track.points.map { it.elevationMeters })
        assertEquals(flat.points.map { it.latitude }, track.points.map { it.latitude })
        assertTrue(loaded().stats.elevationAvailable)
        assertTrue(loaded().stats.elevationGainMeters > 0)
        assertFalse(viewModel.elevationEstimateFailed.value)
        assertFalse(viewModel.dirty.value)
        assertEquals(id, viewModel.currentBankedId.value)
        waitUntil { viewModel.bankedTraces.value.single().elevationAvailable == true }
        val file = PlanificationGpxStore.resolve(application, PlanificationGpxStore.bankedRelativePath(id))
        val xml = file.readText()
        assertTrue(xml.contains("<ele>1010.0</ele>"))
        assertTrue(xml.contains("bivouac:elevation source=\"copernicus-glo30\""))
        assertTrue(xml.contains("<copyright"))
        assertEquals(1, model.calls)
    }

    @Test
    fun aNullAnywhereLeavesTheTraceAsItIsAndShowsTheFailure() {
        model.answer = { if (it == 1) null else 1000.0 }
        viewModel.openCreatedRoute(flat, "Parcours test")
        waitUntil { viewModel.currentBankedId.value != null && ExclusiveOperations.current.value == null }
        val before = loaded().track
        val id = viewModel.currentBankedId.value!!
        val bytes = PlanificationGpxStore.resolve(application, PlanificationGpxStore.bankedRelativePath(id)).readBytes()

        viewModel.estimateElevation()
        waitUntil { viewModel.elevationEstimateFailed.value }

        assertEquals(before, loaded().track)
        assertFalse(loaded().stats.elevationAvailable)
        assertFalse(viewModel.elevationEstimating.value)
        assertTrue(bytes.contentEquals(PlanificationGpxStore.resolve(application, PlanificationGpxStore.bankedRelativePath(id)).readBytes()))
        viewModel.dismissElevationEstimateFailure()
        assertFalse(viewModel.elevationEstimateFailed.value)

        // Le nouvel essai passe par le même geste.
        model.answer = { 1000.0 + it }
        viewModel.estimateElevation()
        waitUntil { loaded().track.elevationEstimated }
    }

    @Test
    fun theModelIsNeverConsultedWhenTheSwitchIsOffAtTheMomentOfTheAction() {
        viewModel.openCreatedRoute(flat, "Parcours test")
        waitUntil { viewModel.currentBankedId.value != null && ExclusiveOperations.current.value == null }
        runBlocking { settings.setNonFreeFeaturesDisabled(true) }

        viewModel.estimateElevation()
        waitUntil { !viewModel.elevationEstimating.value }
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, model.calls)
        assertFalse(loaded().track.elevationEstimated)
        assertFalse(viewModel.elevationEstimateFailed.value)
    }

    @Test
    fun anUnbankedImportedTraceIsEstimatedInMemoryAndInTheSession() {
        importFile(flat)
        waitUntil { viewModel.elevationEstimateOffer.value }

        viewModel.estimateElevation()
        waitUntil { loaded().track.elevationEstimated }

        assertFalse("la proposition se ferme", viewModel.elevationEstimateOffer.value)
        assertNull(viewModel.currentBankedId.value)
        assertTrue(loaded().stats.elevationAvailable)
        assertTrue("aucune entrée de la banque n'est créée", viewModel.bankedTraces.value.isEmpty())
    }

    @Test
    fun aPendingChangeOnABankedEntryIsNotWrittenBehindTheUsersBack() {
        viewModel.openCreatedRoute(flat, "Parcours test")
        waitUntil { viewModel.currentBankedId.value != null && ExclusiveOperations.current.value == null }
        val id = viewModel.currentBankedId.value!!
        viewModel.addBivouacPoint(1)
        waitUntil { viewModel.dirty.value }
        val bytes = PlanificationGpxStore.resolve(application, PlanificationGpxStore.bankedRelativePath(id)).readBytes()

        viewModel.estimateElevation()
        waitUntil { loaded().track.elevationEstimated }

        assertTrue("toujours non enregistrée", viewModel.dirty.value)
        assertTrue(bytes.contentEquals(PlanificationGpxStore.resolve(application, PlanificationGpxStore.bankedRelativePath(id)).readBytes()))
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
