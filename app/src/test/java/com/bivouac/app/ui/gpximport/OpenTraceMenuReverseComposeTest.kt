package com.bivouac.app.ui.gpximport

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** RIC-23 (lot Q) : l'entrée « Inverser le parcours » du menu ⋮ de la trace ouverte, sous Robolectric. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr")
class OpenTraceMenuReverseComposeTest {

    @get:Rule
    val rule = createComposeRule()

    private val appContext: Context get() = ApplicationProvider.getApplicationContext()

    private fun setRow(pointCount: Int = 8, onReverse: () -> Unit = {}) = rule.setContent {
        MaterialTheme {
            TrackActionsRow(
                dirty = false,
                isBanked = true,
                hasRouteAnchors = true,
                pointCount = pointCount,
                elevationAvailable = true,
                nonFreeFeaturesDisabled = false,
                onSaveClick = {},
                onRenameClick = {},
                onEditRouteClick = {},
                onMakeEditableClick = {},
                onEstimateElevationClick = {},
                onDuplicateClick = {},
                onReverseClick = onReverse,
                onDeleteClick = {},
                onExportClick = {},
                onCloseClick = {},
            )
        }
    }

    private fun openMenu() =
        rule.onNodeWithContentDescription(appContext.getString(R.string.journal_detail_menu_description)).performClick()

    @Test
    fun theEntryComesBeforeDuplicateAndCallsItsCallback() {
        var reversed = 0
        setRow(onReverse = { reversed++ })
        openMenu()
        val duplicate = rule.onNodeWithText(appContext.getString(R.string.planification_menu_duplicate))
        val reverse = rule.onNodeWithText("Inverser le parcours")
        duplicate.assertIsDisplayed()
        reverse.assertIsDisplayed()
        val duplicateTop = duplicate.fetchSemanticsNode().boundsInRoot.top
        val reverseTop = reverse.fetchSemanticsNode().boundsInRoot.top
        val editTop = rule.onNodeWithText(appContext.getString(R.string.route_edit_menu_item)).fetchSemanticsNode().boundsInRoot.top
        assertTrue("après Modifier le parcours", reverseTop > editTop)
        assertTrue("avant Dupliquer", reverseTop < duplicateTop)
        reverse.performClick()
        assertEquals(1, reversed)
    }

    @Test
    fun theEntryIsAbsentBelowTwoPoints() {
        setRow(pointCount = 1)
        openMenu()
        rule.onNodeWithText(appContext.getString(R.string.planification_menu_duplicate)).assertIsDisplayed()
        rule.onNodeWithText("Inverser le parcours").assertDoesNotExist()
    }
}
