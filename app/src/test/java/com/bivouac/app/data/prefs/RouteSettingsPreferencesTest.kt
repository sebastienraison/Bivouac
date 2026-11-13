package com.bivouac.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.route.MarkedLevel
import com.bivouac.app.route.ProposalLevel
import com.bivouac.app.route.RouteVariantDefaults
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-258 (lot R2) : les deux réglages de la création de parcours : défauts (ceux de
 * [RouteVariantDefaults]), persistance, valeur illisible, et présence dans le fichier que la
 * sauvegarde emporte.
 */
@RunWith(RobolectricTestRunner::class)
class RouteSettingsPreferencesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun reset() {
        SettingsPreferences.resetCache()
    }

    @After
    fun tearDown() {
        SettingsPreferences.resetCache()
    }

    @Test
    fun theDefaultsAreStrongForTheMarkedLevelAndNormalForTheProposals() = runBlocking {
        val prefs = SettingsPreferences(context)
        assertEquals(MarkedLevel.HIGH, prefs.routeMarkedLevel.first())
        assertEquals(RouteVariantDefaults.MARKED_LEVEL, prefs.routeMarkedLevel.first())
        assertEquals(ProposalLevel.NORMAL, prefs.routeProposalLevel.first())
        assertEquals(RouteVariantDefaults.PROPOSAL_LEVEL, prefs.routeProposalLevel.first())
        assertEquals(listOf(20, 10, 5), ProposalLevel.entries.map { it.thresholdPercent })
        assertEquals(listOf("0.60", "1.0", "2.0"), MarkedLevel.entries.map { it.text })
    }

    @Test
    fun bothSettingsArePersistedAndReadBackByAFreshInstance() = runBlocking {
        val prefs = SettingsPreferences(context)
        prefs.setRouteMarkedLevel(MarkedLevel.LOW)
        prefs.setRouteProposalLevel(ProposalLevel.MANY)
        assertEquals(MarkedLevel.LOW, prefs.routeMarkedLevel.first())
        assertEquals(ProposalLevel.MANY, prefs.routeProposalLevel.first())

        val fresh = SettingsPreferences(context)
        assertEquals(MarkedLevel.LOW, fresh.routeMarkedLevel.first())
        assertEquals(ProposalLevel.MANY, fresh.routeProposalLevel.first())

        prefs.setRouteMarkedLevel(MarkedLevel.MEDIUM)
        prefs.setRouteProposalLevel(ProposalLevel.FEW)
        assertEquals(MarkedLevel.MEDIUM, fresh.routeMarkedLevel.first())
        assertEquals(ProposalLevel.FEW, fresh.routeProposalLevel.first())
    }

    @Test
    fun theTwoSettingsLiveInTheFileTheBackupAlreadyCarries() = runBlocking {
        val prefs = SettingsPreferences(context)
        prefs.setRouteMarkedLevel(MarkedLevel.LOW)
        prefs.setRouteProposalLevel(ProposalLevel.FEW)
        val file: File = context.preferencesDataStoreFile(SETTINGS_DATASTORE_NAME)
        assertTrue(file.exists())
        val text = String(file.readBytes(), Charsets.ISO_8859_1)
        assertTrue(text.contains("route_marked_level"))
        assertTrue(text.contains("route_proposal_level"))
        // Le fichier est celui que BackupManager emporte (PREFS_FILE_NAMES) : rien à y ajouter.
        val backupSource = File("src/main/java/com/bivouac/app/data/backup/BackupManager.kt").readText()
        assertTrue(backupSource.contains("\$SETTINGS_DATASTORE_NAME.preferences_pb"))
    }
}
