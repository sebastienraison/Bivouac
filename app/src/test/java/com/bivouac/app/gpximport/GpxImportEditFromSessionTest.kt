package com.bivouac.app.gpximport

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.db.BivouacDatabase
import com.bivouac.app.data.db.PlanificationGpxStore
import com.bivouac.app.data.db.SafeFileWriter
import com.bivouac.app.data.db.SavedTrackRepository
import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.operations.ExclusiveOperations
import com.bivouac.app.route.EditedRouteRequest
import com.bivouac.app.route.EditedRouteWrite
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-23 (lot D3) : « Modifier le parcours » depuis la trace ouverte. La session (bivouacs non
 * enregistrés compris) est écrite sur le disque AVANT l'ouverture de l'écran ; sans modification
 * réelle elle reste telle quelle, sans écriture ni relecture de la banque ; avec modification elle
 * suit le chemin du lot D. Les échecs sont réels (un dossier occupe la place du temporaire).
 */
@RunWith(RobolectricTestRunner::class)
class GpxImportEditFromSessionTest {

    private val application: Application = ApplicationProvider.getApplicationContext()
    private lateinit var viewModel: GpxImportViewModel

    private val points = listOf(
        TrackPoint(45.00, 6.00, 1000.0, null),
        TrackPoint(45.005, 6.001, 1080.0, null),
        TrackPoint(45.01, 6.00, 1150.0, null),
        TrackPoint(45.01, 6.005, 1160.0, null),
        TrackPoint(45.01, 6.01, 1170.0, null),
    )
    private val route = HikeTrack(
        name = "Parcours test",
        points = points,
        anchors = listOf(
            RouteAnchor(0, 45.0, 6.0, AnchorNext.TRAIL),
            RouteAnchor(2, 45.01, 6.0, AnchorNext.TRAIL),
            RouteAnchor(4, 45.01, 6.01, null),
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

    private fun bankedFile(id: String) =
        PlanificationGpxStore.resolve(application, PlanificationGpxStore.bankedRelativePath(id))

    private fun sessionFile() =
        PlanificationGpxStore.resolve(application, PlanificationGpxStore.savedRelativePath())

    private fun blockTemp(target: File) {
        val temp = SafeFileWriter.tempFor(target)
        assertTrue(temp.mkdirs())
        File(temp, "occupant").writeText("x")
    }

    /** Un parcours de la banque ouvert à l'écran ; renvoie son id. */
    private fun openedRoute(track: HikeTrack = route): String {
        viewModel.openCreatedRoute(track, "Boucle test")
        waitUntil { viewModel.currentBankedId.value != null && ExclusiveOperations.current.value == null }
        // Les enregistrements automatiques de l'ouverture finissent avant la suite.
        waitUntil { sessionFile().exists() }
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        return viewModel.currentBankedId.value!!
    }

    private fun sessionBivouacsOnDisk(): List<Int> =
        runBlocking { SavedTrackRepository(application).loadLast()!!.bivouacPoints.map { it.trackPointIndex } }

    // --- Sans modification réelle -------------------------------------------------------------

    @Test
    fun withoutRealChangeTheSessionIsLeftExactlyAsItWasAndNothingIsWritten() {
        val id = openedRoute()
        viewModel.addBivouacPoint(1)
        waitUntil { viewModel.dirty.value }
        val stateBefore = viewModel.uiState.value
        val bivouacsBefore = viewModel.bivouacPoints.value
        val bankBefore = viewModel.bankedTraces.value.single()
        val bankBytes = bankedFile(id).readBytes()

        viewModel.applyEditedRoute(EditedRouteRequest(id, null, fromSession = true))
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()

        assertSame("session intacte, pas relue depuis la banque", stateBefore, viewModel.uiState.value)
        assertEquals("mêmes bivouacs, mêmes identifiants", bivouacsBefore, viewModel.bivouacPoints.value)
        assertTrue("état non enregistré conservé", viewModel.dirty.value)
        assertEquals(id, viewModel.currentBankedId.value)
        assertEquals("rien d'écrit", bankBefore.savedAt, viewModel.bankedTraces.value.single().savedAt)
        assertEquals("le bivouac non enregistré n'est pas en banque", "", viewModel.bankedTraces.value.single().bivouacTrackPointIndices)
        assertTrue(bankBytes.contentEquals(bankedFile(id).readBytes()))
    }

    @Test
    fun theSameUnchangedEditFromTheBankRowStillOpensTheEntryFromTheBank() {
        val id = openedRoute()
        viewModel.addBivouacPoint(1)
        waitUntil { viewModel.dirty.value }

        viewModel.applyEditedRoute(EditedRouteRequest(id, null))
        waitUntil { viewModel.uiState.value is GpxImportUiState.Loaded && !viewModel.dirty.value }

        assertTrue("relue depuis la banque : le bivouac non enregistré disparaît", viewModel.bivouacPoints.value.isEmpty())
    }

    @Test
    fun afterProcessDeathAnUnchangedEditBringsTheSessionBackFromTheDisk() {
        val id = openedRoute()
        viewModel.addBivouacPoint(1)
        waitUntil { viewModel.dirty.value }
        viewModel.requestEditOpenRoute { }
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()

        // Nouveau ViewModel : l'écran de Planification est recréé sans session ouverte.
        viewModel = GpxImportViewModel(application)
        assertTrue(viewModel.uiState.value is GpxImportUiState.Idle)
        viewModel.applyEditedRoute(EditedRouteRequest(id, null, fromSession = true))
        waitUntil { viewModel.uiState.value is GpxImportUiState.Loaded }

        assertEquals(listOf(1), viewModel.bivouacPoints.value.map { it.trackPointIndex })
        assertEquals(id, viewModel.currentBankedId.value)
    }

    // --- Avec modification réelle -------------------------------------------------------------

    @Test
    fun aRealChangeWritesTheSessionBivouacsUnderTheEntryIdAndOpensItWithNothingPending() {
        val id = openedRoute()
        viewModel.addBivouacPoint(1)
        waitUntil { viewModel.dirty.value }
        val before = viewModel.bankedTraces.value.single()
        val edited = route.copy(points = points + TrackPoint(45.02, 6.01, 1180.0, null), anchors = null)

        viewModel.applyEditedRoute(EditedRouteRequest(id, EditedRouteWrite("Boucle test", edited, listOf(1, 3)), fromSession = true))
        waitUntil { (viewModel.uiState.value as? GpxImportUiState.Loaded)?.track?.points?.size == 6 && ExclusiveOperations.current.value == null }

        assertEquals(id, viewModel.currentBankedId.value)
        assertEquals(listOf(1, 3), viewModel.bivouacPoints.value.map { it.trackPointIndex })
        val entry = viewModel.bankedTraces.value.single()
        assertEquals("1,3", entry.bivouacTrackPointIndices)
        assertEquals("Boucle test", entry.name)
        assertTrue(entry.savedAt >= before.savedAt)
        assertFalse("sans modification en attente", viewModel.dirty.value)
    }

    @Test
    fun aFailedWriteGivesTheOpenSessionBackAsItWasAndShowsTheMessage() {
        val id = openedRoute()
        viewModel.addBivouacPoint(1)
        waitUntil { viewModel.dirty.value }
        val stateBefore = viewModel.uiState.value
        val bivouacsBefore = viewModel.bivouacPoints.value
        blockTemp(bankedFile(id))
        val edited = route.copy(points = points + TrackPoint(45.02, 6.01, 1180.0, null), anchors = null)

        viewModel.applyEditedRoute(EditedRouteRequest(id, EditedRouteWrite("Boucle test", edited, listOf(1)), fromSession = true))
        waitUntil { viewModel.writeFailure.value != null && ExclusiveOperations.current.value == null }

        assertSame(stateBefore, viewModel.uiState.value)
        assertEquals(bivouacsBefore, viewModel.bivouacPoints.value)
        assertTrue(viewModel.dirty.value)
    }

    // --- L'entrée du menu : la session est sur le disque avant l'ouverture --------------------

    @Test
    fun theSessionIsFullyOnDiskWithItsUnsavedBivouacsBeforeTheScreenOpens() {
        val id = openedRoute()
        viewModel.addBivouacPoint(1)
        viewModel.addBivouacPoint(3)
        // Aucune attente de l'enregistrement automatique : c'est requestEditOpenRoute qui garantit.
        var opened: String? = null
        var onDiskWhenOpened: List<Int>? = null
        viewModel.requestEditOpenRoute {
            opened = it
            onDiskWhenOpened = sessionBivouacsOnDisk()
        }
        waitUntil { opened != null }

        assertEquals(id, opened)
        assertEquals("déjà sur le disque à l'instant de l'ouverture", listOf(1, 3), onDiskWhenOpened)
        assertEquals(id, runBlocking { SavedTrackRepository(application).loadLast()!!.bankedId })
    }

    @Test
    fun aFailedSessionWriteOpensNothingAndShowsTheMessage() {
        openedRoute()
        viewModel.addBivouacPoint(1)
        waitUntil { viewModel.dirty.value }
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        blockTemp(sessionFile())
        var opened = false

        viewModel.requestEditOpenRoute { opened = true }
        waitUntil { viewModel.writeFailure.value != null }

        assertNotNull(viewModel.writeFailure.value)
        assertFalse(opened)
    }

    @Test
    fun nothingHappensWithoutABankedTraceCarryingAnchors() {
        var opened = false
        viewModel.requestEditOpenRoute { opened = true }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("rien d'ouvert", opened)

        openedRoute(route.copy(anchors = null))
        viewModel.requestEditOpenRoute { opened = true }
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("trace ordinaire, sans points d'appui", opened)
        assertNull(viewModel.writeFailure.value)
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
