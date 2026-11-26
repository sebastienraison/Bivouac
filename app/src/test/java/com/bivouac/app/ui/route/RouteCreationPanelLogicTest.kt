package com.bivouac.app.ui.route

import com.bivouac.app.R
import com.bivouac.app.route.RevecLevelChoice
import com.bivouac.app.route.revec.RevecLevel
import org.junit.Assert.assertEquals
import org.junit.Test

/** RIC-23 (lot L) : les règles pures du panneau : disquette, dialogue de fermeture, ligne de contexte. */
class RouteCreationPanelLogicTest {

    private val choice = RevecLevelChoice(listOf(RevecLevel.CLOSE, RevecLevel.TRAILS), RevecLevel.TRAILS)

    private fun save(kind: RouteScreenKind, points: Int = 3, computing: Boolean = false, mode: Boolean = false, modified: Boolean = false) =
        saveIconState(kind, points, computing, mode, modified)

    @Test
    fun saveIsInactiveBelowTwoPoints() {
        assertEquals(SaveIconState(false, false), save(RouteScreenKind.CREATE, points = 1))
        assertEquals(SaveIconState(false, false), save(RouteScreenKind.CREATE, points = 0))
    }

    @Test
    fun saveIsInactiveDuringAComputationOrAMode() {
        assertEquals(SaveIconState(false, false), save(RouteScreenKind.CREATE, computing = true))
        assertEquals(SaveIconState(false, false), save(RouteScreenKind.RESULT, mode = true))
        assertEquals(SaveIconState(false, false), save(RouteScreenKind.EDIT, mode = true, modified = true))
    }

    @Test
    fun saveIsAlwaysOrangeWhenActiveInCreationAndResult() {
        assertEquals(SaveIconState(true, true), save(RouteScreenKind.CREATE))
        assertEquals(SaveIconState(true, true), save(RouteScreenKind.RESULT, modified = false))
    }

    @Test
    fun saveIsOrangeInEditionOnlyAfterAModification() {
        assertEquals(SaveIconState(true, false), save(RouteScreenKind.EDIT, modified = false))
        assertEquals(SaveIconState(true, true), save(RouteScreenKind.EDIT, modified = true))
    }

    @Test
    fun quitDialogTextsFollowTheScreenKind() {
        assertEquals(QuitDialogShape(R.string.messages_dirty_title, R.string.messages_dirty_body, true), quitDialogShape(RouteScreenKind.EDIT, true))
        val never = QuitDialogShape(R.string.messages_never_saved_title, R.string.messages_never_saved_body, true)
        assertEquals(never, quitDialogShape(RouteScreenKind.CREATE, true))
        assertEquals(never, quitDialogShape(RouteScreenKind.RESULT, true))
    }

    @Test
    fun quitDialogHasNoSaveButtonWhenTheDiskIsInactive() {
        assertEquals(false, quitDialogShape(RouteScreenKind.CREATE, false).showSave)
        assertEquals(false, quitDialogShape(RouteScreenKind.EDIT, false).showSave)
    }

    @Test
    fun aModeComesFirst() {
        val insert = RouteEditMode.Insert(0)
        assertEquals(ContextLine.Mode(insert), contextLine(insert, choice, isLoop = false))
        assertEquals(ContextLine.Mode(RouteEditMode.Move(1)), contextLine(RouteEditMode.Move(1), null, isLoop = true))
    }

    @Test
    fun theChoiceComesBeforeTheHint() {
        assertEquals(ContextLine.Choice(choice), contextLine(RouteEditMode.None, choice, isLoop = false))
        assertEquals(ContextLine.Choice(choice), contextLine(RouteEditMode.None, choice, isLoop = true))
    }

    @Test
    fun theHintShowsOnAnOpenLoopAndNothingOnAClosedOne() {
        assertEquals(ContextLine.Hint, contextLine(RouteEditMode.None, null, isLoop = false))
        assertEquals(ContextLine.None, contextLine(RouteEditMode.None, null, isLoop = true))
    }
}
