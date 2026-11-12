package com.bivouac.app.ui.gpximport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-23 (lot D3) : le menu ⋮ de la trace ouverte, avec ou sans « Modifier le parcours ». Lot G2 :
 * « Rendre la trace modifiable » pour une trace sans points d'appui d'au moins deux points.
 */
class OpenTraceMenuActionsTest {

    // Une trace avec points d'appui, pas (encore) modifiable par « Modifier le parcours ».
    private val ordinary = listOf(
        OpenTraceMenuAction.RENAME,
        OpenTraceMenuAction.REVERSE,
        OpenTraceMenuAction.DUPLICATE,
        OpenTraceMenuAction.EXPORT,
        OpenTraceMenuAction.DELETE,
    )

    // Lot G2 : une trace sans points d'appui, d'au moins deux points.
    private val withMakeEditable = listOf(
        OpenTraceMenuAction.RENAME,
        OpenTraceMenuAction.MAKE_EDITABLE,
        OpenTraceMenuAction.REVERSE,
        OpenTraceMenuAction.DUPLICATE,
        OpenTraceMenuAction.EXPORT,
        OpenTraceMenuAction.DELETE,
    )

    private fun actions(
        isBanked: Boolean,
        hasRouteAnchors: Boolean,
        elevationAvailable: Boolean = true,
        nonFreeFeaturesDisabled: Boolean = false,
        pointCount: Int = 2,
    ) = openTraceMenuActions(isBanked, hasRouteAnchors, elevationAvailable, nonFreeFeaturesDisabled, pointCount)

    @Test
    fun aBankedRouteWithAnchorsGetsEditThenReverseBetweenRenameAndDuplicate() {
        assertEquals(
            listOf(
                OpenTraceMenuAction.RENAME,
                OpenTraceMenuAction.EDIT_ROUTE,
                OpenTraceMenuAction.REVERSE,
                OpenTraceMenuAction.DUPLICATE,
                OpenTraceMenuAction.EXPORT,
                OpenTraceMenuAction.DELETE,
            ),
            actions(isBanked = true, hasRouteAnchors = true),
        )
    }

    @Test
    fun anImportedFileWithAnchorsIsNotOfferedEditUntilItIsBanked() {
        assertEquals(ordinary, actions(isBanked = false, hasRouteAnchors = true))
    }

    // --- Lot G2 : « Rendre la trace modifiable » ---

    @Test
    fun makeEditableIsOfferedWithoutAnchorsBankedOrNotInPlaceOfEditRoute() {
        assertEquals(withMakeEditable, actions(isBanked = true, hasRouteAnchors = false))
        assertEquals(withMakeEditable, actions(isBanked = false, hasRouteAnchors = false))
        assertEquals(withMakeEditable, actions(isBanked = false, hasRouteAnchors = false, pointCount = 5_000))
    }

    @Test
    fun makeEditableIsAbsentWithAnchors() {
        assertFalse(OpenTraceMenuAction.MAKE_EDITABLE in actions(isBanked = true, hasRouteAnchors = true))
        assertFalse(OpenTraceMenuAction.MAKE_EDITABLE in actions(isBanked = false, hasRouteAnchors = true))
    }

    @Test
    fun makeEditableIsAbsentBelowTwoPoints() {
        val withoutReverse = ordinary - OpenTraceMenuAction.REVERSE
        assertEquals(withoutReverse, actions(isBanked = false, hasRouteAnchors = false, pointCount = 1))
        assertEquals(withoutReverse, actions(isBanked = true, hasRouteAnchors = false, pointCount = 0))
    }

    @Test
    fun editRouteAndMakeEditableAreNeverTogether() {
        for (banked in listOf(true, false)) {
            for (anchors in listOf(true, false)) {
                val a = actions(isBanked = banked, hasRouteAnchors = anchors, elevationAvailable = false)
                assertFalse(OpenTraceMenuAction.EDIT_ROUTE in a && OpenTraceMenuAction.MAKE_EDITABLE in a)
            }
        }
    }

    // --- Lot F2 : « Estimer l'altitude » ---

    @Test
    fun makeEditableThenReverseComeBeforeEstimateWhichComesBeforeDuplicate() {
        assertEquals(
            listOf(
                OpenTraceMenuAction.RENAME,
                OpenTraceMenuAction.MAKE_EDITABLE,
                OpenTraceMenuAction.REVERSE,
                OpenTraceMenuAction.ESTIMATE_ELEVATION,
                OpenTraceMenuAction.DUPLICATE,
                OpenTraceMenuAction.EXPORT,
                OpenTraceMenuAction.DELETE,
            ),
            actions(isBanked = false, hasRouteAnchors = false, elevationAvailable = false),
        )
    }

    @Test
    fun estimateComesAfterEditRouteAndReverseAndBeforeDuplicate() {
        assertEquals(
            listOf(
                OpenTraceMenuAction.RENAME,
                OpenTraceMenuAction.EDIT_ROUTE,
                OpenTraceMenuAction.REVERSE,
                OpenTraceMenuAction.ESTIMATE_ELEVATION,
                OpenTraceMenuAction.DUPLICATE,
                OpenTraceMenuAction.EXPORT,
                OpenTraceMenuAction.DELETE,
            ),
            actions(isBanked = true, hasRouteAnchors = true, elevationAvailable = false),
        )
    }

    @Test
    fun estimateIsAbsentWithAUsableElevation() {
        assertEquals(withMakeEditable, actions(isBanked = false, hasRouteAnchors = false, elevationAvailable = true))
    }

    @Test
    fun estimateIsAbsentWhenTheNonFreeSwitchIsOff() {
        val a = actions(isBanked = false, hasRouteAnchors = false, elevationAvailable = false, nonFreeFeaturesDisabled = true)
        assertEquals(withMakeEditable, a)
        assertTrue("la revectorisation ne dépend pas du réglage non libre", OpenTraceMenuAction.MAKE_EDITABLE in a)
    }

    // --- Lot Q : « Inverser le parcours » ---

    // Recette du 12/11 : juste sous l'entrée de modification (ou sous Renommer quand il n'y en a pas),
    // donc avant « Estimer l'altitude » et « Dupliquer ».
    @Test
    fun reverseComesJustBelowTheEditEntryForAnyTraceOfTwoPointsOrMore() {
        for (banked in listOf(true, false)) {
            for (anchors in listOf(true, false)) {
                val a = actions(isBanked = banked, hasRouteAnchors = anchors, elevationAvailable = false)
                val above = a[a.indexOf(OpenTraceMenuAction.REVERSE) - 1]
                val expectedAbove = when {
                    banked && anchors -> OpenTraceMenuAction.EDIT_ROUTE
                    !anchors -> OpenTraceMenuAction.MAKE_EDITABLE
                    else -> OpenTraceMenuAction.RENAME
                }
                assertEquals(expectedAbove, above)
                assertTrue(a.indexOf(OpenTraceMenuAction.REVERSE) < a.indexOf(OpenTraceMenuAction.DUPLICATE))
            }
        }
    }

    @Test
    fun reverseIsAbsentBelowTwoPoints() {
        assertFalse(OpenTraceMenuAction.REVERSE in actions(isBanked = true, hasRouteAnchors = true, pointCount = 1))
    }
}
