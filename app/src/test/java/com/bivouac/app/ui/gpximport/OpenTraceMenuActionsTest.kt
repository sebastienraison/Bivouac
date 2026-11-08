package com.bivouac.app.ui.gpximport

import org.junit.Assert.assertEquals
import org.junit.Test

/** RIC-23 (lot D3) : le menu ⋮ de la trace ouverte, avec ou sans « Modifier le parcours ». */
class OpenTraceMenuActionsTest {

    private val ordinary = listOf(
        OpenTraceMenuAction.RENAME,
        OpenTraceMenuAction.DUPLICATE,
        OpenTraceMenuAction.EXPORT,
        OpenTraceMenuAction.DELETE,
    )

    @Test
    fun aBankedRouteWithAnchorsGetsEditBetweenRenameAndDuplicate() {
        assertEquals(
            listOf(
                OpenTraceMenuAction.RENAME,
                OpenTraceMenuAction.EDIT_ROUTE,
                OpenTraceMenuAction.DUPLICATE,
                OpenTraceMenuAction.EXPORT,
                OpenTraceMenuAction.DELETE,
            ),
            openTraceMenuActions(isBanked = true, hasRouteAnchors = true),
        )
    }

    @Test
    fun aBankedTraceWithoutAnchorsKeepsItsMenu() {
        assertEquals(ordinary, openTraceMenuActions(isBanked = true, hasRouteAnchors = false))
    }

    @Test
    fun anImportedFileWithAnchorsIsNotOfferedEditUntilItIsBanked() {
        assertEquals(ordinary, openTraceMenuActions(isBanked = false, hasRouteAnchors = true))
    }

    @Test
    fun anImportedFileWithoutAnchorsKeepsItsMenu() {
        assertEquals(ordinary, openTraceMenuActions(isBanked = false, hasRouteAnchors = false))
    }
}
