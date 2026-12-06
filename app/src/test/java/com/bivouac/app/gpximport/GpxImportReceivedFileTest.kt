package com.bivouac.app.gpximport

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.db.BivouacDatabase
import com.bivouac.app.data.db.PlanificationGpxStore
import com.bivouac.app.data.gpx.GpxWriter
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.operations.ExclusiveOperation
import com.bivouac.app.data.operations.ExclusiveOperations
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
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
 * RIC-270 (suite) : un fichier GPX reçu d'une autre app alors qu'une trace est ouverte en
 * Planification n'est plus ignoré : il suit le chemin de la duplication d'une sortie du Journal
 * (confirmation de fermeture si besoin, puis import), ou, si la décision est « Ne pas ouvrir », il
 * est oublié.
 */
@RunWith(RobolectricTestRunner::class)
class GpxImportReceivedFileTest {

    private val application: Application = ApplicationProvider.getApplicationContext()
    private lateinit var viewModel: GpxImportViewModel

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
    fun receivedFileWithNothingOpenIsImportedDirectly() {
        viewModel.openReceivedFile(application.contentResolver, registerGpx("recu"))
        idle()

        assertEquals("Trace test recu", loadedName())
        assertNull(viewModel.closeConfirmationReason.value)
        assertFalse(viewModel.hasPendingReceivedFile.value)
    }

    @Test
    fun receivedFileReplacesACleanBankedTrackWithoutAsking() {
        openBankedTrack("ouverte")

        viewModel.openReceivedFile(application.contentResolver, registerGpx("recu"))
        idle()

        assertEquals("Trace test recu", loadedName())
        assertNull("rien à enregistrer : pas de dialogue", viewModel.closeConfirmationReason.value)
        assertFalse(viewModel.hasPendingReceivedFile.value)
    }

    @Test
    fun receivedFileOverADirtyTrackAsksThenOpensAfterSave() {
        openBankedTrack("ouverte")
        viewModel.addBivouacPoint(1)
        assertTrue(viewModel.dirty.value)

        viewModel.openReceivedFile(application.contentResolver, registerGpx("recu"))

        assertEquals(CloseConfirmationReason.DIRTY, viewModel.closeConfirmationReason.value)
        assertTrue(viewModel.hasPendingReceivedFile.value)
        assertNull("ce n'est pas une duplication", viewModel.pendingDuplicateName.value)
        assertEquals("la trace en cours reste à l'écran tant qu'on n'a pas décidé", "Trace test ouverte", loadedName())

        viewModel.saveAndClose()
        waitUntil { (viewModel.uiState.value as? GpxImportUiState.Loaded)?.track?.name == "Trace test recu" }
        idle()

        assertEquals("Trace test recu", loadedName())
        assertFalse(viewModel.hasPendingReceivedFile.value)
        assertEquals(
            "la trace en cours a bien été enregistrée avant d'être fermée",
            1,
            viewModel.bankedTraces.value.size,
        )
    }

    @Test
    fun receivedFileOverADirtyTrackOpensAfterDiscard() {
        openBankedTrack("ouverte")
        viewModel.addBivouacPoint(1)

        viewModel.openReceivedFile(application.contentResolver, registerGpx("recu"))
        viewModel.discardAndClose()
        idle()

        assertEquals("Trace test recu", loadedName())
        assertNull(viewModel.closeConfirmationReason.value)
        assertFalse(viewModel.hasPendingReceivedFile.value)
    }

    @Test
    fun receivedFileOverANeverSavedTrackAsksWithTheNeverSavedReason() {
        openTrackNeverSaved("ouverte")

        viewModel.openReceivedFile(application.contentResolver, registerGpx("recu"))

        assertEquals(CloseConfirmationReason.NEVER_SAVED, viewModel.closeConfirmationReason.value)
        assertTrue(viewModel.hasPendingReceivedFile.value)

        viewModel.discardAndClose()
        idle()

        assertEquals("Trace test recu", loadedName())
    }

    /** « Ne pas ouvrir le fichier » (ou fermeture du dialogue) : rien ne change, le fichier est oublié. */
    @Test
    fun decliningLeavesTheOpenTrackAndForgetsTheFile() {
        openTrackNeverSaved("ouverte")
        viewModel.openReceivedFile(application.contentResolver, registerGpx("recu"))

        viewModel.dismissCloseConfirmation()
        idle()

        assertNull(viewModel.closeConfirmationReason.value)
        assertFalse(viewModel.hasPendingReceivedFile.value)
        assertEquals("Trace test ouverte", loadedName())

        // Une fermeture manuelle ultérieure ne rejoue pas le fichier oublié.
        viewModel.requestClose()
        viewModel.discardAndClose()
        idle()
        assertTrue(viewModel.uiState.value is GpxImportUiState.Idle)
    }

