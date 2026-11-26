package com.bivouac.app.ui.route

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.LegMode
import com.bivouac.app.route.LegOthers
import com.bivouac.app.route.OtherAssessment
import com.bivouac.app.route.OtherRouteView
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** RIC-258 (lot R2) : la fenêtre d'un tronçon liste les quatre itinéraires (écran 5 de la maquette). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr-w411dp-h1000dp")
class LegMenuDialogTest {

    @get:Rule
    val rule = createComposeRule()

    private val stats = TrackStats(3000.0, 425.0, 23.0, 90)

    /** La ligne (bouton radio) d'un itinéraire : un nœud sélectionnable dont le texte fusionné porte son nom. */
    private fun row(name: String) = androidx.compose.ui.test.isSelectable() and hasText(name)

    /** Deux points distants d'environ 2,2 km : de quoi des statistiques lisibles (la distance vient des points). */
    private fun track(lonOffset: Double) = listOf(
        TrackPoint(45.0, 6.0, 1000.0, null),
        TrackPoint(45.01, 6.0 + lonOffset, 1100.0, null),
        TrackPoint(45.02, 6.0, 1050.0, null),
    )

    private fun assessment(
        variant: RouteVariant,
        sac: Int? = null,
        road: Double = 0.0,
        marked: Double = 0.0,
        same: Boolean = false,
        duplicateOf: RouteVariant? = null,
    ) = OtherAssessment(variant, track(0.001), true, same, duplicateOf, 100.0, 0.0, road, marked, sac)

    private fun show(
        variants: LegOthers?,
        mode: LegMode = LegMode.TRAILS,
        onRetain: (RouteVariant) -> Unit = {},
        onDismiss: () -> Unit = {},
        onChangeMode: (LegMode) -> Unit = {},
        onShown: () -> Unit = {},
    ) = rule.setContent {
        MaterialTheme {
            LegMenuDialog(
                legNumber = 1,
                mode = mode,
                stats = stats,
                elevation = null,
                onChangeMode = onChangeMode,
                onInsert = {},
                onDismiss = onDismiss,
                variants = variants,
                onRetain = onRetain,
                onShown = onShown,
            )
        }
    }

    private val full = LegOthers(
        RouteVariant.AVOID_ROADS,
        listOf(
            OtherRouteView.Ready(assessment(RouteVariant.CLASSIC, road = 900.0)),
            OtherRouteView.Ready(assessment(RouteVariant.MARKED, same = true)),
            OtherRouteView.Ready(assessment(RouteVariant.SHORTEST, sac = 4, road = 0.0)),
        ),
    )

    @Test
    fun theFourVariantsAreListedInOrderWithTheRetainedOneChecked() {
        show(full)
        rule.onNodeWithText("Tronçon 1").assertIsDisplayed()
        val names = listOf("Classique", "Préférer le balisé", "Éviter les routes", "Plus court")
        val tops = names.map { rule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top }
        assertEquals("dans l'ordre", tops.sorted(), tops)
        rule.onNodeWithText("Éviter les routes").assertIsDisplayed()
        // Le retenu est coché ; les autres non.
        rule.onNode(row("Éviter les routes")).assertIsSelected()
        rule.onNode(row("Classique")).assertIsNotSelected()
    }

    @Test
    fun aSameTrackVariantIsGreyedAndNamesTheOneItCopies() {
        show(full)
        rule.onNodeWithText("même tracé que « Éviter les routes »").assertIsDisplayed()
        rule.onNode(row("Préférer le balisé")).assertIsNotEnabled()
    }

    @Test
    fun aDuplicateOfAnotherVariantNamesThatOne() {
        show(
            LegOthers(
                RouteVariant.CLASSIC,
                listOf(
                    OtherRouteView.Ready(assessment(RouteVariant.MARKED)),
                    OtherRouteView.Ready(assessment(RouteVariant.AVOID_ROADS, duplicateOf = RouteVariant.MARKED)),
                    OtherRouteView.Unavailable(RouteVariant.SHORTEST),
                ),
            ),
        )
        rule.onNodeWithText("même tracé que « Préférer le balisé »").assertIsDisplayed()
    }

