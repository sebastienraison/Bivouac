package com.bivouac.app.gpximport

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.db.BivouacDatabase
import com.bivouac.app.data.db.PlanificationGpxStore
import com.bivouac.app.data.db.SafeFileWriter
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.operations.ExclusiveOperations
import com.bivouac.app.route.EditedRouteRequest
import com.bivouac.app.route.EditedRouteWrite
import java.io.File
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
 * RIC-23 (lot D2) : un échec d'écriture demandée par l'utilisateur affiche le message commun
 * (writeFailure), l'app ne plante pas et l'état affiché reste celui d'avant le geste.
 *
 * Les échecs sont réels, rien n'est simulé : un dossier non vide occupe la place du temporaire de
 * l'entrée visée (écriture d'une entrée connue), ou un fichier ordinaire occupe la place du dossier
 * gpx-planif/ (écriture d'une nouvelle entrée).
 */
@RunWith(RobolectricTestRunner::class)
class GpxImportWriteFailureTest {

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

    private fun bankedFile(id: String) =
        PlanificationGpxStore.resolve(application, PlanificationGpxStore.bankedRelativePath(id))

    /** Une entrée de la banque ouverte à l'écran ; renvoie son id. */
    private fun openedBankedEntry(): String {
        viewModel.openCreatedRoute(route, "Boucle test")
        waitUntil { viewModel.currentBankedId.value != null && ExclusiveOperations.current.value == null }
        return viewModel.currentBankedId.value!!
    }

    private fun blockTemp(target: File) {
        val temp = SafeFileWriter.tempFor(target)
        assertTrue(temp.mkdirs())
        File(temp, "occupant").writeText("x")
    }

    private fun blockWholeDirectory() {
        val dir = PlanificationGpxStore.dir(application)
        dir.deleteRecursively()
        dir.writeText("pas un répertoire")
    }

    private fun nameOf(state: GpxImportUiState) = (state as GpxImportUiState.Loaded).track.name

    // --- 2. Enregistrer depuis la Planification ------------------------------------------------

    @Test
    fun aFailedSaveKeepsTheTraceOpenUnsavedAndShowsTheMessage() {
        val id = openedBankedEntry()
        viewModel.addBivouacPoint(1)
        waitUntil { viewModel.dirty.value }
        val bytesBefore = bankedFile(id).readBytes()
        blockTemp(bankedFile(id))

        viewModel.requestSave()
        waitUntil { viewModel.writeFailure.value != null }

        assertNotNull(viewModel.writeFailure.value!!.detail)
        assertTrue("dirty inchangé", viewModel.dirty.value)
        assertEquals("id courant inchangé", id, viewModel.currentBankedId.value)
        assertEquals("Boucle test", nameOf(viewModel.uiState.value))
        assertEquals(listOf(1), viewModel.bivouacPoints.value.map { it.trackPointIndex })
        assertTrue(bytesBefore.contentEquals(bankedFile(id).readBytes()))
    }

    @Test
    fun aFailedSaveThenCloseDoesNotCloseTheTrace() {
        val id = openedBankedEntry()
        viewModel.addBivouacPoint(1)
        waitUntil { viewModel.dirty.value }
        blockTemp(bankedFile(id))

        viewModel.saveAndClose()
        waitUntil { viewModel.writeFailure.value != null }

        assertTrue("la trace reste ouverte", viewModel.uiState.value is GpxImportUiState.Loaded)
        assertEquals(id, viewModel.currentBankedId.value)
        assertTrue(viewModel.dirty.value)
    }

    @Test
    fun theMessageIsDismissed() {
        val id = openedBankedEntry()
        viewModel.addBivouacPoint(1)
        blockTemp(bankedFile(id))
        viewModel.requestSave()
        waitUntil { viewModel.writeFailure.value != null }

        viewModel.dismissWriteFailure()

        assertNull(viewModel.writeFailure.value)
    }

    // --- 3. Dupliquer dans la banque -----------------------------------------------------------

    @Test
    fun aFailedDuplicateKeepsTheSessionOnTheOriginalEntry() {
        val id = openedBankedEntry()
        // Le dossier devient inutilisable : la nouvelle entrée ne peut pas s'écrire.
        blockWholeDirectory()

        viewModel.requestDuplicate()
        viewModel.confirmNameDialog("Copie de Boucle test")
        waitUntil { viewModel.writeFailure.value != null }

        assertEquals("la session reste sur l'entrée d'origine", id, viewModel.currentBankedId.value)
        assertEquals("Boucle test", nameOf(viewModel.uiState.value))
        assertEquals(1, viewModel.bankedTraces.value.size)
    }

    // --- 4. Parcours créé en Planification -----------------------------------------------------

    @Test
    fun aFailedCreatedRouteStaysOpenAndUnsavedSoSaveCanBeRetried() {
        blockWholeDirectory()

        viewModel.openCreatedRoute(route, "Boucle test")
        waitUntil { viewModel.writeFailure.value != null && ExclusiveOperations.current.value == null }

        assertTrue("la trace reste ouverte", viewModel.uiState.value is GpxImportUiState.Loaded)
        assertNull("non enregistrée", viewModel.currentBankedId.value)
        assertEquals(route.points, (viewModel.uiState.value as GpxImportUiState.Loaded).track.points)
        assertTrue(viewModel.bankedTraces.value.isEmpty())

        // Le disque redevient utilisable : « Enregistrer » réussit.
        PlanificationGpxStore.dir(application).delete()
        viewModel.dismissWriteFailure()
        viewModel.requestSave()
        // La trace créée porte le nom donné à la création : pas de dialogue de nom si elle en a un ;
        // sinon le dialogue de premier enregistrement s'ouvre et on le valide.
        if (viewModel.nameDialogRequest.value != null) viewModel.confirmNameDialog("Boucle test")
        waitUntil { viewModel.currentBankedId.value != null }
        assertNull(viewModel.writeFailure.value)
    }

    // --- 5. Renommer depuis la liste -----------------------------------------------------------

    @Test
    fun aFailedRenameFromTheListShowsTheMessageAndKeepsTheOldName() {
        val id = openedBankedEntry()
        viewModel.discardAndClose()
        waitUntil { viewModel.uiState.value is GpxImportUiState.Idle }
        blockTemp(bankedFile(id))

        viewModel.requestRenameFromList(id, "Boucle test")
        viewModel.confirmNameDialog("Autre nom")
        waitUntil { viewModel.writeFailure.value != null }

        assertEquals("Boucle test", viewModel.bankedTraces.value.single().name)
    }

    // --- 1. Modifier un parcours ---------------------------------------------------------------

    @Test
    fun aFailedRouteEditGoesBackToTheListThenShowsTheMessage() {
        val id = openedBankedEntry()
        viewModel.discardAndClose()
        waitUntil { viewModel.uiState.value is GpxImportUiState.Idle }
        val bytesBefore = bankedFile(id).readBytes()
        blockTemp(bankedFile(id))
        val edited = route.copy(points = route.points + TrackPoint(45.02, 6.01, 1200.0, null))

        viewModel.applyEditedRoute(EditedRouteRequest(id, EditedRouteWrite("Boucle test", edited, emptyList())))
        waitUntil { viewModel.writeFailure.value != null && ExclusiveOperations.current.value == null }

        assertTrue("retour à la liste", viewModel.uiState.value is GpxImportUiState.Idle)
        assertTrue(bytesBefore.contentEquals(bankedFile(id).readBytes()))
        assertEquals("Boucle test", viewModel.bankedTraces.value.single().name)
    }

    // --- Enregistrement automatique de la session ----------------------------------------------

    @Test
    fun aFailedAutoSaveNeitherThrowsNorShowsAMessage() {
        val id = openedBankedEntry()
        val sessionFile = PlanificationGpxStore.resolve(application, PlanificationGpxStore.savedRelativePath())
        // Les enregistrements automatiques de l'ouverture finissent avant qu'on occupe le temporaire.
        waitUntil { sessionFile.exists() }
        Thread.sleep(300)
        shadowOf(Looper.getMainLooper()).idle()
        blockTemp(sessionFile)

        // Chaque geste enregistre la session : sans filet, cette écriture échouée lèverait dans
        // viewModelScope et ferait tomber l'app.
        viewModel.addBivouacPoint(1)
        viewModel.addBivouacPoint(2)
        viewModel.removeBivouacPoint(viewModel.bivouacPoints.value.first().id)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(2), viewModel.bivouacPoints.value.map { it.trackPointIndex })
        assertTrue(viewModel.dirty.value)
        assertEquals(id, viewModel.currentBankedId.value)
        assertNull("aucun dialogue pour l'enregistrement automatique", viewModel.writeFailure.value)
        assertFalse(viewModel.uiState.value is GpxImportUiState.Error)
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
