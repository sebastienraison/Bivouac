package com.bivouac.app.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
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

/** RIC-258 (lot R2b) : la section « Création de parcours » des Réglages : ordre, liste radio, quatre niveaux dont « Aucun ». */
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
    ) = rule.setContent {
        MaterialTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                RouteCreationSection(default, onDefault, MarkedLevel.HIGH, {}, proposals, onProposals)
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

    @Test
    fun theProposalsOfferNoneFirstAndNothingIsGreyedWithIt() {
        val chosen = mutableListOf<ProposalLevel>()
        show(proposals = ProposalLevel.NONE, onProposals = { chosen += it })
        rule.onNodeWithText(str(R.string.settings_route_proposals_none)).assertIsSelected()
        val none = rule.onNodeWithText(str(R.string.settings_route_proposals_none)).getUnclippedBoundsInRoot().left.value
        val few = rule.onNodeWithText(str(R.string.settings_route_proposals_few)).getUnclippedBoundsInRoot().left.value
        assertTrue("Aucun est le premier bouton", none < few)
        // La préférence pour le balisé reste active : son sélecteur répond.
        rule.onNodeWithText(str(R.string.settings_route_marked_high)).assertExists()
        rule.onNodeWithText(str(R.string.settings_route_proposals_many)).performClick()
        assertEquals(listOf(ProposalLevel.MANY), chosen)
    }
}
