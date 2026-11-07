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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-23 : un parcours créé entre en Planification par le chemin d'un GPX ouvert puis enregistré
 * (FIRST_SAVE) : verrou d'import, Loaded, session persistée, entrée de banque sous le nom donné.
 */
@RunWith(RobolectricTestRunner::class)
class GpxImportCreatedRouteTest {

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

    @Test
    fun aCreatedRouteIsLoadedAndSavedToTheBankUnderItsName() {
        viewModel.openCreatedRoute(route, "  Boucle test  ")
        waitUntil { viewModel.bankedTraces.value.any { it.name == "Boucle test" } && ExclusiveOperations.current.value == null }

        val state = viewModel.uiState.value as GpxImportUiState.Loaded
        assertEquals("Boucle test", state.track.name)
        assertEquals(route.points, state.track.points)
        // Distance et dénivelé seulement : la durée dépend de la calibration, que DataStore livre
        // de façon asynchrone (même comportement qu'importGpx, hors sujet ici).
        val expected = planificationTotalStats(route.points, emptyList(), viewModel.activeCalibration.value)
        assertEquals(expected.distanceMeters, state.stats.distanceMeters, 1e-9)
        assertEquals(expected.elevationGainMeters, state.stats.elevationGainMeters, 1e-9)
        assertEquals(expected.elevationLossMeters, state.stats.elevationLossMeters, 1e-9)
        assertNotNull("lié à son entrée de banque", viewModel.currentBankedId.value)
        assertFalse(viewModel.dirty.value)
        assertTrue(viewModel.bivouacPoints.value.isEmpty())
        assertNull("aucun dialogue de nommage : le nom est déjà donné", viewModel.nameDialogRequest.value)
        assertEquals(1, viewModel.bankedTraces.value.size)
        assertTrue("session persistée", PlanificationGpxStore.dir(application).listFiles().orEmpty().any { it.isFile })
    }

    @Test
    fun aCreatedRouteIsRefusedCleanlyWhileAnotherOperationIsInFlight() {
        assertTrue(ExclusiveOperations.tryStart(ExclusiveOperation.BACKUP))
        viewModel.openCreatedRoute(route, "Boucle test")
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(viewModel.uiState.value is GpxImportUiState.Error)
        assertEquals(ExclusiveOperation.BACKUP, ExclusiveOperations.current.value)
        assertNull(viewModel.currentBankedId.value)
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
