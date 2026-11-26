package com.bivouac.app.journal

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.db.BivouacDatabase
import com.bivouac.app.data.db.LoggedTrackGpxStore
import com.bivouac.app.data.db.LoggedTrackRepository
import com.bivouac.app.data.gpx.GpxWriter
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.operations.ExclusiveOperations
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
import kotlinx.coroutines.runBlocking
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
 * RIC-23 (lot D2) : un échec d'écriture demandée dans le Journal (renommer une sortie, étiquettes et
 * note d'une sortie) affiche le message commun, sans plantage, et l'état d'avant reste affiché.
 *
 * L'échec est réel : un déclencheur SQLite interrompt la mise à jour visée avec un message, comme
 * le ferait une base en erreur d'entrée-sortie.
 */
@RunWith(RobolectricTestRunner::class)
class JournalWriteFailureTest {

    private val application: Application = ApplicationProvider.getApplicationContext()
    private lateinit var repository: LoggedTrackRepository
    private lateinit var viewModel: JournalViewModel

    @Before
    fun setUp() {
        BivouacDatabase.closeAndReset()
        application.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        LoggedTrackGpxStore.dir(application).deleteRecursively()
        ExclusiveOperations.resetForTests()
        repository = LoggedTrackRepository(application)
        viewModel = JournalViewModel(application)
    }

    @After
    fun tearDown() {
        ExclusiveOperations.resetForTests()
        BivouacDatabase.closeAndReset()
        application.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        LoggedTrackGpxStore.dir(application).deleteRecursively()
    }

    private fun openedTrack(): String {
        viewModel.importTracks(listOf(registerGpx()))
        waitUntil { runBlocking { repository.list() }.size == 1 && viewModel.importProgress.value == null }
        waitUntil { viewModel.tracks.value.size == 1 }
        val id = viewModel.tracks.value.single().id
        viewModel.openTrackById(id)
        waitUntil { viewModel.uiState.value is JournalUiState.Detail }
        return id
    }

    private fun refuseUpdatesOf(column: String) {
        BivouacDatabase.getInstance(application).openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse_$column BEFORE UPDATE OF $column ON logged_track " +
                "BEGIN SELECT RAISE(ABORT, 'écriture refusée de test'); END",
        )
    }

    private fun displayedName() = (viewModel.uiState.value as JournalUiState.Detail).entry.name

    @Test
    fun aFailedRenameShowsTheMessageAndKeepsTheOldName() {
        openedTrack()
        val before = displayedName()
        refuseUpdatesOf("name")

        viewModel.renameCurrentTrack("Autre nom")
        waitUntil { viewModel.writeFailure.value != null }

        assertTrue(viewModel.writeFailure.value!!.detail!!.contains("écriture refusée de test"))
        assertEquals(before, displayedName())
        assertEquals(before, viewModel.tracks.value.single().name)
        viewModel.dismissWriteFailure()
        assertNull(viewModel.writeFailure.value)
    }

    @Test
    fun aSuccessfulRenameStillRenames() {
        openedTrack()

        viewModel.renameCurrentTrack("Autre nom")
        waitUntil { displayedName() == "Autre nom" }

        assertNull(viewModel.writeFailure.value)
    }

    @Test
    fun aFailedDetailsSaveShowsTheMessageKeepsTheEditOpenAndReleasesTheLock() {
        val id = openedTrack()
        refuseUpdatesOf("note")
        var finished = false

        viewModel.saveDetails(setOf("rando"), "Une note", onFinished = { finished = true })
        waitUntil { viewModel.writeFailure.value != null && ExclusiveOperations.current.value == null }

        assertNotNull(viewModel.writeFailure.value!!.detail)
        assertFalse("l'écran d'édition ne se ferme pas", finished)
        assertEquals("note inchangée", "", runBlocking { repository.list() }.single { it.id == id }.note)
        assertTrue("étiquettes d'avant", viewModel.currentTags.value.isEmpty())
        assertNull("aucun message de photo", viewModel.photoError.value)
        assertNull("le verrou est levé", ExclusiveOperations.current.value)
    }

    @Test
    fun aSuccessfulDetailsSaveStillFinishes() {
        openedTrack()
        var finished = false

        viewModel.saveDetails(setOf("rando"), "Une note", onFinished = { finished = true })
        waitUntil { finished }

        assertNull(viewModel.writeFailure.value)
        assertEquals(listOf("rando"), viewModel.currentTags.value)
    }

    private fun registerGpx(): Uri {
        val uri = Uri.parse("content://test/gpx-ecriture")
        val gpx = GpxWriter.write(
            listOf(
                TrackPoint(45.0, 6.0, 1000.0, Instant.parse("2026-06-12T08:00:00Z")),
                TrackPoint(45.01, 6.01, 1100.0, Instant.parse("2026-06-12T08:30:00Z")),
            ),
            "Trace test",
        )
        val bytes = gpx.toByteArray(StandardCharsets.UTF_8)
        shadowOf(application.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        return uri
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