    @Test
    fun aComputingAndAnUnavailableVariantAreGreyedWithTheirOwnText() {
        show(
            LegOthers(
                RouteVariant.CLASSIC,
                listOf(
                    OtherRouteView.Computing(RouteVariant.MARKED),
                    OtherRouteView.Unavailable(RouteVariant.AVOID_ROADS),
                    OtherRouteView.NotRequested(RouteVariant.SHORTEST),
                ),
            ),
        )
        rule.onNodeWithText("Indisponible pour ce tronçon").assertIsDisplayed()
        assertEquals("en calcul, et pas encore demandé", 2, rule.onAllNodesWithText("Calcul en cours").fetchSemanticsNodes().size)
        rule.onNode(row("Préférer le balisé")).assertIsNotEnabled()
        rule.onNode(row("Éviter les routes")).assertIsNotEnabled()
    }

    @Test
    fun aReadyVariantShowsItsStatsItsGainAndItsCostAndADifficultOneTheAlertIcon() {
        show(full)
        // « Classique » (retenu : Éviter les routes) : son gain d'effort (le D+ de la fixture, bien moindre que celui
        // du retenu), puis « mais » et la route en plus : les deux joints par une virgule (lot R2b).
        rule.onNode(hasText("km · D+", substring = true) and hasText("m de D+ en moins, mais 0,9 km de route en plus", substring = true)).assertIsDisplayed()
        // « Plus court » : cote 4, l'alerte après le nom et l'inconvénient « mais par un sentier difficile (T4) ».
        rule.onNode(hasText("mais par un sentier difficile (T4)", substring = true)).assertIsDisplayed()
        rule.onNodeWithContentDescription("Passage difficile").assertIsDisplayed()
    }

    @Test
    fun theRetainedVariantShowsTheStatsOfTheLegHeader() {
        show(full)
        // legStats du retenu : celles de l'en-tête, sans complément.
        assertEquals(2, rule.onAllNodesWithText("3,0 km · D+ 425 m · D- 23 m").fetchSemanticsNodes().size)
    }

    @Test
    fun choosingAReadyVariantRetainsItAndClosesTheDialog() {
        val retained = mutableListOf<RouteVariant>()
        var dismissed = 0
        show(full, onRetain = { retained += it }, onDismiss = { dismissed++ })
        rule.onNodeWithText("Plus court").performClick()
        assertEquals(listOf(RouteVariant.SHORTEST), retained)
        assertEquals(1, dismissed)
    }

    @Test
    fun aGreyedVariantDoesNothingWhenTouched() {
        val retained = mutableListOf<RouteVariant>()
        var dismissed = 0
        show(full, onRetain = { retained += it }, onDismiss = { dismissed++ })
        rule.onNodeWithText("Préférer le balisé").performClick()
        assertEquals(emptyList<RouteVariant>(), retained)
        assertEquals(0, dismissed)
    }

    @Test
    fun theRetainedVariantJustClosesTheDialog() {
        val retained = mutableListOf<RouteVariant>()
        var dismissed = 0
        show(full, onRetain = { retained += it }, onDismiss = { dismissed++ })
        rule.onNodeWithText("Éviter les routes").performClick()
        assertEquals(emptyList<RouteVariant>(), retained)
        assertEquals(1, dismissed)
    }

    @Test
    fun todaysChoicesAreStillThereBelowTheVariants() {
        val modes = mutableListOf<LegMode>()
        show(full, onChangeMode = { modes += it })
        rule.onNodeWithText("Insérer un point de passage").assertIsDisplayed()
        rule.onNodeWithText("Aller en ligne droite").assertIsDisplayed().performClick()
        assertEquals(listOf(LegMode.STRAIGHT), modes)
        rule.onNodeWithText("Annuler").assertIsDisplayed()
        rule.onNode(row("Classique")).assertIsEnabled()
    }

    @Test
    fun aStraightLegHasNoVariantListAndTheDialogOfBefore() {
        show(null, mode = LegMode.STRAIGHT)
        rule.onNodeWithText("Tronçon 1 · ligne droite").assertIsDisplayed()
        rule.onNodeWithText("Suivre les sentiers").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("Classique").fetchSemanticsNodes().size)
    }

    @Test
    fun anUncomputedTrailsLegHasNoVariantListEither() {
        show(null)
        rule.onNodeWithText("Aller en ligne droite").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("Classique").fetchSemanticsNodes().size)
    }

    @Test
    fun theOthersAreAskedOnceWhenTheDialogOpens() {
        var shown = 0
        show(full, onShown = { shown++ })
        rule.waitForIdle()
        assertEquals(1, shown)
    }
}
