package com.bivouac.app.ui.gpximport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlanificationCursorTest {
    @Test
    fun `un curseur neuf n existe pas`() {
        assertNull(PlanificationCursor().index)
    }

    @Test
    fun `poser puis deplacer garde le dernier index`() {
        val cursor = PlanificationCursor()
        cursor.place(12)
        assertEquals(12, cursor.index)
        cursor.place(40)
        assertEquals(40, cursor.index)
    }

    @Test
    fun `la croix de la bulle le retire et on peut le reposer`() {
        val cursor = PlanificationCursor()
        cursor.place(7)
        cursor.clear()
        assertNull(cursor.index)
        cursor.place(3)
        assertEquals(3, cursor.index)
    }

    @Test
    fun `un autre parcours repart d un curseur neuf`() {
        // L'écran recrée l'instance à chaque trace (remember(loaded.track)) : un état neuf, sans reste de l'ancienne.
        val first = PlanificationCursor().also { it.place(25) }
        val second = PlanificationCursor()
        assertEquals(25, first.index)
        assertNull(second.index)
    }
}
