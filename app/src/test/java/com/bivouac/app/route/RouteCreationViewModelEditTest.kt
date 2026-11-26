package com.bivouac.app.route

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-23 (lot D) : le mode modification du ViewModel de l'écran de création : chargement de
 * l'entrée sans appel au service, ordre restauration puis chargement, modification réelle, entrée
 * devenue inutilisable. Une fausse source tient lieu de la banque.
 */
@RunWith(RobolectricTestRunner::class)
class RouteCreationViewModelEditTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun tp(lat: Double, lon: Double) = TrackPoint(lat, lon, 1000.0, null)

    private val ab = listOf(tp(45.0, 6.0), tp(45.005, 6.001), tp(45.01, 6.0))
    private val bc = listOf(tp(45.01, 6.0), tp(45.01, 6.005), tp(45.01, 6.01))
    private val savedDraft = RouteDraft(
        listOf(A, B, C),
        listOf(RouteLeg(1, LegMode.TRAILS, LegState.Computed(ab)), RouteLeg(2, LegMode.TRAILS, LegState.Computed(bc))),
    )
    private val savedTrack = savedDraft.toHikeTrack("Boucle")!!

    private class FakeSource(private val entry: EditedEntry?, private val fails: Boolean = false) : EditedEntrySource {
        var opened = 0
        override suspend fun open(id: String): EditedEntry? {
            opened++
            if (fails) throw java.io.IOException("illisible")
            return entry
        }
    }

    private fun handle(id: String? = "id-1") = SavedStateHandle().apply { if (id != null) set(RouteCreationViewModel.ARG_BANKED_ID, id) }

    private fun entry(track: HikeTrack = savedTrack, bivouacs: List<Int> = listOf(2, 4)) = EditedEntry("id-1", "Boucle", track, bivouacs)

    @Test
    fun theEntryIsLoadedWithoutAnyCallToTheServiceAndIsNotAModification() {
        val engine = ImmediateRoutingEngine()
        val vm = RouteCreationViewModel(application, handle(), engine, FakeSource(entry()))
        idle()
        val s = vm.state.value
        assertEquals("id de l'entrée porté par le handle", "id-1", vm.editedBankedId)
        assertEquals(0, engine.calls)
        assertEquals(savedDraft.points, s.draft.points)
        assertTrue(s.draft.isComplete)
        assertFalse("Annuler inactif à l'ouverture", s.canUndo)
        val edit = s.edit!!
        assertFalse(edit.modified)
        assertEquals("bivouacs à leur position d'origine", listOf(savedTrack.points[2], savedTrack.points[4]), edit.bivouacs)
        assertFalse(vm.editUnavailable.value)
        assertEquals(EditSaveDecision.Unchanged, vm.decideEditSave())
    }

    @Test
    fun theFirstRealModificationEnablesUndoAndIsReportedModified() {
        val vm = RouteCreationViewModel(application, handle(), ImmediateRoutingEngine(), FakeSource(entry()))
        idle()
        assertTrue(vm.movePoint(2, RoutePoint(45.03, 6.03)))
        idle()
        assertTrue(vm.state.value.canUndo)
        assertTrue(vm.state.value.edit!!.modified)
        vm.undo()
        idle()
        assertFalse(vm.state.value.canUndo)
        assertFalse("rendu tel quel par Annuler", vm.state.value.edit!!.modified)
    }

    @Test
    fun anEntryWithoutValidAnchorsClosesTheScreenAndChangesNothing() {
        val ordinary = HikeTrack(name = "Trace", points = savedTrack.points)
        val vm = RouteCreationViewModel(application, handle(), ImmediateRoutingEngine(), FakeSource(entry(ordinary)))
        idle()
        assertTrue(vm.editUnavailable.value)
        assertTrue(vm.state.value.draft.points.isEmpty())
        assertNull(vm.state.value.edit)
    }

    @Test
    fun aMissingOrUnreadableEntryClosesTheScreen() {
        val missing = RouteCreationViewModel(application, handle(), ImmediateRoutingEngine(), FakeSource(null))
        val unreadable = RouteCreationViewModel(application, handle(), ImmediateRoutingEngine(), FakeSource(null, fails = true))
        idle()
        assertTrue(missing.editUnavailable.value)
        assertTrue(unreadable.editUnavailable.value)
    }

    @Test
    fun withoutTheArgumentNothingChangesAndTheSourceIsNeverRead() {
        val source = FakeSource(entry())
        val vm = RouteCreationViewModel(application, handle(id = null), ImmediateRoutingEngine(), source)
        idle()
        assertNull(vm.editedBankedId)
        assertEquals(0, source.opened)
        assertNull(vm.state.value.edit)
        assertTrue(vm.state.value.draft.points.isEmpty())
        assertFalse(vm.editUnavailable.value)
    }

    @Test
    fun afterProcessDeathTheRestoredSkeletonWinsOverTheFileAndLegsAreRecomputed() {
        val h = handle()
        val first = RouteCreationViewModel(application, h, ImmediateRoutingEngine(), FakeSource(entry()))
        idle()
        // Le travail de l'utilisateur : le point C déplacé.
        val moved = RoutePoint(45.03, 6.03)
        first.movePoint(2, moved)
        idle()

        // Recréation avec le même handle : 1. restauration, 2. lecture de l'entrée (jamais de chargement par-dessus).
        val engine = ImmediateRoutingEngine()
        val source = FakeSource(entry())
        val restored = RouteCreationViewModel(application, h, engine, source)
        idle()
        val s = restored.state.value
        assertEquals("le squelette restauré, pas le fichier", listOf(A, B, moved), s.draft.points)
        assertEquals("tronçons recalculés : tous, y compris ceux que le fichier aurait donnés", 2, engine.calls)
        assertEquals("entrée relue", 1, source.opened)
        assertEquals("bivouacs relus depuis l'entrée", listOf(savedTrack.points[2], savedTrack.points[4]), s.edit!!.bivouacs)
        assertTrue("comparaison avec l'entrée, pas avec le brouillon restauré", s.edit!!.modified)
        assertFalse(s.canUndo)
    }

    @Test
    fun aSkeletonSavedBeforeTheLoadIsNotARestorationInEditMode() {
        // Mort du processus entre la création du ViewModel et la fin de la lecture : le handle ne
        // porte que le squelette vide du départ. Le chargement de l'entrée doit alors avoir lieu.
        val h = handle()
        h[RouteCreationViewModel.ARG_BANKED_ID] = "id-1"
        h["route_draft_skeleton"] = RouteDraft.EMPTY.skeleton().encode()
        val engine = ImmediateRoutingEngine()
        val vm = RouteCreationViewModel(application, h, engine, FakeSource(entry()))
        idle()
        assertEquals(savedDraft.points, vm.state.value.draft.points)
        assertEquals("entrée chargée telle quelle, aucun calcul", 0, engine.calls)
        assertFalse(vm.state.value.edit!!.modified)
    }

    @Test
    fun theAnchorsOfTheEntryAreTheOnlyThingTheRestorationNeedsFromTheFile() {
        // Garde-fou du test précédent : une entrée dont les points d'appui existent mais qui n'a ni
        // bivouac ni changement donne un état neutre.
        val anchors = listOf(RouteAnchor(0, A.latitude, A.longitude, AnchorNext.TRAIL), RouteAnchor(4, B.latitude, B.longitude, null))
        val track = HikeTrack(name = "Deux points", points = ab + bc.drop(1), anchors = anchors)
        val vm = RouteCreationViewModel(application, handle(), ImmediateRoutingEngine(), FakeSource(entry(track, emptyList())))
        idle()
        assertEquals(2, vm.state.value.draft.points.size)
        assertTrue(vm.state.value.edit!!.bivouacs.isEmpty())
    }
}