    @Test
    fun cancellingTheNameDialogOfSaveThenOpenForgetsTheFile() {
        // Trace sans nom : « Enregistrer puis ouvrir » passe par le dialogue de nom.
        viewModel.importGpx(application.contentResolver, registerGpx("anonyme", name = ""))
        idle()
        viewModel.openReceivedFile(application.contentResolver, registerGpx("recu"))
        viewModel.saveAndClose()
        assertEquals(NameDialogPurpose.SAVE_THEN_CLOSE, viewModel.nameDialogRequest.value?.purpose)

        viewModel.dismissNameDialog()

        assertFalse(viewModel.hasPendingReceivedFile.value)
    }

    @Test
    fun theSameFileReceivedTwiceIsHandledTwice() {
        val uri = registerGpx("recu")
        viewModel.openReceivedFile(application.contentResolver, uri)
        idle()
        assertEquals("Trace test recu", loadedName())
        viewModel.addBivouacPoint(1)

        viewModel.openReceivedFile(application.contentResolver, uri)

        assertEquals(
            "le second envoi du même fichier redemande, comme tout fichier reçu",
            CloseConfirmationReason.NEVER_SAVED,
            viewModel.closeConfirmationReason.value,
        )
        assertTrue(viewModel.hasPendingReceivedFile.value)
    }

    @Test
    fun receivedFileIsRefusedWithAMessageWhileALongOperationRuns() {
        openTrackNeverSaved("ouverte")
        assertTrue(ExclusiveOperations.tryStart(ExclusiveOperation.PLANIFICATION_IMPORT))

        viewModel.openReceivedFile(application.contentResolver, registerGpx("recu"))

        assertNotNull("un message dit pourquoi", viewModel.bankOpenError.value)
        assertEquals("rien ne change à l'écran", "Trace test ouverte", loadedName())
        assertNull(viewModel.closeConfirmationReason.value)
        assertFalse("rien n'est gardé pour plus tard", viewModel.hasPendingReceivedFile.value)
    }

    @Test
    fun receivedFileIsRefusedWithAMessageWhileACloseConfirmationIsOpen() {
        openTrackNeverSaved("ouverte")
        viewModel.requestClose()
        assertEquals(CloseConfirmationReason.NEVER_SAVED, viewModel.closeConfirmationReason.value)

        viewModel.openReceivedFile(application.contentResolver, registerGpx("recu"))

        assertNotNull(viewModel.bankOpenError.value)
        assertFalse(viewModel.hasPendingReceivedFile.value)
        assertEquals("Trace test ouverte", loadedName())
    }

    // --- Mise en place -------------------------------------------------------------------------

    private fun loadedName(): String? = (viewModel.uiState.value as GpxImportUiState.Loaded).track.name

    private fun openTrackNeverSaved(seed: String) {
        viewModel.importGpx(application.contentResolver, registerGpx(seed))
        idle()
        assertTrue(viewModel.uiState.value is GpxImportUiState.Loaded)
        assertNull(viewModel.currentBankedId.value)
    }

    private fun openBankedTrack(seed: String) {
        openTrackNeverSaved(seed)
        viewModel.requestSave()
        waitUntil { viewModel.currentBankedId.value != null }
        idle()
        assertFalse(viewModel.dirty.value)
    }

    private fun registerGpx(seed: String, name: String = "Trace test $seed"): Uri {
        val uri = Uri.parse("content://test/gpx-$seed")
        val points = listOf(
            TrackPoint(45.0, 6.0, 1000.0, Instant.parse("2026-06-12T08:00:00Z")),
            TrackPoint(45.01, 6.01, 1100.0, Instant.parse("2026-06-12T08:30:00Z")),
            TrackPoint(45.02, 6.02, 1200.0, Instant.parse("2026-06-12T09:00:00Z")),
        )
        val bytes = GpxWriter.write(points, name).toByteArray(StandardCharsets.UTF_8)
        shadowOf(application.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        return uri
    }

    private fun waitUntil(timeoutMillis: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(5)
        }
        fail("la condition n'a jamais été remplie")
    }

    // Même attente que GpxImportDuplicateConfirmationTest.
    private fun idle(timeoutMillis: Long = 10_000) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (viewModel.uiState.value !is GpxImportUiState.Loading &&
                ExclusiveOperations.current.value != ExclusiveOperation.PLANIFICATION_IMPORT
            ) {
                shadowOf(Looper.getMainLooper()).idle()
                return
            }
            Thread.sleep(5)
        }
        fail("l'opération ne s'est jamais terminée")
    }
}
