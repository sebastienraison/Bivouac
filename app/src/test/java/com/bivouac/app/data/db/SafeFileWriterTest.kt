package com.bivouac.app.data.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.model.BivouacPoint
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.gpx.TrackStats
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-23 (lot D2) : écriture sûre des fichiers de la banque et de la session de Planification
 * (temporaire du même dossier puis renommage). L'ancien fichier reste entier si l'écriture échoue,
 * et la ligne Room n'est écrite qu'après le renommage réussi.
 *
 * L'échec est réel : un dossier non vide occupe la place du temporaire, son ouverture en écriture
 * échoue donc pour de bon (EISDIR), sans rien simuler.
 */
@RunWith(RobolectricTestRunner::class)
class SafeFileWriterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir get() = PlanificationGpxStore.dir(context)
    private val track = HikeTrack(
        name = "Ancienne",
        points = listOf(TrackPoint(45.0, 6.0, 1000.0, null), TrackPoint(45.01, 6.01, 1100.0, null)),
    )
    private val newTrack = HikeTrack(
        name = "Nouvelle",
        points = listOf(TrackPoint(45.0, 6.0, 1000.0, null), TrackPoint(45.02, 6.02, 1200.0, null), TrackPoint(45.03, 6.03, 1250.0, null)),
    )
    private val stats = TrackStats(1000.0, 100.0, 0.0, 30, true)

    @Before
    fun setUp() {
        BivouacDatabase.closeAndReset()
        context.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        dir.deleteRecursively()
    }

    @After
    fun tearDown() {
        BivouacDatabase.closeAndReset()
        context.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        dir.deleteRecursively()
    }

    /** Occupe la place du temporaire de [target] par un dossier non vide : l'écriture y échouera. */
    private fun blockTemp(target: File) {
        val temp = SafeFileWriter.tempFor(target)
        assertTrue(temp.mkdirs())
        File(temp, "occupant").writeText("x")
    }

    private fun filesIn(directory: File) = directory.listFiles().orEmpty().map { it.name }.sorted()

    // --- La fonction ---------------------------------------------------------------------------

    @Test
    fun aSuccessfulWriteReplacesTheContentAndLeavesNoTemporary() {
        dir.mkdirs()
        val target = File(dir, "a.gpx").apply { writeText("ancien") }

        SafeFileWriter.writeText(target, "nouveau é")

        assertEquals("nouveau é", target.readText(Charsets.UTF_8))
        assertEquals(listOf("a.gpx"), filesIn(dir))
    }

    @Test
    fun aFailureWhileWritingKeepsTheOldFileByteForByteAndRemovesTheTemporary() {
        dir.mkdirs()
        val target = File(dir, "a.gpx")
        val original = byteArrayOf(0, 1, 2, -3, 127, -128)
        target.writeBytes(original)

        try {
            SafeFileWriter.write(target) { out ->
                out.write("début d'un nouveau contenu".toByteArray())
                throw IOException("ENOSPC (No space left on device)")
            }
            fail("l'exception doit remonter")
        } catch (e: IOException) {
            assertEquals("ENOSPC (No space left on device)", e.message)
        }

        assertArrayEquals(original, target.readBytes())
        assertEquals("le temporaire est supprimé", listOf("a.gpx"), filesIn(dir))
    }

    @Test
    fun aFailureOnAFirstWriteLeavesNothingBehind() {
        dir.mkdirs()
        val target = File(dir, "neuf.gpx")

        try {
            SafeFileWriter.write(target) { throw IOException("boom") }
            fail("l'exception doit remonter")
        } catch (_: IOException) {
        }

        assertEquals(emptyList<String>(), filesIn(dir))
    }

    @Test
    fun aTemporaryIsRecognisedByItsSuffixOnly() {
        assertTrue(SafeFileWriter.isTemporary(SafeFileWriter.tempFor(File("/x/banked-1.gpx"))))
        assertFalse(SafeFileWriter.isTemporary(File("/x/banked-1.gpx")))
    }

    // --- Banque : save -------------------------------------------------------------------------

    @Test
    fun aBankSaveWritesTheFileAndNoTemporaryRemains() = runBlocking {
        val repository = BankedTrackRepository(context)

        val id = repository.save(null, "Ancienne", track, emptyList(), stats)

        val file = PlanificationGpxStore.resolve(context, PlanificationGpxStore.bankedRelativePath(id))
        assertTrue(file.readText().contains("Ancienne"))
        assertEquals(listOf(file.name), filesIn(dir))
        assertEquals("Ancienne", repository.name(id))
    }

    @Test
    fun aFailedBankOverwriteKeepsTheOldFileAndTheOldRow() = runBlocking {
        val repository = BankedTrackRepository(context)
        val id = repository.save(null, "Ancienne", track, listOf(BivouacPoint("b", 1)), stats)
        val file = PlanificationGpxStore.resolve(context, PlanificationGpxStore.bankedRelativePath(id))
        val bytesBefore = file.readBytes()
        val rowBefore = repository.list().single()
        blockTemp(file)

        try {
            repository.save(id, "Nouvelle", newTrack, emptyList(), TrackStats(9999.0, 1.0, 1.0, 5, true))
            fail("l'écriture doit échouer")
        } catch (_: IOException) {
        }

        assertArrayEquals(bytesBefore, file.readBytes())
        assertEquals("ligne Room inchangée", rowBefore, repository.list().single())
    }

    // --- Banque : rename -----------------------------------------------------------------------

    @Test
    fun aBankRenameWritesTheNewNameAndNoTemporaryRemains() = runBlocking {
        val repository = BankedTrackRepository(context)
        val id = repository.save(null, "Ancienne", track, emptyList(), stats)

        repository.rename(id, "Renommée")

        val file = PlanificationGpxStore.resolve(context, PlanificationGpxStore.bankedRelativePath(id))
        assertTrue(file.readText().contains("Renommée"))
        assertEquals(listOf(file.name), filesIn(dir))
        assertEquals("Renommée", repository.name(id))
    }

    @Test
    fun aFailedBankRenameKeepsTheOldFileAndTheOldRow() = runBlocking {
        val repository = BankedTrackRepository(context)
        val id = repository.save(null, "Ancienne", track, emptyList(), stats)
        val file = PlanificationGpxStore.resolve(context, PlanificationGpxStore.bankedRelativePath(id))
        val bytesBefore = file.readBytes()
        val rowBefore = repository.list().single()
        blockTemp(file)

        try {
            repository.rename(id, "Renommée")
            fail("l'écriture doit échouer")
        } catch (_: IOException) {
        }

        assertArrayEquals(bytesBefore, file.readBytes())
        assertEquals(rowBefore, repository.list().single())
        assertEquals("Ancienne", repository.name(id))
    }

    @Test
    fun deletingABankEntryAlsoRemovesItsOrphanTemporary() = runBlocking {
        val repository = BankedTrackRepository(context)
        val id = repository.save(null, "Ancienne", track, emptyList(), stats)
        val file = PlanificationGpxStore.resolve(context, PlanificationGpxStore.bankedRelativePath(id))
        SafeFileWriter.tempFor(file).writeText("orphelin d'une mort de processus")

        repository.delete(id)

        assertEquals(emptyList<String>(), filesIn(dir))
    }

    // --- Session de Planification --------------------------------------------------------------

    @Test
    fun aSessionSaveWritesTheFileAndNoTemporaryRemains() = runBlocking {
        val repository = SavedTrackRepository(context)

        repository.save(track, emptyList(), bankedId = null)
        repository.save(newTrack, emptyList(), bankedId = "x")

        assertEquals(listOf("saved.gpx"), filesIn(dir))
        assertEquals("Nouvelle", repository.loadLast()?.track?.name)
    }

    @Test
    fun aFailedSessionSaveKeepsTheOldFileAndTheOldRow() = runBlocking {
        val repository = SavedTrackRepository(context)
        repository.save(track, listOf(BivouacPoint("b", 1)), bankedId = "banked-1")
        val file = PlanificationGpxStore.resolve(context, PlanificationGpxStore.savedRelativePath())
        val bytesBefore = file.readBytes()
        blockTemp(file)

        try {
            repository.save(newTrack, emptyList(), bankedId = null)
            fail("l'écriture doit échouer")
        } catch (_: IOException) {
        }

        assertArrayEquals(bytesBefore, file.readBytes())
        val restored = repository.loadLast()!!
        assertEquals("Ancienne", restored.track.name)
        assertEquals("banked-1", restored.bankedId)
        assertEquals(listOf(1), restored.bivouacPoints.map { it.trackPointIndex })
    }

    @Test
    fun clearingTheSessionAlsoRemovesItsOrphanTemporary() = runBlocking {
        val repository = SavedTrackRepository(context)
        repository.save(track, emptyList(), bankedId = null)
        val file = PlanificationGpxStore.resolve(context, PlanificationGpxStore.savedRelativePath())
        SafeFileWriter.tempFor(file).writeText("orphelin")

        repository.clear()

        assertEquals(emptyList<String>(), filesIn(dir))
    }
}
