package com.bivouac.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.route.MarkedLevel
import com.bivouac.app.route.ProposalLevel
import com.bivouac.app.route.RouteVariantDefaults
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-258 (lot R2) : les réglages de la création de parcours : défauts (ceux de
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
        assertEquals("Aucun, Peu, Normalement, Beaucoup", listOf(ProposalLevel.NONE, ProposalLevel.FEW, ProposalLevel.NORMAL, ProposalLevel.MANY), ProposalLevel.entries)
        assertEquals(listOf(10, 5), listOf(ProposalLevel.NORMAL, ProposalLevel.MANY).map { it.thresholdPercent })
        assertEquals(listOf(false, true, true, true), ProposalLevel.entries.map { it.showsLabels })
        assertEquals(RouteVariant.CLASSIC, prefs.routeDefaultVariant.first())
        assertEquals(RouteVariantDefaults.DEFAULT_VARIANT, prefs.routeDefaultVariant.first())
        assertFalse("« Ne plus afficher » jamais touché", prefs.routeHelpHidden.first())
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
    fun theDefaultVariantAndTheHelpChoiceArePersistedAndNoneIsKept() = runBlocking {
        val prefs = SettingsPreferences(context)
        prefs.setRouteDefaultVariant(RouteVariant.SHORTEST)
        prefs.setRouteHelpHidden(true)
        prefs.setRouteProposalLevel(ProposalLevel.NONE)
        val fresh = SettingsPreferences(context)
        assertEquals(RouteVariant.SHORTEST, fresh.routeDefaultVariant.first())
        assertTrue(fresh.routeHelpHidden.first())
        assertEquals(ProposalLevel.NONE, fresh.routeProposalLevel.first())
    }

    @Test
    fun anUnreadableValueFallsBackToTheDefault() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val writer = PreferenceDataStoreFactory.create(scope = scope, produceFile = { context.preferencesDataStoreFile(SETTINGS_DATASTORE_NAME) })
        writer.edit {
            it[stringPreferencesKey("route_default_variant")] = "D_UNE_VERSION_FUTURE"
            it[stringPreferencesKey("route_proposal_level")] = "D_UNE_VERSION_FUTURE"
        }
        scope.coroutineContext[Job]!!.also { scope.cancel() }.join()

        val prefs = SettingsPreferences(context)
        assertEquals(RouteVariant.CLASSIC, prefs.routeDefaultVariant.first())
        assertEquals(ProposalLevel.NORMAL, prefs.routeProposalLevel.first())
    }

    @Test
    fun theTwoSettingsLiveInTheFileTheBackupAlreadyCarries() = runBlocking {
        val prefs = SettingsPreferences(context)
        prefs.setRouteMarkedLevel(MarkedLevel.LOW)
        prefs.setRouteProposalLevel(ProposalLevel.FEW)
        prefs.setRouteDefaultVariant(RouteVariant.MARKED)
        prefs.setRouteHelpHidden(true)
        val file: File = context.preferencesDataStoreFile(SETTINGS_DATASTORE_NAME)
        assertTrue(file.exists())
        val text = String(file.readBytes(), Charsets.ISO_8859_1)
        assertTrue(text.contains("route_marked_level"))
        assertTrue(text.contains("route_proposal_level"))
        assertTrue(text.contains("route_default_variant"))
        assertTrue(text.contains("route_help_hidden"))
        // Le fichier est celui que BackupManager emporte (PREFS_FILE_NAMES) : rien à y ajouter.
        val backupSource = File("src/main/java/com/bivouac/app/data/backup/BackupManager.kt").readText()
        assertTrue(backupSource.contains("\$SETTINGS_DATASTORE_NAME.preferences_pb"))
    }
}
