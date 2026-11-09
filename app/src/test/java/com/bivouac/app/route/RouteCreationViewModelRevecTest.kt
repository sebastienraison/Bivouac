package com.bivouac.app.route

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.db.BivouacDatabase
import com.bivouac.app.data.db.PlanificationGpxStore
import com.bivouac.app.data.db.SavedTrackRepository
import com.bivouac.app.data.model.BivouacPoint
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import com.bivouac.app.route.revec.RevecAttemptStats
import com.bivouac.app.route.revec.RevecLeg
import com.bivouac.app.route.revec.RevecLevel
import com.bivouac.app.route.revec.RevecOrigin
import com.bivouac.app.route.revec.RevecOriginSource
import com.bivouac.app.route.revec.RevecResult
import com.bivouac.app.route.revec.RevecSummary
import com.bivouac.app.route.revec.RevecSummaryLine
import com.bivouac.app.route.revec.RevecVariant
import com.bivouac.app.route.revec.SessionRevecOriginSource
import kotlin.time.Duration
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
 * RIC-23 (lot G2) : le mode « résultat » du ViewModel de l'écran de création. Brouillon chargé sans
 * appel au service, trace d'origine et bivouacs lus dans la session, nom proposé, décision
 * d'enregistrement (bivouacs replacés), abandon, restauration après la mort du processus.
 * Coordonnées génériques, inventées.
 */
@RunWith(RobolectricTestRunner::class)
class RouteCreationViewModelRevecTest {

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

    private fun tp(lat: Double, lon: Double, ele: Double? = 1000.0) = TrackPoint(lat, lon, ele, null)

    // La trace d'origine : A, un point entre A et B, B, un point entre B et C, C.
    private val originTrack = HikeTrack(
        name = "Trace importée",
        points = listOf(tp(45.0, 6.0), tp(45.005, 6.0), tp(45.01, 6.0), tp(45.01, 6.005), tp(45.01, 6.01)),
    )

    // Le résultat : A-B par les sentiers, B-C en ligne droite.
    private val ab = listOf(tp(45.0, 6.0), tp(45.005, 6.0005), tp(45.01, 6.0))
    private val bc = listOf(tp(45.01, 6.0, null), tp(45.01, 6.01, null))
    private val trails = RevecVariant(
        level = RevecLevel.TRAILS,
        points = listOf(A, B, C),
        legs = listOf(RevecLeg(LegMode.TRAILS, ab), RevecLeg(LegMode.STRAIGHT, bc)),
        summary = RevecSummary(
            chosenAttempt = 1,
            attempts = listOf(RevecAttemptStats(1, 50.0, 1, 41.6, 3, 2, Duration.ZERO)),
            callCount = 2,
            duration = Duration.ZERO,
        ),
    )

    // Lot I : un résultat à une seule variante, écran identique au lot G2.
    private val result = RevecResult.Done(listOf(trails), RevecLevel.TRAILS, identityGapMeters = 0.0, callCount = 2, duration = Duration.ZERO)

    private class FakeOrigin(var origin: RevecOrigin?) : RevecOriginSource {
        var opened = 0
        override suspend fun open(): RevecOrigin? {
            opened++
            return origin
        }
    }

    private class NoEntries : EditedEntrySource {
        override suspend fun open(id: String): EditedEntry? = error("pas en mode modification")
    }

    private fun handle() = SavedStateHandle().apply { set(RouteCreationViewModel.ARG_REVEC, true) }

    private fun vm(h: SavedStateHandle, engine: RoutingEngine, origin: RevecOriginSource) =
        RouteCreationViewModel(application, h, engine, NoEntries(), StraightLegBuilder.WITHOUT_MODEL, origin)

    private fun origin(bivouacs: List<Int> = listOf(1)) = FakeOrigin(RevecOrigin("Trace importée", originTrack, bivouacs))

