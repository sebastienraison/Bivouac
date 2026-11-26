package com.bivouac.app.ui.route

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.R
import com.bivouac.app.ui.nav.AppSection
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** RIC-23 (lot M) : le bouton de section dans l'écran de création, sous Robolectric. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr")
class RouteCreationSectionButtonTest {

    @get:Rule
    val rule = createComposeRule()

    private val appContext: Context get() = ApplicationProvider.getApplicationContext()

    private fun setScreen(onSection: (AppSection) -> Unit) = rule.setContent {
        MaterialTheme {
            RouteCreationScreen(
                onClose = {},
                onRouteDone = {},
                onRouteEdited = {},
                onSectionSelected = onSection,
            )
        }
    }

    private fun sectionButton() = onNodeWithSectionButton()

    private fun onNodeWithSectionButton() = rule.onNodeWithContentDescription(
        appContext.getString(R.string.nav_section_menu_content_description, appContext.getString(R.string.nav_section_planification)),
    )

    @Test
    fun sectionButtonIsPresentAndShowsPlanification() {
        setScreen {}
        sectionButton().assertIsDisplayed()
    }

    @Test
    fun choosingJournalCallsOnSectionSelected() {
        val received = mutableListOf<AppSection>()
        setScreen { received += it }
        sectionButton().performClick()
        rule.onNodeWithText(appContext.getString(R.string.journal_list_screen_title)).performClick()
        assertEquals(listOf(AppSection.JOURNAL), received)
    }

    @Test
    fun choosingPlanificationCallsNothing() {
        val received = mutableListOf<AppSection>()
        setScreen { received += it }
        sectionButton().performClick()
        rule.onNodeWithText(appContext.getString(R.string.nav_section_planification)).performClick()
        assertEquals(emptyList<AppSection>(), received)
    }
}
