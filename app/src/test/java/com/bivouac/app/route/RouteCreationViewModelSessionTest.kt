package com.bivouac.app.route

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.db.BivouacDatabase
import com.bivouac.app.data.db.PlanificationGpxStore
import com.bivouac.app.data.db.SavedTrackRepository
import com.bivouac.app.data.model.BivouacPoint
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-23 (lot D3) : « Modifier le parcours » depuis la trace ouverte. L'entrée de départ est la
 * session de Planification (tracé, points d'appui, bivouacs non enregistrés compris) : base de
 * comparaison, relecture après la mort du processus, et lecture réelle de la session sur le disque.
 */
@RunWith(RobolectricTestRunner::class)
class RouteCreationViewModelSessionTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        BivouacDatabase.closeAndReset()
        PlanificationGpxStore.dir(application).deleteRecursively()
    }

    @After
    fun tearDown() {
        BivouacDatabase.closeAndReset()
        PlanificationGpxStore.dir(application).deleteRecursively()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun tp(lat: Double, lon: Double) = TrackPoint(lat, lon, 1000.0, null)

    private val ab = listOf(tp(45.0, 6.0), tp(45.005, 6.001), tp(45.01, 6.0))
    private val bc = listOf(tp(45.01, 6.0), tp(45.01, 6.005), tp(45.01, 6.01))

    // Ce que la banque contiendrait : A, B, C.
    private val bankDraft = RouteDraft(
        listOf(A, B, C),
        listOf(RouteLeg(1, LegMode.TRAILS, LegState.Computed(ab)), RouteLeg(2, LegMode.TRAILS, LegState.Computed(bc))),
    )

    // Ce que la session montre : le dernier point déjà déplacé, non enregistré.
    private val d = RoutePoint(45.02, 6.02)
    private val bd = listOf(tp(45.01, 6.0), tp(45.015, 6.01), tp(d.latitude, d.longitude))
    private val sessionDraft = RouteDraft(
        listOf(A, B, d),
        listOf(RouteLeg(1, LegMode.TRAILS, LegState.Computed(ab)), RouteLeg(2, LegMode.TRAILS, LegState.Computed(bd))),
    )
    private val sessionTrack = sessionDraft.toHikeTrack("Boucle")!!

    private class FakeSource(var entry: EditedEntry?) : EditedEntrySource {
        var opened = 0
        override suspend fun open(id: String): EditedEntry? {
            opened++
            return entry
        }
    }

    private fun sessionEntry(bivouacs: List<Int>) = EditedEntry("id-1", "Boucle", sessionTrack, bivouacs)

    private fun handle() = SavedStateHandle().apply {
        set(RouteCreationViewModel.ARG_BANKED_ID, "id-1")
        set(RouteCreationViewModel.ARG_FROM_SESSION, true)
    }

    @Test
    fun theBaselineIsTheSessionNotTheBankAndNothingChangedIsNotAModification() {
        val vm = RouteCreationViewModel(application, handle(), ImmediateRoutingEngine(), FakeSource(sessionEntry(listOf(2))))
        idle()
        assertTrue("l'argument de la session est lu", vm.editsSession)
        assertEquals("le brouillon est la session, pas la banque", listOf(A, B, d), vm.state.value.draft.points)
        assertFalse("pas de modification : la base est la session", vm.state.value.edit!!.modified)
        assertEquals(EditSaveDecision.Unchanged, vm.decideEditSave())
    }

    @Test
    fun aRealChangeReplacesTheUnsavedBivouacsOfTheSessionAndPlansTheWrite() {
        val vm = RouteCreationViewModel(application, handle(), ImmediateRoutingEngine(), FakeSource(sessionEntry(listOf(2))))
        idle()
        assertTrue(vm.movePoint(2, RoutePoint(45.03, 6.03)))
        idle()
        assertTrue(vm.state.value.edit!!.modified)
        val decision = vm.decideEditSave()
        assertTrue(decision is EditSaveDecision.Write)
        val plan = (decision as EditSaveDecision.Write).plan
        assertEquals(
            "relocalisés depuis l'ANCIENNE trace de la session vers la nouvelle",
            BivouacRelocator.relocate(sessionTrack, listOf(2), plan.track).trackPointIndices,
            plan.relocation.trackPointIndices,
        )
        assertEquals(1, plan.relocation.trackPointIndices.size)
        assertEquals("Boucle", plan.track.name)
    }

    @Test
    fun theSessionBivouacsFarFromTheNewTrackAskForConfirmation() {
        val vm = RouteCreationViewModel(application, handle(), ImmediateRoutingEngine(), FakeSource(sessionEntry(listOf(2, 4))))
        idle()
        vm.movePoint(2, RoutePoint(45.03, 6.03))
        idle()
        assertTrue(vm.decideEditSave() is EditSaveDecision.Confirm)
    }

    @Test
    fun afterProcessDeathTheSkeletonWinsAndTheSessionIsReadAgainNotTheBank() {
        val h = handle()
        val first = RouteCreationViewModel(application, h, ImmediateRoutingEngine(), FakeSource(sessionEntry(listOf(2))))
        idle()
        val moved = RoutePoint(45.03, 6.03)
        first.movePoint(2, moved)
        idle()

        val engine = ImmediateRoutingEngine()
        val source = FakeSource(sessionEntry(listOf(2)))
        val restored = RouteCreationViewModel(application, h, engine, source)
        idle()
        val s = restored.state.value
        assertTrue("l'argument survit dans le handle", restored.editsSession)
        assertEquals("le squelette restauré prime", listOf(A, B, moved), s.draft.points)
        assertEquals("entrée relue (la session)", 1, source.opened)
        assertEquals("bivouacs relus depuis la session", listOf(sessionTrack.points[2]), s.edit!!.bivouacs)
        assertTrue("comparée à la session, pas au brouillon restauré", s.edit!!.modified)
    }

    @Test
    fun withoutTheSessionArgumentTheEntryIsNotASessionEdit() {
        val h = SavedStateHandle().apply { set(RouteCreationViewModel.ARG_BANKED_ID, "id-1") }
        assertFalse(RouteCreationViewModel(application, h, ImmediateRoutingEngine(), FakeSource(sessionEntry(emptyList()))).editsSession)
        val creation = SavedStateHandle().apply { set(RouteCreationViewModel.ARG_FROM_SESSION, true) }
        assertFalse("sans id, jamais une modification", RouteCreationViewModel(application, creation, ImmediateRoutingEngine(), FakeSource(null)).editsSession)
    }

    // --- La session lue sur le disque ---

    @Test
    fun theSessionEntryComesFromTheDiskWithItsUnsavedBivouacs() = runBlocking {
        SavedTrackRepository(application).save(
            sessionTrack,
            listOf(BivouacPoint("x", 1), BivouacPoint("y", 3)),
            bankedId = "id-1",
        )
        val entry = SessionEditedEntrySource(application).open("id-1")
        assertNotNull(entry)
        assertEquals("Boucle", entry!!.name)
        assertEquals(listOf(1, 3), entry.bivouacIndices)
        assertEquals("points d'appui compris", sessionTrack.anchors, entry.track.anchors)
        assertEquals(sessionTrack.points.size, entry.track.points.size)
    }

    @Test
    fun aSessionOfAnotherEntryOrNoSessionGivesNoEntry() = runBlocking {
        val source = SessionEditedEntrySource(application)
        assertNull("aucune session", source.open("id-1"))
        SavedTrackRepository(application).save(sessionTrack, emptyList(), bankedId = "autre")
        assertNull("session d'une autre entrée", source.open("id-1"))
        SavedTrackRepository(application).save(sessionTrack, emptyList(), bankedId = null)
        assertNull("session jamais enregistrée en banque", source.open("id-1"))
    }

    @Test
    fun sessionEditedEntryRefusesAnUnnamedTrack() {
        val unnamed = SavedTrackRepository.RestoredSession(sessionTrack.copy(name = null), emptyList(), "id-1")
        assertNull(sessionEditedEntry("id-1", unnamed))
    }
}
