package com.bivouac.app.ui.components

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-23 (lot D2) : le détail du message commun d'échec d'écriture, et ce qui est un échec
 * d'écriture (jamais l'annulation d'une coroutine).
 */
@RunWith(RobolectricTestRunner::class)
class WriteFailureTest {

    @Test
    fun theDetailIsTheExceptionMessageAsIs() {
        val failure = WriteFailure.of(IOException("ENOSPC (No space left on device)"))

        assertEquals("ENOSPC (No space left on device)", failure.detail)
    }

    @Test
    fun anExceptionWithoutMessageHasNoDetail() {
        assertNull(WriteFailure.of(IllegalStateException()).detail)
    }

    @Test
    fun anEmptyOrBlankMessageHasNoDetail() {
        assertNull(WriteFailure.of(IOException("")).detail)
        assertNull(WriteFailure.of(IOException("   ")).detail)
    }

    @Test
    fun aFailureIsReturnedNotThrown() {
        val error = IOException("EIO (Input/output error)")

        val result = runWriting("test", "écriture de test") { throw error }

        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun aSuccessIsReturnedWithItsValue() {
        assertEquals(42, runWriting("test", "écriture de test") { 42 }.getOrNull())
    }

    @Test
    fun aCancellationIsRethrownAndNeverAWriteFailure() {
        try {
            runBlocking { runWriting("test", "écriture de test") { throw CancellationException("annulée") } }
            fail("l'annulation doit être relancée")
        } catch (e: CancellationException) {
            assertTrue(e.message == "annulée")
        }
    }
}
