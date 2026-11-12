package com.bivouac.app.journal

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.db.BivouacDatabase
import com.bivouac.app.data.db.LoggedTrackGpxStore
import com.bivouac.app.data.db.LoggedTrackRepository
import com.bivouac.app.data.operations.ExclusiveOperations
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-265 : « Dupliquer vers la Planification » remet une trace sans heures (positions et altitudes
 * gardées, bivouacs inchangés), et la trace du Journal garde les siennes. Vraie base, vrais
 * fichiers (Robolectric), même infrastructure que JournalSeparateImportBivouacsTest.
 */
@RunWith(RobolectricTestRunner::class)
class JournalDuplicateWithoutTimesTest {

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

    @Test
    fun theDuplicateHasNoTimesAndKeepsPositionsAltitudesAndBivouacs() {
        // Un trek de deux fichiers (deux jours), le second repart 141 m plus loin le lendemain.
        viewModel.importTracks(
            listOf(
                registerGpx("jour1", start = Instant.parse("2026-06-02T07:00:00Z"), northStart = 0.0),
                registerGpx("jour2", start = Instant.parse("2026-06-03T07:00:00Z"), northStart = 14 * 30.0 + 141.0),
            ),
        )
        viewModel.chooseMultiDayImport()
        waitUntil { runBlocking { repository.list() }.size == 1 }
        val entry = runBlocking { repository.list() }.single()

        viewModel.openTrack(entry)
        waitUntil { viewModel.uiState.value is JournalUiState.Detail }
        val original = (viewModel.uiState.value as JournalUiState.Detail).track.points
        assertTrue("le fichier d'origine porte des heures", original.all { it.time != null })

        val request = viewModel.buildDuplicateForPlanification()
        assertNotNull(request)
        val duplicated = request!!.track.points

        assertEquals(original.size, duplicated.size)
        assertTrue("aucun point de la copie n'a d'heure", duplicated.all { it.time == null })
        assertEquals(original.map { it.latitude }, duplicated.map { it.latitude })
        assertEquals(original.map { it.longitude }, duplicated.map { it.longitude })
        assertEquals(original.map { it.elevationMeters }, duplicated.map { it.elevationMeters })
        // Un bivouac par nuit, au dernier point du premier jour (deux demi-journées de 15 points).
        assertEquals(listOf(14), request.bivouacPoints.map { it.trackPointIndex })
        // La trace du Journal n'est pas touchée.
        val after = (viewModel.uiState.value as JournalUiState.Detail).track.points
        assertTrue("la trace du Journal garde ses heures", after.all { it.time != null })
    }

    // --- Mise en place -------------------------------------------------------------------------

    /** Une journée de quinze points (30 m, 27 s) qui démarre à [northStart] mètres. */
    private fun registerGpx(seed: String, start: Instant, northStart: Double): Uri {
        val gpx = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\"><trk><name>Trace $seed</name><trkseg>\n")
            val degPerMeter = Math.toDegrees(1.0 / 6_371_000.0)
            var north = northStart
            var time = start
            var index = 0
            repeat(15) { i ->
                if (i > 0) {
                    north += 30.0
                    time = time.plusSeconds(27)
                }
                append("<trkpt lat=\"${45.0 + north * degPerMeter}\" lon=\"6.0\"><ele>${1000 + 2 * index}</ele><time>$time</time></trkpt>\n")
                index++
            }
            append("</trkseg></trk></gpx>")
        }
        val uri = Uri.parse("content://test/gpx-$seed")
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
