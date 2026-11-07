package com.bivouac.app.data.db

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.BivouacPoint
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.gpximport.GpxImportUiState
import com.bivouac.app.gpximport.GpxImportViewModel
import com.bivouac.app.gpximport.planificationTotalStats
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-23 (lot C) : toutes les écritures d'une trace entière conservent ses points d'appui
 * (banque : enregistrement, renommage, duplication ; trace ouverte), et la banque dit si une entrée
 * en porte. Coordonnées génériques, inventées.
 */
@RunWith(RobolectricTestRunner::class)
class RouteAnchorPersistenceTest {

    private val application: Application = ApplicationProvider.getApplicationContext()
    private val bank = BankedTrackRepository(application)
    private val saved = SavedTrackRepository(application)

    private val points = listOf(
        TrackPoint(45.0001, 6.0001, 1000.0, null),
        TrackPoint(45.005, 6.0, 1050.0, null),
        TrackPoint(45.0101, 6.0002, 1100.0, null),
        TrackPoint(45.0002, 6.0001, 1000.0, null),
    )
    private val anchors = listOf(
        RouteAnchor(0, 45.0, 6.0, AnchorNext.TRAIL),
        RouteAnchor(2, 45.01, 6.0, AnchorNext.STRAIGHT),
        RouteAnchor(3, 45.0, 6.0, null),
    )
    private val track = HikeTrack("Parcours test", points, anchors)
    private val bivouacs = listOf(BivouacPoint("b1", 2))
    private val stats = planificationTotalStats(points, bivouacs, SpeedCalibration.DEFAULT)

    @Before
    fun setUp() = reset()

    @After
    fun tearDown() = reset()

    private fun reset() {
        BivouacDatabase.closeAndReset()
        application.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        PlanificationGpxStore.dir(application).deleteRecursively()
    }

    @Test
    fun saveOpenAndRenameKeepTheAnchors() = runBlocking {
        val id = bank.save(null, "Parcours test", track, bivouacs, stats)
        assertEquals(anchors, bank.open(id)!!.first.anchors)

        bank.rename(id, "Nouveau nom")
        val (renamed, renamedBivouacs) = bank.open(id)!!
        assertEquals("Nouveau nom", renamed.name)
        assertEquals(anchors, renamed.anchors)
        assertEquals(points, renamed.points)
        assertEquals(listOf(2), renamedBivouacs.map { it.trackPointIndex })
    }

    @Test
    fun overwritingAnEntryWithSaveIdReplacesTrackBivouacsAndStats() = runBlocking {
        val id = bank.save(null, "Parcours test", track, bivouacs, stats)
        val newPoints = points.take(3)
        val newTrack = HikeTrack(
            "Parcours test",
            newPoints,
            listOf(RouteAnchor(0, 45.0, 6.0, AnchorNext.TRAIL), RouteAnchor(2, 45.01, 6.0, null)),
        )
        val newBivouacs = listOf(BivouacPoint("b2", 1))
        val newStats = planificationTotalStats(newPoints, newBivouacs, SpeedCalibration.DEFAULT)
        assertEquals(id, bank.save(id, "Parcours test", newTrack, newBivouacs, newStats))

        val entries = bank.list()
        assertEquals("même entrée, pas une nouvelle", listOf(id), entries.map { it.id })
        assertEquals("1", entries.single().bivouacTrackPointIndices)
        assertEquals(newStats.distanceMeters, entries.single().distanceMeters, 0.0)
        assertNotEquals(stats.distanceMeters, entries.single().distanceMeters, 0.0)
        assertEquals(newTrack, bank.open(id)!!.first)
    }

    @Test
    fun theOpenTrackKeepsItsAnchors() = runBlocking {
        saved.save(track, bivouacs, bankedId = "banked-1")
        val restored = saved.loadLast()!!
        assertEquals(anchors, restored.track.anchors)
        assertEquals(track, restored.track)
    }

    @Test
    fun hasRouteAnchorsReadsTheFile() = runBlocking {
        val created = bank.save(null, "Créé", track, emptyList(), stats)
        val imported = bank.save(null, "Importé", HikeTrack("Importé", points), emptyList(), stats)
        val broken = bank.save(null, "Abîmé", track, emptyList(), stats)
        PlanificationGpxStore.resolve(application, PlanificationGpxStore.bankedRelativePath(broken)).writeText("pas du GPX")

        assertTrue(bank.hasRouteAnchors(created))
        assertFalse(bank.hasRouteAnchors(imported))
        assertFalse("fichier illisible", bank.hasRouteAnchors(broken))
        assertFalse("entrée absente", bank.hasRouteAnchors("inconnue"))
    }

    @Test
    fun duplicatingFromThePlanificationKeepsTheAnchors() = runBlocking {
        val id = bank.save(null, "Parcours test", track, bivouacs, stats)
        val viewModel = GpxImportViewModel(application)
        viewModel.openFromBank(id)
        idleUntil { viewModel.uiState.value is GpxImportUiState.Loaded }

        viewModel.requestDuplicate()
        viewModel.confirmNameDialog("Copie")
        idleUntil { viewModel.currentBankedId.value.let { it != null && it != id } }

        val copyId = viewModel.currentBankedId.value!!
        val (copy, copyBivouacs) = bank.open(copyId)!!
        assertEquals("Copie", copy.name)
        assertEquals(anchors, copy.anchors)
        assertEquals(listOf(2), copyBivouacs.map { it.trackPointIndex })
        assertEquals("l'original est intact", anchors, bank.open(id)!!.first.anchors)
        assertNull(viewModel.bankOpenError.value)
    }

    private fun idleUntil(timeoutMillis: Long = 10_000, condition: () -> Boolean) {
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
