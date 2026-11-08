package com.bivouac.app.route

import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-23 (lot D) : les décisions pures du mode modification. Coordonnées génériques, inventées.
 */
class RouteEditTest {

    private fun tp(lat: Double, lon: Double) = TrackPoint(lat, lon, 1000.0, null)

    private fun leg(id: Long, pts: List<TrackPoint>, mode: LegMode = LegMode.TRAILS) = RouteLeg(id, mode, LegState.Computed(pts))

    /** A, B, C, trois points, deux tronçons calculés, trace de 5 points. */
    private val ab = listOf(tp(45.0, 6.0), tp(45.005, 6.001), tp(45.01, 6.0))
    private val bc = listOf(tp(45.01, 6.0), tp(45.01, 6.005), tp(45.01, 6.01))
    private val draft = RouteDraft(listOf(A, B, C), listOf(leg(1, ab), leg(2, bc)))
    private val baseline = draft.skeleton()
    private val entryTrack = draft.toHikeTrack("Boucle")!!

    private fun entry(bivouacs: List<Int>) = EditedEntry("id-1", "Boucle", entryTrack, bivouacs)

    /** Même brouillon, mais le point C déplacé loin et ses tronçons recalculés autrement. */
    private fun movedDraft(): RouteDraft {
        val c2 = RoutePoint(45.03, 6.03)
        val bc2 = listOf(tp(45.01, 6.0), tp(45.02, 6.02), tp(c2.latitude, c2.longitude))
        return RouteDraft(listOf(A, B, c2), listOf(leg(3, ab), leg(4, bc2)))
    }

    @Test
    fun aDraftIdenticalToTheBaselineIsNotARealChange() {
        assertFalse(isRealChange(draft, baseline))
        // Autres identifiants de tronçons, mêmes points et mêmes modes : pas une modification.
        assertFalse(isRealChange(RouteDraft(draft.points, listOf(leg(7, ab), leg(8, bc))), baseline))
    }

    @Test
    fun aMovedPointOrAChangedModeIsARealChange() {
        assertTrue(isRealChange(movedDraft(), baseline))
        assertTrue(isRealChange(RouteDraft(draft.points, listOf(leg(1, ab), leg(2, bc, LegMode.STRAIGHT))), baseline))
    }

    @Test
    fun loadedThenUndoneThroughTheControllerIsNotARealChange() {
        val h = ControllerHarness()
        assertTrue(h.controller.load(draft))
        val base = h.draft.skeleton()
        assertFalse(isRealChange(h.draft, base))
        h.controller.movePoint(1, RoutePoint(45.02, 6.02))
        assertTrue(isRealChange(h.draft, base))
        h.controller.undo()
        assertFalse("rendu tel quel par Annuler", isRealChange(h.draft, base))
        assertFalse(h.controller.canUndo.value)
    }

    @Test
    fun savingWithoutChangeWritesNothing() {
        assertEquals(EditSaveDecision.Unchanged, decideEditSave(draft, entry(listOf(2)), baseline))
    }

    @Test
    fun notReadyWithoutTheEntryTheBaselineOrACompleteDraft() {
        assertEquals(EditSaveDecision.NotReady, decideEditSave(draft, null, baseline))
        assertEquals(EditSaveDecision.NotReady, decideEditSave(draft, entry(emptyList()), null))
        val computing = RouteDraft(draft.points, listOf(RouteLeg(9, LegMode.TRAILS, LegState.Computing), draft.legs[1]))
        assertEquals(EditSaveDecision.NotReady, decideEditSave(computing, entry(emptyList()), baseline))
    }

    @Test
    fun aChangeWithoutRemovedBivouacWritesTheTrackUnderTheEntryName() {
        // Un bivouac sur le point B (indice 2) : le départ du tronçon modifié ne bouge pas, il suit.
        val decision = decideEditSave(movedDraft(), entry(listOf(2)), baseline)
        assertTrue(decision is EditSaveDecision.Write)
        val plan = (decision as EditSaveDecision.Write).plan
        assertEquals("Boucle", plan.track.name)
        assertNotNull("la nouvelle trace porte ses points d'appui", plan.track.anchors)
        assertEquals(movedDraft().points, plan.track.anchors!!.map { RoutePoint(it.latitude, it.longitude) })
        assertTrue(plan.relocation.removedRanks.isEmpty())
        assertEquals(1, plan.relocation.trackPointIndices.size)
    }

    @Test
    fun aBivouacTooFarFromTheNewTrackAsksForConfirmationBeforeAnyWrite() {
        // Un bivouac au bout de l'ancien tracé (indice 4), le nouveau en passe à plus de 200 m.
        val decision = decideEditSave(movedDraft(), entry(listOf(2, 4)), baseline)
        assertTrue(decision is EditSaveDecision.Confirm)
        val plan = (decision as EditSaveDecision.Confirm).plan
        assertEquals(listOf(2), plan.relocation.removedRanks)
        assertEquals(1, plan.relocation.trackPointIndices.size)
    }

    @Test
    fun removalNoticeIsAbsentWhenNothingIsRemoved() {
        assertNull(bivouacRemovalNotice(BivouacRelocation(listOf(3, 7), emptyList())))
        assertNull(bivouacRemovalNotice(BivouacRelocation(emptyList(), emptyList())))
    }

    @Test
    fun removalNoticeOneRemovedOneKept() {
        assertEquals(BivouacRemovalNotice(listOf(2), 1), bivouacRemovalNotice(BivouacRelocation(listOf(3), listOf(2))))
    }

    @Test
    fun removalNoticeTwoRemovedNoneKept() {
        assertEquals(BivouacRemovalNotice(listOf(2, 3), 0), bivouacRemovalNotice(BivouacRelocation(emptyList(), listOf(2, 3))))
    }

    @Test
    fun removalNoticeOneRemovedTwoKept() {
        assertEquals(BivouacRemovalNotice(listOf(1), 2), bivouacRemovalNotice(BivouacRelocation(listOf(4, 9), listOf(1))))
    }

    @Test
    fun quitConfirmationFollowsTheModeOnlyWhenWorkWouldBeLost() {
        // Création : dès un point posé, comme avant.
        assertFalse(needsQuitConfirmation(isEditing = false, pointCount = 0, modified = false))
        assertTrue(needsQuitConfirmation(isEditing = false, pointCount = 1, modified = false))
        // Modification : seulement après une modification réelle, quel que soit le nombre de points.
        assertFalse(needsQuitConfirmation(isEditing = true, pointCount = 5, modified = false))
        assertTrue(needsQuitConfirmation(isEditing = true, pointCount = 5, modified = true))
    }
}
