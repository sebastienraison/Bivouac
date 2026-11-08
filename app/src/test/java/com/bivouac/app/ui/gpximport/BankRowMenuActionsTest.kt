package com.bivouac.app.ui.gpximport

import org.junit.Assert.assertEquals
import org.junit.Test

/** RIC-23 (lot D) : le menu ⋮ d'une ligne de la banque, avec ou sans « Modifier le parcours ». */
class BankRowMenuActionsTest {

    @Test
    fun aRouteWithAnchorsGetsEditBetweenRenameAndDelete() {
        assertEquals(
            listOf(BankRowMenuAction.RENAME, BankRowMenuAction.EDIT_ROUTE, BankRowMenuAction.DELETE),
            bankRowMenuActions(hasRouteAnchors = true),
        )
    }

    @Test
    fun anOrdinaryTraceKeepsItsMenu() {
        assertEquals(
            listOf(BankRowMenuAction.RENAME, BankRowMenuAction.DELETE),
            bankRowMenuActions(hasRouteAnchors = false),
        )
    }
}
