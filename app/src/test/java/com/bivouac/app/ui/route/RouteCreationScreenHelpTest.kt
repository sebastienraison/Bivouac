package com.bivouac.app.ui.route

import android.app.Application
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.prefs.SettingsPreferences
import com.bivouac.app.route.FakeRoutingEngine
import com.bivouac.app.route.ProposalLevel
import com.bivouac.app.route.Pts
import com.bivouac.app.route.RouteCreationViewModel
import com.bivouac.app.route.ways
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * RIC-258 (lot R2b) : l'aide s'ouvre d'elle-même à la première apparition d'étiquettes (une fois par création, jamais
 * après « Ne plus afficher »), toujours depuis Détails ; la ligne d'aide des étiquettes suit les étiquettes, boucle
 * fermée comprise ; « Aucun » n'en montre aucune. Écran complet, faux service de routage.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr-w411dp-h1000dp")
class RouteCreationScreenHelpTest {

    @get:Rule
    val rule = createComposeRule()

    private val application: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun reset() {
        SettingsPreferences.resetCache()
    }

    @After
    fun tearDown() {
        SettingsPreferences.resetCache()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition() && System.currentTimeMillis() < deadline) {
            idle()
            Thread.sleep(20)
        }
        assertTrue("$what n'est pas arrivé", condition())
    }

    /** Classique 1 000 m, Plus court 880 m (12 % de moins : proposé à Normal), les autres sans bénéfice. */
    private fun settle(engine: FakeRoutingEngine) {
        var rounds = 0
        while (engine.pending().isNotEmpty() && rounds++ < 50) {
            engine.pending().forEach { call -> call.succeed(ways = if (call.variant == RouteVariant.SHORTEST) ways(880.0) else ways(1000.0)) }
            idle()
        }
    }

    private fun newViewModel(engine: FakeRoutingEngine, handle: SavedStateHandle = SavedStateHandle()) =
        RouteCreationViewModel(application, handle, engine)

    private fun withTwoPoints(vm: RouteCreationViewModel, engine: FakeRoutingEngine) {
        vm.addPoint(Pts.A)
        vm.addPoint(Pts.B)
        idle()
        settle(engine)
    }

    private fun show(vm: RouteCreationViewModel) = rule.setContent {
        MaterialTheme { RouteCreationScreen(onClose = {}, onRouteDone = {}, onRouteEdited = {}, onSectionSelected = {}, viewModel = vm) }
    }

    private val helpTitle = "Choisir un itinéraire"
    private val variantsHint = "Toucher une étiquette"

    @Test
    fun theHelpOpensByItselfAtTheFirstLabelsAndOnlyOncePerCreation() {
        val engine = FakeRoutingEngine()
        val vm = newViewModel(engine)
        show(vm)
        rule.waitForIdle()
        rule.onNodeWithText(helpTitle).assertDoesNotExist()
        withTwoPoints(vm, engine)
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount(helpTitle) == 1 }
        rule.onNodeWithText(helpTitle).assertIsDisplayed()

        rule.onNodeWithText("OK").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(helpTitle).assertDoesNotExist()

        // D'autres étiquettes arrivent dans la même création : l'aide ne se rouvre pas.
        vm.addPoint(Pts.C)
        idle()
        settle(engine)
        rule.waitForIdle()
        rule.onNodeWithText(helpTitle).assertDoesNotExist()
    }

    @Test
    fun anotherCreationOpensItAgainUntilDontShowAgainIsTouched() {
        val engine = FakeRoutingEngine()
        val vm = newViewModel(engine)
        show(vm)
        withTwoPoints(vm, engine)
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount(helpTitle) == 1 }
        rule.onNodeWithText("Ne plus afficher").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(helpTitle).assertDoesNotExist()
        await("le choix retenu") { vm.helpHidden.value }

        val engine2 = FakeRoutingEngine()
        val vm2 = newViewModel(engine2)
        await("le choix lu") { vm2.helpHidden.value }
        withTwoPoints(vm2, engine2)
        rule.runOnUiThread { }
        assertEquals("jamais après « Ne plus afficher »", false, vm2.claimAutoHelp(labelsShown = true))
    }

    @Test
    fun theDetailsLineAlwaysOpensTheHelpEvenAfterDontShowAgain() {
        runBlocking { SettingsPreferences(application).setRouteHelpHidden(true) }
        val engine = FakeRoutingEngine()
        val vm = newViewModel(engine)
        await("le choix lu") { vm.helpHidden.value }
        show(vm)
        withTwoPoints(vm, engine)
        rule.waitForIdle()
        rule.onNodeWithText(helpTitle).assertDoesNotExist()
        rule.onNodeWithText("Détails").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Aide : choisir un itinéraire").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(helpTitle).assertIsDisplayed()
        rule.onNodeWithText("Les itinéraires alternatifs sont désactivés", substring = true).assertDoesNotExist()
    }

    @Test
    fun withNoneThereIsNoLabelNoHintAndNoAutomaticHelpButTheHelpOpensWithItsLeadLine() {
        runBlocking { SettingsPreferences(application).setRouteProposalLevel(ProposalLevel.NONE) }
        val engine = FakeRoutingEngine()
        val vm = newViewModel(engine)
        await("le réglage") { vm.state.value.proposalLevel == ProposalLevel.NONE }
        show(vm)
        withTwoPoints(vm, engine)
        rule.waitForIdle()
        rule.onNodeWithText(helpTitle).assertDoesNotExist()
        rule.onNodeWithText(variantsHint, substring = true).assertDoesNotExist()
        assertEquals("les quatre itinéraires restent calculés : la fenêtre du tronçon les liste", 4, vm.legOthers(0)!!.let { it.others.size + 1 })

        rule.onNodeWithText("Détails").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Aide : choisir un itinéraire").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Les itinéraires alternatifs sont désactivés dans les Réglages", substring = true).assertIsDisplayed()
    }

    @Test
    fun theLabelsHintAppearsWithTheLabelsEvenOnAClosedLoop() {
        val engine = FakeRoutingEngine()
        val vm = newViewModel(engine)
        show(vm)
        withTwoPoints(vm, engine)
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount(helpTitle) == 1 }
        rule.onNodeWithText("OK").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(variantsHint, substring = true).assertIsDisplayed()

        vm.addPoint(Pts.C)
        idle()
        settle(engine)
        assertTrue(vm.closeLoop())
        idle()
        settle(engine)
        rule.waitForIdle()
        assertTrue("boucle fermée", vm.state.value.draft.isLoop)
        rule.onNodeWithText(variantsHint, substring = true).assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}
