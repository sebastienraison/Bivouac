package com.bivouac.app.ui.journal

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.ui.components.ElevationProfile
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-23 (lot Q, 3.4) : au Journal, un toucher sur la courbe du profil pose le curseur, comme en
 * Planification. Deux filets : le composant (toucher avec et sans `cursorOnTap`), et la source du
 * Journal (chaque profil qui porte un `cursorIndex` active le toucher).
 */
@RunWith(RobolectricTestRunner::class)
class JournalProfileTapCursorTest {

    @get:Rule
    val rule = createComposeRule()

    private val points = List(20) { i -> TrackPoint(45.0 + i * 0.001, 6.0, 1000.0 + i * 10, null) }

    private fun setProfile(cursorOnTap: Boolean, onCursor: (Int) -> Unit) = rule.setContent {
        MaterialTheme {
            ElevationProfile(
                points = points,
                bivouacPoints = emptyList(),
                modifier = Modifier.testTag("profile").size(320.dp, 160.dp),
                cursorIndex = null,
                onCursorDragged = onCursor,
                cursorOnTap = cursorOnTap,
            )
        }
    }

    @Test
    fun aTapPlacesTheCursorWhenCursorOnTapIsOn() {
        val placed = mutableListOf<Int>()
        setProfile(cursorOnTap = true) { placed += it }
        rule.onNodeWithTag("profile").performClick()
        assertEquals(1, placed.size)
        assertTrue(placed.single() in points.indices)
    }

    @Test
    fun aTapDoesNothingWhenCursorOnTapIsOff() {
        val placed = mutableListOf<Int>()
        setProfile(cursorOnTap = false) { placed += it }
        rule.onNodeWithTag("profile").performClick()
        assertTrue(placed.isEmpty())
    }

    @Test
    fun everyJournalProfileThatCarriesACursorEnablesTheTap() {
        // Le test tourne avec app/ comme répertoire de travail (voir GeneratedStringsUpToDateTest).
        val text = File("src/main/java/com/bivouac/app/ui/journal/JournalScreen.kt").readText()
        val calls = Regex("""ElevationProfile\((.*?)\n\s*\)\n""", RegexOption.DOT_MATCHES_ALL).findAll(text)
            .map { it.groupValues[1] }
            .filter { "cursorIndex" in it }
            .toList()
        assertEquals("deux profils portent un curseur au Journal (Carnet et Analyse)", 2, calls.size)
        calls.forEach { assertTrue("cursorOnTap = true manquant", "cursorOnTap = true" in it) }
    }
}
