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
            openTraceMenuActions(isBanked = true, hasRouteAnchors = true, elevationAvailable = true, nonFreeFeaturesDisabled = false),
        )
    }

    @Test
    fun aBankedTraceWithoutAnchorsKeepsItsMenu() {
        assertEquals(ordinary, openTraceMenuActions(isBanked = true, hasRouteAnchors = false, elevationAvailable = true, nonFreeFeaturesDisabled = false))
    }

    @Test
    fun anImportedFileWithAnchorsIsNotOfferedEditUntilItIsBanked() {
        assertEquals(ordinary, openTraceMenuActions(isBanked = false, hasRouteAnchors = true, elevationAvailable = true, nonFreeFeaturesDisabled = false))
    }

    @Test
    fun anImportedFileWithoutAnchorsKeepsItsMenu() {
        assertEquals(ordinary, openTraceMenuActions(isBanked = false, hasRouteAnchors = false, elevationAvailable = true, nonFreeFeaturesDisabled = false))
    }

    // --- Lot F2 : « Estimer l'altitude » ---

    @Test
    fun estimateIsOfferedWithoutUsableElevationWhenTheNonFreeSwitchIsOn() {
        assertEquals(
            listOf(
                OpenTraceMenuAction.RENAME,
                OpenTraceMenuAction.ESTIMATE_ELEVATION,
                OpenTraceMenuAction.DUPLICATE,
                OpenTraceMenuAction.EXPORT,
                OpenTraceMenuAction.DELETE,
            ),
            openTraceMenuActions(isBanked = false, hasRouteAnchors = false, elevationAvailable = false, nonFreeFeaturesDisabled = false),
        )
    }

    @Test
    fun estimateComesAfterEditRouteAndBeforeDuplicate() {
        assertEquals(
            listOf(
                OpenTraceMenuAction.RENAME,
                OpenTraceMenuAction.EDIT_ROUTE,
                OpenTraceMenuAction.ESTIMATE_ELEVATION,
                OpenTraceMenuAction.DUPLICATE,
                OpenTraceMenuAction.EXPORT,
                OpenTraceMenuAction.DELETE,
            ),
            openTraceMenuActions(isBanked = true, hasRouteAnchors = true, elevationAvailable = false, nonFreeFeaturesDisabled = false),
        )
    }

    @Test
    fun estimateIsAbsentWithAUsableElevation() {
        assertEquals(ordinary, openTraceMenuActions(isBanked = false, hasRouteAnchors = false, elevationAvailable = true, nonFreeFeaturesDisabled = false))
    }

    @Test
    fun estimateIsAbsentWhenTheNonFreeSwitchIsOff() {
        assertEquals(ordinary, openTraceMenuActions(isBanked = false, hasRouteAnchors = false, elevationAvailable = false, nonFreeFeaturesDisabled = true))
    }
}
