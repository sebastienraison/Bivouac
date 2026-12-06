package com.bivouac.app.ui.gpximport

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import com.bivouac.app.gpximport.CloseConfirmationReason
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-270 (suite) : les textes du dialogue de fermeture selon ce qui attend derrière (rien, copie
 * d'une sortie du Journal, fichier reçu d'une autre app). Locale par défaut de Robolectric : les
 * textes anglais de values/strings.xml.
 */
@RunWith(RobolectricTestRunner::class)
class CloseConfirmationDialogTest {

    @get:Rule
    val rule = createComposeRule()

    private var saved = 0
    private var discarded = 0
    private var dismissed = 0

    private fun show(reason: CloseConfirmationReason, duplicateSourceName: String?, receivedFile: Boolean) =
        rule.setContent {
            MaterialTheme {
                CloseConfirmationDialog(
                    reason = reason,
                    duplicateSourceName = duplicateSourceName,
                    hasPendingReceivedFile = receivedFile,
                    onSave = { saved++ },
                    onDiscard = { discarded++ },
                    onDismiss = { dismissed++ },
                )
            }
        }

    @Test
    fun receivedFileOverADirtyTrackUsesTheReceivedFileTexts() {
        show(CloseConfirmationReason.DIRTY, duplicateSourceName = null, receivedFile = true)

        rule.onNodeWithText("Replace the current track?").assertIsDisplayed()
        rule.onNodeWithText("The open track has unsaved changes. The received file will open next.").assertIsDisplayed()
        rule.onNodeWithText("Save and open").assertIsDisplayed()
        rule.onNodeWithText("Don't open the file").assertIsDisplayed()
    }

    @Test
    fun receivedFileOverANeverSavedTrackUsesTheNeverSavedText() {
        show(CloseConfirmationReason.NEVER_SAVED, duplicateSourceName = null, receivedFile = true)

        rule.onNodeWithText(
            "The current track has never been saved: it will be lost if not saved. The received file will open next.",
        ).assertIsDisplayed()
    }

    @Test
    fun decliningTheReceivedFileCallsDismiss() {
        show(CloseConfirmationReason.DIRTY, duplicateSourceName = null, receivedFile = true)

        rule.onNodeWithText("Don't open the file").performClick()

        assertEquals(1, dismissed)
        assertEquals(0, saved + discarded)
    }

    @Test
    fun duplicateTextsAreUnchanged() {
        show(CloseConfirmationReason.DIRTY, duplicateSourceName = "Boucle du Canigou", receivedFile = false)

        rule.onNodeWithText("Replace the current track?").assertIsDisplayed()
        rule.onNodeWithText("The open track has unsaved changes. The copy of “Boucle du Canigou” will open next.")
            .assertIsDisplayed()
        rule.onNodeWithText("Save and open").assertIsDisplayed()
        rule.onNodeWithText("Cancel duplication").assertIsDisplayed()
    }

    @Test
    fun plainCloseTextsAreUnchanged() {
        show(CloseConfirmationReason.NEVER_SAVED, duplicateSourceName = null, receivedFile = false)

        rule.onNodeWithText("Track not saved").assertIsDisplayed()
        rule.onNodeWithText("Cancel").assertIsDisplayed()
    }
}
