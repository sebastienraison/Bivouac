package com.bivouac.app.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.R
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.route.MarkedLevel
import com.bivouac.app.route.ProposalLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** RIC-258 (lot R2b) : la section « Création de parcours » des Réglages : ordre, liste radio, deux curseurs à crans (R2c). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr-w400dp-h2000dp")
class RouteCreationSectionTest {

    @get:Rule
    val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun str(id: Int) = context.getString(id)

    private fun show(
        default: RouteVariant = RouteVariant.CLASSIC,
        proposals: ProposalLevel = ProposalLevel.NORMAL,
        onDefault: (RouteVariant) -> Unit = {},
        onProposals: (ProposalLevel) -> Unit = {},
        onMarked: (MarkedLevel) -> Unit = {},
    ) = rule.setContent {
        MaterialTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                RouteCreationSection(default, onDefault, MarkedLevel.HIGH, onMarked, proposals, onProposals)
            }
        }
    }

    @Test
    fun theSectionReadsDefaultVariantThenMarkedPreferenceThenProposals() {
        show()
        val top = { id: Int -> rule.onNodeWithText(str(id)).getUnclippedBoundsInRoot().top.value }
        val default = top(R.string.settings_route_default_label)
        val marked = top(R.string.settings_route_marked_label)
        val proposals = top(R.string.settings_route_proposals_label)
        assertTrue("défaut < balisé < propositions", default < marked && marked < proposals)
        rule.onNodeWithText(str(R.string.settings_route_default_description)).assertExists()
    }

    @Test
    fun theDefaultVariantIsARadioListOfTheFourRoutesWithTheCurrentOneSelected() {
        val chosen = mutableListOf<RouteVariant>()
        show(default = RouteVariant.AVOID_ROADS, onDefault = { chosen += it })
        rule.onNodeWithText(str(R.string.route_variant_avoid_roads)).assertIsSelected()
        listOf(R.string.route_variant_classic, R.string.route_variant_marked, R.string.route_variant_shortest).forEach {
            rule.onNodeWithText(str(it)).assertExists()
        }
        rule.onNodeWithText(str(R.string.route_variant_shortest)).performClick()
        assertEquals(listOf(RouteVariant.SHORTEST), chosen)
    }

    private fun slider(index: Int) = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).get(index)

    private fun setLevel(index: Int, to: Int) {
        slider(index).performSemanticsAction(SemanticsActions.SetProgress) { it(to.toFloat()) }
    }

    @Test
    fun theTwoSlidersHaveThreeAndFourStopsAndNoSegmentedButtonRemains() {
        show()
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertCountEquals(2)
        val marked = slider(0).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        val proposals = slider(1).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(1, marked.steps)
        assertEquals(0f..2f, marked.range)
        assertEquals(2, proposals.steps)
        assertEquals(0f..3f, proposals.range)
    }

    @Test
    fun theChosenLevelIsWrittenAboveTheSliderOnTheRightAndTheEndsBelowOnBothSides() {
        show(proposals = ProposalLevel.NORMAL)
        val sliderBounds = slider(1).getUnclippedBoundsInRoot()
        // Le niveau choisi : une seule occurrence de « Normal », au-dessus du curseur, dans la moitié droite.
        val value = rule.onNodeWithText(str(R.string.settings_route_proposals_normal)).getUnclippedBoundsInRoot()
        assertTrue("au-dessus du curseur", value.bottom <= sliderBounds.top)
        assertTrue("à droite", value.left.value > 200f)
        // Les bouts : Aucun à gauche, Beaucoup à droite, tous deux sous le curseur.
        val none = rule.onNodeWithText(str(R.string.settings_route_proposals_none)).getUnclippedBoundsInRoot()
        val many = rule.onNodeWithText(str(R.string.settings_route_proposals_many)).getUnclippedBoundsInRoot()
        assertTrue("bouts sous le curseur", none.top >= sliderBounds.bottom && many.top >= sliderBounds.bottom)
        assertTrue("Aucun à gauche, Beaucoup à droite", none.left < many.left && none.left.value < 100f && many.right.value > 300f)
        // Peu n'est écrit nulle part : seuls le niveau choisi et les deux bouts le sont.
        rule.onAllNodesWithText(str(R.string.settings_route_proposals_few)).assertCountEquals(0)
    }

    @Test
    fun theMarkedSliderShowsItsLevelAndItsEnds() {
        show()
        // HIGH est choisi : « Forte » apparaît au-dessus et comme bout droit ; « Faible » comme bout gauche.
        rule.onAllNodesWithText(str(R.string.settings_route_marked_high)).assertCountEquals(2)
        rule.onNodeWithText(str(R.string.settings_route_marked_low)).assertExists()
        rule.onAllNodesWithText(str(R.string.settings_route_marked_medium)).assertCountEquals(0)
    }

    @Test
    fun movingTheProposalsSliderSavesTheWantedLevel() {
        val chosen = mutableListOf<ProposalLevel>()
        show(proposals = ProposalLevel.NORMAL, onProposals = { chosen += it })
        setLevel(1, 3)
        assertEquals(listOf(ProposalLevel.MANY), chosen)
        setLevel(1, 0)
        assertEquals(listOf(ProposalLevel.MANY, ProposalLevel.NONE), chosen)
    }

    @Test
    fun movingTheMarkedSliderSavesTheWantedLevel() {
        val chosen = mutableListOf<MarkedLevel>()
        show(onMarked = { chosen += it })
        setLevel(0, 0)
        assertEquals(listOf(MarkedLevel.LOW), chosen)
    }

    @Test
    fun theSliderAnnouncesTheLevelLabelNotANumber() {
        show(proposals = ProposalLevel.NONE)
        slider(1).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, str(R.string.settings_route_proposals_none)))
        slider(0).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, str(R.string.settings_route_marked_high)))
    }
}
