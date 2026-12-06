package com.bivouac.app.ui.gpximport

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-270 : un fichier reçu d'une autre app était réimporté à chaque retour dans la Planification
 * après un geste retour (ViewModel détruit puis neuf, Idle), parce que la boîte aux lettres de
 * MainActivity n'était jamais vidée. Le harnais reproduit ce câblage : une boîte aux lettres, et un
 * « ViewModel » recréé à chaque entrée dans la destination (clé [screenKey]).
 */
@RunWith(RobolectricTestRunner::class)
class IncomingGpxEffectTest {

    @get:Rule
    val rule = createComposeRule()

    private class FakeViewModel {
        var idle = true
        val imported = mutableListOf<Uri>()
        var restores = 0
    }

    private val fileUri = Uri.parse("content://provider/gpx/trace.gpx")
    private var mailbox by mutableStateOf<Uri?>(null)
    private var screenKey by mutableStateOf(0)
    private val viewModels = mutableListOf<FakeViewModel>()

    private fun setContent() = rule.setContent {
        key(screenKey) {
            val vm = remember { FakeViewModel().also { viewModels += it } }
            IncomingGpxEffect(
                incomingGpxUri = mailbox,
                hasPendingExternalChoice = false,
                otherPendingRequest = false,
                isIdle = { vm.idle },
                onReceived = { vm.idle = false; vm.imported += it },
                onRestore = { vm.idle = false; vm.restores++ },
                onConsumed = { mailbox = null },
            )
        }
    }

    @Test
    fun theFileIsImportedOnceAndTheMailboxIsEmptied() {
        mailbox = fileUri
        setContent()
        rule.waitForIdle()

        assertEquals(listOf(fileUri), viewModels.single().imported)
        assertNull(mailbox)
    }

    @Test
    fun backThenReturnRestoresTheSessionInsteadOfReimportingTheFile() {
        mailbox = fileUri
        setContent()
        rule.waitForIdle()

        // Geste retour puis retour dans la Planification : ViewModel neuf, Idle.
        screenKey++
        rule.waitForIdle()

        assertEquals(2, viewModels.size)
        assertEquals(emptyList<Uri>(), viewModels[1].imported)
        assertEquals(1, viewModels[1].restores)
    }

    @Test
    fun theSameFileReceivedAgainIsImportedAgain() {
        mailbox = fileUri
        setContent()
        rule.waitForIdle()
        screenKey++
        rule.waitForIdle()

        // Second intent (onNewIntent), même fichier : la boîte aux lettres se remplit de nouveau.
        screenKey++
        mailbox = fileUri
        rule.waitForIdle()

        assertEquals(listOf(fileUri), viewModels[2].imported)
    }

    /** RIC-270 (suite) : trace ouverte (non Idle) : le fichier reçu ne reste pas en boîte aux lettres. */
    @Test
    fun theMailboxIsEmptiedEvenWhenATrackIsAlreadyOpen() {
        mailbox = fileUri
        rule.setContent {
            key(screenKey) {
                val vm = remember { FakeViewModel().also { it.idle = false; viewModels += it } }
                IncomingGpxEffect(
                    incomingGpxUri = mailbox,
                    hasPendingExternalChoice = false,
                    otherPendingRequest = false,
                    isIdle = { vm.idle },
                    onReceived = { vm.imported += it },
                    onRestore = { vm.restores++ },
                    onConsumed = { mailbox = null },
                )
            }
        }
        rule.waitForIdle()

        assertNull("la boîte aux lettres doit être vidée", mailbox)
        // Le ViewModel décide (confirmation de fermeture) : il reçoit le fichier même non Idle.
        assertEquals(listOf(fileUri), viewModels.single().imported)
        assertEquals(0, viewModels.single().restores)
    }
}
