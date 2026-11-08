package com.bivouac.app.gpximport

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.db.BivouacDatabase
import com.bivouac.app.data.db.PlanificationGpxStore
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.operations.ExclusiveOperation
import com.bivouac.app.data.operations.ExclusiveOperations
import com.bivouac.app.route.EditedRouteRequest
import com.bivouac.app.route.EditedRouteWrite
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
 * RIC-23 (lot D) : un parcours réédité écrase son entrée de banque sous le verrou d'opérations
 * longues, puis s'ouvre comme au toucher sur sa ligne ; sans changement, il s'ouvre sans écriture.
 */
@RunWith(RobolectricTestRunner::class)
class GpxImportEditedRouteTest {

    private val application: Application = ApplicationProvider.getApplicationContext()
    private lateinit var viewModel: GpxImportViewModel

    private val route = HikeTrack(
        name = "Parcours test",
        points = listOf(
            TrackPoint(45.00, 6.00, 1000.0, null),
            TrackPoint(45.005, 6.001, 1080.0, null),
            TrackPoint(45.01, 6.00, 1150.0, null),
        ),
    )

    @Before
    fun setUp() {
        BivouacDatabase.closeAndReset()
        application.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        PlanificationGpxStore.dir(application).deleteRecursively()
        ExclusiveOperations.resetForTests()
        viewModel = GpxImportViewModel(application)
    }

    @After
    fun tearDown() {
        ExclusiveOperations.resetForTests()
        BivouacDatabase.closeAndReset()
        application.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        PlanificationGpxStore.dir(application).deleteRecursively()
    }

    private val edited = HikeTrack(
        name = "Boucle test",
        points = listOf(
            TrackPoint(45.00, 6.00, 1000.0, null),
            TrackPoint(45.004, 6.002, 1060.0, null),
            TrackPoint(45.008, 6.004, 1120.0, null),
            TrackPoint(45.01, 6.00, 1150.0, null),
        ),
    )

    /** Une entrée de la banque, créée par le chemin du lot B ; renvoie son id. */
    private fun bankedEntry(): String {
        viewModel.openCreatedRoute(route, "Boucle test")
        waitUntil { viewModel.bankedTraces.value.any { it.name == "Boucle test" } && ExclusiveOperations.current.value == null }
        return viewModel.currentBankedId.value!!
    }

    @Test
    fun anEditedRouteOverwritesItsEntryAndOpensIt() {
        val id = bankedEntry()
        val before = viewModel.bankedTraces.value.single()
        viewModel.applyEditedRoute(EditedRouteRequest(id, EditedRouteWrite("Boucle test", edited, listOf(1, 2))))
        waitUntil { (viewModel.uiState.value as? GpxImportUiState.Loaded)?.track?.points?.size == 4 && ExclusiveOperations.current.value == null }

        val state = viewModel.uiState.value as GpxImportUiState.Loaded
        assertEquals(edited.points, state.track.points)
        assertEquals("même entrée, mêmes nom et id", id, viewModel.currentBankedId.value)
        val entries = viewModel.bankedTraces.value
        assertEquals("une seule entrée", 1, entries.size)
        assertEquals("Boucle test", entries.single().name)
        assertEquals("1,2", entries.single().bivouacTrackPointIndices)
        assertEquals(listOf(1, 2), viewModel.bivouacPoints.value.map { it.trackPointIndex })
        val expected = planificationTotalStats(edited.points, viewModel.bivouacPoints.value, viewModel.activeCalibration.value)
        assertEquals(expected.distanceMeters, entries.single().distanceMeters, 1e-9)
        assertEquals(expected.elevationGainMeters, entries.single().elevationGainMeters, 1e-9)
        assertTrue("écrit après l'ancienne version", entries.single().savedAt >= before.savedAt)
        assertFalse(viewModel.dirty.value)
        assertNull(viewModel.nameDialogRequest.value)
    }

    @Test
    fun anUnchangedRouteIsOpenedWithoutAnyWrite() {
        val id = bankedEntry()
        val before = viewModel.bankedTraces.value.single()
        viewModel.applyEditedRoute(EditedRouteRequest(id, null))
        waitUntil { viewModel.uiState.value is GpxImportUiState.Loaded }

        assertEquals(route.points, (viewModel.uiState.value as GpxImportUiState.Loaded).track.points)
        assertEquals(id, viewModel.currentBankedId.value)
        assertEquals("rien d'écrit", before.savedAt, viewModel.bankedTraces.value.single().savedAt)
    }

    @Test
    fun anEditedRouteIsRefusedCleanlyWhileAnotherOperationIsInFlight() {
        val id = bankedEntry()
        assertTrue(ExclusiveOperations.tryStart(ExclusiveOperation.BACKUP))
        viewModel.applyEditedRoute(EditedRouteRequest(id, EditedRouteWrite("Boucle test", edited, emptyList())))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(viewModel.uiState.value is GpxImportUiState.Error)
        assertEquals(ExclusiveOperation.BACKUP, ExclusiveOperations.current.value)
        assertEquals("entrée intacte", 3, PlanificationGpxStore.resolve(application, viewModel.bankedTraces.value.single().gpxFilePath).readText().split("<trkpt").size - 1)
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