    @Test
    fun theResultIsLoadedWithoutAnyCallToTheServiceWithTheOriginInGrey() {
        val engine = ImmediateRoutingEngine()
        val source = origin()
        val vm = vm(handle(), engine, source)
        assertTrue(vm.revecMode)
        assertTrue("attend la boîte aux lettres", vm.awaitsRevecResult)
        vm.openRevecResult(result)
        idle()
        val s = vm.state.value
        assertFalse(vm.awaitsRevecResult)
        assertEquals("aucun appel à BRouter à l'ouverture", 0, engine.calls)
        assertEquals(listOf(A, B, C), s.draft.points)
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT), s.draft.legs.map { it.mode })
        assertTrue(s.draft.isComplete)
        assertFalse(s.canUndo)
        assertEquals("trace d'origine lue dans la session", originTrack.points, s.originTrack)
        assertEquals(listOf(originTrack.points[1]), s.edit!!.bivouacs)
        assertFalse("pas de modification à l'ouverture", s.edit!!.modified)
        assertEquals(RevecSummaryLine(1, 41.6), s.revecSummary)
        assertEquals(42, s.revecSummary!!.roundedSharePercent)
        // Lot F1 : le tronçon droit sans altitude est compté comme en création.
        assertEquals(1, s.missingElevationLegs)
        assertEquals(1, source.opened)
        // Une seconde remise ne recharge rien.
        vm.openRevecResult(result)
        assertEquals(1, source.opened)
    }

    @Test
    fun theNameDialogIsPrefilledWithTheOriginName() {
        val vm = vm(handle(), ImmediateRoutingEngine(), origin())
        vm.openRevecResult(result)
        idle()
        assertEquals("Trace importée", vm.revecSuggestedName())
        val unnamed = vm(handle(), ImmediateRoutingEngine(), FakeOrigin(RevecOrigin(null, originTrack, emptyList())))
        unnamed.openRevecResult(result)
        idle()
        assertEquals("", unnamed.revecSuggestedName())
    }

    @Test
    fun savingIsAlwaysARealWriteWithTheBivouacsRelocated() {
        val vm = vm(handle(), ImmediateRoutingEngine(), origin(listOf(1)))
        vm.openRevecResult(result)
        idle()
        val decision = vm.decideRevecSave("Nouveau nom")
        assertTrue("aucune base de comparaison : jamais « inchangé »", decision is EditSaveDecision.Write)
        val plan = (decision as EditSaveDecision.Write).plan
        assertEquals("Nouveau nom", plan.track.name)
        assertNotNull("le résultat porte ses points d'appui", plan.track.anchors)
        assertEquals(
            BivouacRelocator.relocate(originTrack, listOf(1), plan.track).trackPointIndices,
            plan.relocation.trackPointIndices,
        )
        assertEquals(1, plan.relocation.trackPointIndices.size)
        assertTrue(plan.relocation.removedRanks.isEmpty())
    }

    @Test
    fun aBivouacFarFromTheResultAsksForConfirmation() {
        val vm = vm(handle(), ImmediateRoutingEngine(), origin(listOf(1)))
        vm.openRevecResult(result)
        idle()
        // Déplacer B loin de la trace d'origine : le bivouac entre A et B en est à plus de 200 m.
        assertTrue(vm.movePoint(1, RoutePoint(45.005, 6.02)))
        idle()
        assertTrue(vm.state.value.edit!!.modified)
        val decision = vm.decideRevecSave("Trace importée")
        assertTrue(decision is EditSaveDecision.Confirm)
        val notice = bivouacRemovalNotice((decision as EditSaveDecision.Confirm).plan.relocation)
        assertEquals(BivouacRemovalNotice(listOf(1), 0), notice)
    }

    @Test
    fun abandoningAsksOnlyAfterAModificationAndWritesNothing() {
        val vm = vm(handle(), ImmediateRoutingEngine(), origin())
        vm.openRevecResult(result)
        idle()
        assertFalse(needsQuitConfirmation(true, vm.state.value.draft.points.size, vm.state.value.edit!!.modified))
        vm.setLegMode(1, LegMode.TRAILS)
        idle()
        assertTrue(needsQuitConfirmation(true, vm.state.value.draft.points.size, vm.state.value.edit!!.modified))
        // Le ViewModel n'écrit jamais : rien dans la banque, rien dans la session.
        runBlocking {
            assertTrue(com.bivouac.app.data.db.BankedTrackRepository(application).list().isEmpty())
            assertNull(SavedTrackRepository(application).loadLast())
        }
    }

    @Test
    fun withoutAResultToOpenTheScreenHasNothingToShow() {
        val vm = vm(handle(), ImmediateRoutingEngine(), origin())
        idle()
        assertTrue(vm.awaitsRevecResult)
        assertTrue(vm.state.value.draft.points.isEmpty())
    }

    @Test
    fun afterProcessDeathTheSkeletonIsRestoredAndTheOriginReadAgain() {
        val h = handle()
        val first = vm(h, ImmediateRoutingEngine(), origin())
        first.openRevecResult(result)
        idle()
        val moved = RoutePoint(45.011, 6.0)
        first.movePoint(1, moved)
        idle()

        val engine = ImmediateRoutingEngine()
        val source = origin()
        val restored = vm(h, engine, source)
        idle()
        val s = restored.state.value
        assertFalse("rien à attendre : restauré", restored.awaitsRevecResult)
        assertEquals("le squelette restauré prime", listOf(A, moved, C), s.draft.points)
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT), s.draft.legs.map { it.mode })
        assertEquals("le tronçon par les sentiers repasse par BRouter, le droit non", 1, engine.calls)
        assertTrue(s.draft.isComplete)
        assertEquals("trace d'origine relue", 1, source.opened)
        assertEquals(originTrack.points, s.originTrack)
        assertEquals(listOf(originTrack.points[1]), s.edit!!.bivouacs)
        assertTrue("comparé au résultat d'origine", s.edit!!.modified)
        assertEquals("le bilan survit dans le handle", RevecSummaryLine(1, 41.6), s.revecSummary)
    }

    @Test
    fun theOriginComesFromTheSessionOnDiskWhateverItsEntry() = runBlocking {
        SavedTrackRepository(application).save(originTrack, listOf(BivouacPoint("x", 1), BivouacPoint("y", 3)), bankedId = null)
        val origin = SessionRevecOriginSource(application).open()
        assertNotNull(origin)
        assertEquals("Trace importée", origin!!.name)
        assertEquals(listOf(1, 3), origin.bivouacIndices)
        assertEquals(originTrack.points.size, origin.track.points.size)
        SavedTrackRepository(application).clear()
        assertNull("sans session, pas d'origine", SessionRevecOriginSource(application).open())
    }

    @Test
    fun outsideTheResultModeNothingChanges() {
        val creation = RouteCreationViewModel(application, SavedStateHandle(), ImmediateRoutingEngine())
        assertFalse(creation.revecMode)
        assertFalse(creation.awaitsRevecResult)
        val both = SavedStateHandle().apply {
            set(RouteCreationViewModel.ARG_BANKED_ID, "id-1")
            set(RouteCreationViewModel.ARG_REVEC, true)
        }
        assertFalse("la modification d'une entrée l'emporte", vm(both, ImmediateRoutingEngine(), origin()).revecMode)
    }

    // --- Lot I : deux niveaux, le sélecteur ---

    // « Au plus près » : les deux tronçons en ligne droite.
    private val close = RevecVariant(
        level = RevecLevel.CLOSE,
        points = listOf(A, B, C),
        legs = listOf(RevecLeg(LegMode.STRAIGHT, listOf(tp(45.0, 6.0, null), tp(45.01, 6.0, null))), RevecLeg(LegMode.STRAIGHT, bc)),
        summary = RevecSummary(
            chosenAttempt = 2,
            attempts = listOf(RevecAttemptStats(1, 50.0, 2, 100.0, 3, 4, Duration.ZERO), RevecAttemptStats(2, 25.0, 2, 100.0, 3, 4, Duration.ZERO)),
            callCount = 6,
            duration = Duration.ZERO,
        ),
    )

    private val twoLevels = RevecResult.Done(listOf(close, trails), RevecLevel.TRAILS, identityGapMeters = 42.0, callCount = 6, duration = Duration.ZERO)

    @Test
    fun twoVariantsOpenOnTrailsWithTheSelector() {
        val engine = ImmediateRoutingEngine()
        val vm = vm(handle(), engine, origin())
        vm.openRevecResult(twoLevels)
        idle()
        val s = vm.state.value
        assertEquals(RevecLevelChoice(listOf(RevecLevel.CLOSE, RevecLevel.TRAILS), RevecLevel.TRAILS), s.revecChoice)
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT), s.draft.legs.map { it.mode })
        assertEquals(RevecSummaryLine(1, 41.6), s.revecSummary)
        assertFalse("déjà affiché", vm.selectRevecLevel(RevecLevel.TRAILS))
        assertEquals(0, engine.calls)
    }

    @Test
    fun switchingReloadsTheOtherDraftAndItsSummaryWithoutAnyCall() {
        val engine = ImmediateRoutingEngine()
        val vm = vm(handle(), engine, origin())
        vm.openRevecResult(twoLevels)
        idle()
        assertTrue(vm.selectRevecLevel(RevecLevel.CLOSE))
        idle()
        val s = vm.state.value
        assertEquals(listOf(A, B, C), s.draft.points)
        assertEquals(listOf(LegMode.STRAIGHT, LegMode.STRAIGHT), s.draft.legs.map { it.mode })
        assertTrue(s.draft.isComplete)
        assertFalse("pile d'annulation vide", s.canUndo)
        assertFalse("comparé à la variante affichée : pas modifié", s.edit!!.modified)
        assertEquals(RevecSummaryLine(2, 100.0), s.revecSummary)
        assertEquals(RevecLevelChoice(listOf(RevecLevel.CLOSE, RevecLevel.TRAILS), RevecLevel.CLOSE), s.revecChoice)
        assertEquals("trace d'origine gardée", originTrack.points, s.originTrack)
        assertEquals("bivouacs gardés", listOf(originTrack.points[1]), s.edit!!.bivouacs)
        assertEquals("aucun appel à BRouter", 0, engine.calls)
        // Et retour.
        assertTrue(vm.selectRevecLevel(RevecLevel.TRAILS))
        idle()
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT), vm.state.value.draft.legs.map { it.mode })
        assertEquals(RevecSummaryLine(1, 41.6), vm.state.value.revecSummary)
        assertEquals(0, engine.calls)
    }

    @Test
    fun aSingleVariantHasNoSelector() {
        val vm = vm(handle(), ImmediateRoutingEngine(), origin())
        vm.openRevecResult(result)
        idle()
        assertNull(vm.state.value.revecChoice)
        assertFalse(vm.selectRevecLevel(RevecLevel.CLOSE))
    }

    @Test
    fun theSelectorIsAbsentWhileModifiedAndComesBackAfterUndoingEverything() {
        val vm = vm(handle(), ImmediateRoutingEngine(), origin())
        vm.openRevecResult(twoLevels)
        idle()
        assertTrue(vm.selectRevecLevel(RevecLevel.CLOSE))
        idle()
        assertTrue(vm.setLegMode(1, LegMode.TRAILS))
        idle()
        assertNull("modifié et non annulé : pas de choix", vm.state.value.revecChoice)
        assertFalse(vm.selectRevecLevel(RevecLevel.TRAILS))
        assertTrue(vm.undo())
        idle()
        assertFalse(vm.state.value.canUndo)
        assertEquals(RevecLevelChoice(listOf(RevecLevel.CLOSE, RevecLevel.TRAILS), RevecLevel.CLOSE), vm.state.value.revecChoice)
        assertEquals(RevecSummaryLine(2, 100.0), vm.state.value.revecSummary)
        assertTrue(vm.selectRevecLevel(RevecLevel.TRAILS))
        idle()
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT), vm.state.value.draft.legs.map { it.mode })
        assertEquals(RevecLevelChoice(listOf(RevecLevel.CLOSE, RevecLevel.TRAILS), RevecLevel.TRAILS), vm.state.value.revecChoice)
    }

    @Test
    fun savingSavesTheShownLevel() {
        // Sans bivouac : la ligne droite A-B n'a pas de sommet près de celui de la trace d'origine.
        val vm = vm(handle(), ImmediateRoutingEngine(), origin(emptyList()))
        vm.openRevecResult(twoLevels)
        idle()
        assertTrue(vm.selectRevecLevel(RevecLevel.CLOSE))
        idle()
        val decision = vm.decideRevecSave("Au plus près")
        assertTrue(decision is EditSaveDecision.Write)
        val track = (decision as EditSaveDecision.Write).plan.track
        val saved = RouteDraft.fromHikeTrack(track)!!
        assertEquals(listOf(A, B, C), saved.points)
        assertEquals(listOf(LegMode.STRAIGHT, LegMode.STRAIGHT), saved.legs.map { it.mode })
    }

    @Test
    fun afterProcessDeathOnlyTheShownDraftComesBackWithoutSelector() {
        val h = handle()
        val first = vm(h, ImmediateRoutingEngine(), origin())
        first.openRevecResult(twoLevels)
        idle()
        assertTrue(first.selectRevecLevel(RevecLevel.CLOSE))
        idle()

        val engine = ImmediateRoutingEngine()
        val restored = vm(h, engine, origin())
        idle()
        val s = restored.state.value
        assertFalse(restored.awaitsRevecResult)
        assertEquals("le niveau affiché à la mort", listOf(LegMode.STRAIGHT, LegMode.STRAIGHT), s.draft.legs.map { it.mode })
        assertEquals(RevecSummaryLine(2, 100.0), s.revecSummary)
        assertFalse("base de comparaison : la variante affichée", s.edit!!.modified)
        assertNull("l'autre variante est perdue, pas de sélecteur", s.revecChoice)
        assertFalse(restored.selectRevecLevel(RevecLevel.TRAILS))
        assertEquals("deux tronçons droits : aucun appel", 0, engine.calls)
    }
}
