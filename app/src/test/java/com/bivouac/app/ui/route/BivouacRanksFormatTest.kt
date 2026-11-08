package com.bivouac.app.ui.route

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** RIC-23 (lot D) : les rangs des bivouacs retirés, en liste de la langue (android.icu.text.ListFormatter). */
@RunWith(RobolectricTestRunner::class)
class BivouacRanksFormatTest {

    @Test
    fun frenchLists() {
        assertEquals("2", formatBivouacRanks(listOf(2), Locale.FRENCH))
        assertEquals("2 et 3", formatBivouacRanks(listOf(2, 3), Locale.FRENCH))
        assertEquals("2, 3 et 4", formatBivouacRanks(listOf(2, 3, 4), Locale.FRENCH))
    }

    @Test
    fun englishLists() {
        assertEquals("2 and 3", formatBivouacRanks(listOf(2, 3), Locale.ENGLISH))
        assertEquals("2, 3, and 4", formatBivouacRanks(listOf(2, 3, 4), Locale.US))
    }
}
