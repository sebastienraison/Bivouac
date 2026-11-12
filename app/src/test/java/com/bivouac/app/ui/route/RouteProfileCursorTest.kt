package com.bivouac.app.ui.route

import com.bivouac.app.route.Pts
import com.bivouac.app.route.RouteDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** RIC-23 (lot P2) : le curseur du profil de l'écran de création. */
class RouteProfileCursorTest {

    private val first = RouteDraft(listOf(Pts.A), emptyList())
    private val second = RouteDraft.EMPTY

    @Test
    fun aNewCursorDoesNotExist() {
        assertNull(RouteProfileCursor().index)
    }

    @Test
    fun placingThenMovingKeepsTheLastIndex() {
        val cursor = RouteProfileCursor()
        cursor.place(12)
        assertEquals(12, cursor.index)
        cursor.place(40)
        assertEquals(40, cursor.index)
    }

    @Test
    fun theBubbleCrossRemovesItAndItCanBePlacedAgain() {
        val cursor = RouteProfileCursor()
        cursor.place(7)
        cursor.clear()
        assertNull(cursor.index)
        cursor.place(3)
        assertEquals(3, cursor.index)
    }

    @Test
    fun theSameDraftKeepsTheCursor() {
        val cursor = RouteProfileCursor()
        cursor.draftChanged(first)
        cursor.place(5)
        cursor.draftChanged(first)
        assertEquals(5, cursor.index)
    }

    @Test
    fun aChangedDraftClearsTheCursor() {
        val cursor = RouteProfileCursor()
        cursor.draftChanged(first)
        cursor.place(5)
        cursor.draftChanged(second)
        assertNull("point posé, déplacé, supprimé, annulation, changement de mode : un autre brouillon", cursor.index)
        cursor.place(1)
        assertEquals("et on peut le reposer sur le nouveau", 1, cursor.index)
    }
}
