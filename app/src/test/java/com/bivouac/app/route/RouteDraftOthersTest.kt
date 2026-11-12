package com.bivouac.app.route

import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import com.bivouac.app.route.Pts.D
import com.bivouac.app.route.Pts.E
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-258 (lot R1b) : les autres itinéraires d'un tronçon dans le brouillon : calcul d'office, priorité,
 * calcul à la demande, retenir, mode en cours, tronçons proposés, squelette. Faux service piloté à la
 * main ; coordonnées génériques.
 */
class RouteDraftOthersTest {

    private val classic = RouteVariant.CLASSIC
    private val marked = RouteVariant.MARKED
    private val avoid = RouteVariant.AVOID_ROADS
    private val shortest = RouteVariant.SHORTEST

    /** Répond à tout ce qui est en suspens, tour après tour, jusqu'à ce que plus rien n'attende. */
    private fun ControllerHarness.drain(waysOf: (FakeRoutingEngine.Call) -> LegWays? = { null }) {
        run()
        var rounds = 0
        while (engine.pending().isNotEmpty() && rounds++ < 200) {
            engine.pending().forEach { it.succeed(ways = waysOf(it)) }
            run()
        }
    }

    private fun waysByVariant(call: FakeRoutingEngine.Call): LegWays = when (call.variant) {
        RouteVariant.CLASSIC -> ways(2000.0, road = 600.0, marked = 300.0)
        RouteVariant.MARKED -> ways(2100.0, road = 600.0, marked = 900.0, sac = 4, difficult = listOf(DifficultPassage(1, 2, 4, 80.0)))
        RouteVariant.AVOID_ROADS -> ways(2300.0, road = 100.0, marked = 300.0)
        RouteVariant.SHORTEST -> ways(1700.0, road = 600.0, marked = 300.0)
    }

    private fun ControllerHarness.state(i: Int) = draft.legs[i].state as LegState.Computed

    private fun ControllerHarness.signature() = engine.calls.map { Triple(it.from, it.variant, it.maxRunningSeconds) }

    // --- Calcul d'office et ordre des appels ---

    @Test
    fun twoPointsPlacedInARowAreComputedRetainedFirstThenTheOthersLegByLeg() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.run()
        assertEquals("les deux retenus partent aussitôt, sans borne", listOf(Triple(A, classic, null), Triple(B, classic, null)), h.signature())

        h.engine.calls[0].succeed() // AB rendu, BC encore en attente : aucun autre itinéraire ne part
        h.run()
        assertEquals(2, h.engine.calls.size)
        assertEquals(
            "les trois autres du tronçon rendu sont en calcul",
            mapOf(marked to OtherRoute.Computing, avoid to OtherRoute.Computing, shortest to OtherRoute.Computing),
            h.draft.legs[0].others,
        )

        h.engine.calls[1].succeed()
        h.run()
        h.drain()
        assertEquals(
            listOf(
                Triple(A, classic, null), Triple(B, classic, null),
                Triple(A, marked, 5), Triple(A, avoid, 5), Triple(A, shortest, 5),
                Triple(B, marked, 5), Triple(B, avoid, 5), Triple(B, shortest, 5),
            ),
            h.signature(),
        )
        assertTrue(h.engine.calls.drop(2).all { it.markedLevel == MarkedLevel.DEFAULT })
        assertTrue(h.draft.legs.all { leg -> leg.others.values.all { it is OtherRoute.Ready } && leg.others.size == 3 })
        assertEquals(OTHER_ROUTE_MAX_SECONDS, 5)
    }

    @Test
    fun aRetainedLegWaitingGoesBeforeTheOthersOfAnOlderLeg() {
        // AB retenu rendu, son premier autre en vol, puis un point posé.
        val g = ControllerHarness()
        g.controller.addPoint(A)
        g.controller.addPoint(B)
        g.run()
        g.engine.calls[0].succeed()
        g.run()
        assertEquals(listOf(Triple(A, classic, null), Triple(A, marked, 5)), g.signature())
        g.controller.addPoint(C)
        g.run()
        assertEquals("le retenu BC est parti, derrière celui qui est en vol", Triple(B, classic, null), g.signature().last())
        g.engine.calls[1].succeed() // l'autre en vol est rendu
        g.run()
        assertEquals("rien d'autre ne part tant que BC attend", 3, g.engine.calls.size)
        g.engine.calls[2].succeed()
        g.run()
        assertEquals("puis les autres de AB, le plus ancien", Triple(A, avoid, 5), g.signature().last())
    }

    @Test
    fun anOtherRouteThatFailsOrTimesOutIsUnavailableAndTheLegStaysComputed() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        h.controller.addPoint(B)
        h.run()
        h.engine.calls[0].succeed()
        h.run()
        h.engine.calls[1].fail(RoutingResult.OtherError("timeout")) // Préférer le balisé hors délai
        h.run()
        h.engine.calls[2].fail(RoutingResult.NotInstalled) // Éviter les routes : refus
        h.run()
        h.engine.calls[3].succeed()
        h.run()
        val leg = h.draft.legs.single()
        assertTrue(leg.state is LegState.Computed)
        assertEquals(OtherRoute.Unavailable, leg.others[marked])
        assertEquals(OtherRoute.Unavailable, leg.others[avoid])
        assertTrue(leg.others[shortest] is OtherRoute.Ready)
        assertEquals("aucune relance d'elle-même", 4, h.engine.calls.size)
        h.run()
        assertEquals(4, h.engine.calls.size)
    }

    @Test
    fun noOtherRoutesForAStraightLegOrForALegWhoseRetainedRouteFailed() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.controller.setLegMode(1, LegMode.STRAIGHT)
        h.run()
        h.engine.calls[0].fail(RoutingResult.MissingTile("E5_N45"))
        h.drain()
        assertEquals("seul le retenu du premier tronçon a appelé le service", 1, h.engine.calls.size)
        assertTrue(h.draft.legs.all { it.others.isEmpty() })
        assertTrue(h.draft.legs[1].state is LegState.Computed)

        assertTrue(h.controller.retryFailedLegs())
        h.drain()
        assertTrue("relancé : ses autres itinéraires se calculent, tronçon créé par une action", h.draft.legs[0].others.size == 3)
        assertTrue(h.draft.legs[1].others.isEmpty())
    }

    // --- Anti-obsolescence ---

    @Test
    fun aResultForALegNoLongerThereIsDroppedAndItsCallIsCancelled() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        h.controller.addPoint(B)
        h.run()
        h.engine.calls[0].succeed()
        h.run()
        val staleId = h.draft.legs.single().id
        val inFlight = h.engine.calls[1]
        h.controller.movePoint(1, C) // tronçon neuf, d'id neuf : l'ancien n'est plus là
        h.run()
        assertTrue("l'appel dont le tronçon a disparu est annulé", inFlight.cancelled)
        val before = h.draft
        h.controller.applyOtherResult(staleId, marked, RoutingResult.Success(FakeRoutingEngine.geometry(A, B, 1.0, 2.0, marked)))
        assertSame("seconde protection, par l'id", before, h.draft)
    }

    @Test
    fun anOtherRouteCompletedAfterALaterActionIsInTheUndoneStateWithoutRecomputing() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        h.controller.addPoint(B)
        h.run()
        h.engine.calls[0].succeed()
        h.run()
        val inFlight = h.engine.calls[1] // AB, Préférer le balisé
        h.controller.addPoint(C) // AB reste là : l'appel en vol continue, l'état empilé le contient
        h.run()
        assertFalse(inFlight.cancelled)
        inFlight.succeed(ways = waysByVariant(inFlight))
        h.run()
        assertTrue(h.draft.legs[0].others[marked] is OtherRoute.Ready)

        h.controller.undo()
        assertTrue("l'état d'avant porte le résultat", h.draft.legs.single().others[marked] is OtherRoute.Ready)
        h.drain()
        assertEquals("aucun recalcul de Préférer le balisé", 1, h.engine.calls.count { it.from == A && it.variant == marked })
    }

    // --- Retenir ---

    private fun readyDraft(vararg points: RoutePoint): ControllerHarness {
        val h = ControllerHarness()
        points.forEach { h.controller.addPoint(it) }
        h.drain(::waysByVariant)
        return h
    }

    @Test
    fun retainingSwapsTrackMeasuresAndPassagesWithoutACallAndUndoGivesEverythingBack() {
        val h = readyDraft(A, B, C)
        val before = h.draft
        val callsBefore = h.engine.calls.size
        val old = h.state(0)
        val other = before.legs[0].others[marked] as OtherRoute.Ready

        assertTrue(h.controller.retain(0, marked))
        h.run()
        assertEquals("aucun appel", callsBefore, h.engine.calls.size)
        val now = h.state(0)
        assertEquals(marked, now.variant)
        assertEquals(other.points, now.points)
        assertEquals(other.measures, now.measures)
        assertEquals(listOf(DifficultPassage(1, 2, 4, 80.0)), now.difficult)
        val back = h.draft.legs[0].others[classic] as OtherRoute.Ready
        assertEquals(old.points, back.points)
        assertEquals(old.measures, back.measures)
        assertFalse("l'itinéraire retenu n'est jamais parmi les autres", marked in h.draft.legs[0].others)
        assertEquals(3, h.draft.legs[0].others.size)
        assertEquals(marked, h.draft.currentVariant)
        assertEquals(marked, h.draft.skeleton().variants[0])
        assertSame("l'autre tronçon n'est pas touché", before.legs[1], h.draft.legs[1])

        assertTrue(h.controller.undo())
        assertEquals(before, h.draft)
        assertEquals(classic, h.draft.currentVariant)
        assertEquals(old, h.state(0))
    }

    @Test
    fun retainingIsRefusedWhenNothingChangesOrTheRouteIsNotReady() {
        val h = ControllerHarness()
        listOf(A, B).forEach { h.controller.addPoint(it) }
        h.run()
        assertFalse("tronçon en calcul", h.controller.retain(0, marked))
        h.engine.calls[0].succeed()
        h.run()
        assertFalse("pas encore prêt", h.controller.retain(0, marked))
        h.drain()
        val depth = h.controller.canUndo.value
        assertFalse("déjà retenu", h.controller.retain(0, classic))
        assertFalse(h.controller.retain(3, marked))
        assertEquals(depth, h.controller.canUndo.value)
        val g = ControllerHarness()
        listOf(A, B).forEach { g.controller.addPoint(it) }
        g.controller.setLegMode(0, LegMode.STRAIGHT)
        g.drain()
        assertFalse("tronçon droit", g.controller.retain(0, marked))
    }

    @Test
    fun retainingARouteWhoseEndsDifferSnapsThePointsAndRenewsTheStraightNeighbour() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.controller.setLegMode(1, LegMode.STRAIGHT)
        h.run()
        h.engine.calls[0].succeed()
        h.run()
        // Préférer le balisé de AB rendu accroché à 33 m de B (0,0003 degré de latitude).
        val snappedB = RoutePoint(B.latitude + 0.0003, B.longitude)
        h.engine.calls[1].succeedSnapped(A, snappedB)
        h.drain()
        h.run()
        val straightBefore = h.draft.legs[1]
        val pointsBefore = h.draft.points

        assertTrue(h.controller.retain(0, marked))
        assertEquals(snappedB, h.draft.points[1])
        assertEquals(A, h.draft.points[0])
        assertNotEquals("le tronçon droit voisin repart sous un id neuf", straightBefore.id, h.draft.legs[1].id)
        assertEquals(LegState.Computing, h.draft.legs[1].state)
        h.run()
        h.drain()
        assertTrue(h.draft.isComplete)
        assertEquals("le tronçon droit repart de la position recalée", snappedB.latitude, h.state(1).points.first().latitude, 1e-12)

        assertTrue(h.controller.undo())
        assertEquals(pointsBefore, h.draft.points)
        assertEquals(straightBefore.id, h.draft.legs[1].id)
    }

    @Test
    fun aRoutedNeighbourKeepsItsGeometryWhenTheRetainedEndDiffers() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.run()
        h.engine.calls[0].succeed()
        h.engine.calls[1].succeed()
        h.run()
        val snappedB = RoutePoint(B.latitude + 0.0003, B.longitude)
        h.engine.calls[2].succeedSnapped(A, snappedB)
        h.drain()
        val neighbour = h.draft.legs[1]
        assertTrue(h.controller.retain(0, marked))
        assertEquals(snappedB, h.draft.points[1])
        assertSame("ni recalculé ni remplacé", neighbour, h.draft.legs[1])
        assertTrue(h.draft.legs[1].state is LegState.Computed)
    }

    // --- Mode en cours ---

    @Test
    fun theCurrentVariantFollowsTheRetainedRoutesAndIsTakenByTheLegsItCreates() {
        val h = readyDraft(A, B, C, D)
        assertEquals(classic, h.draft.currentVariant)
        assertTrue(h.controller.retain(0, marked))
        assertTrue(h.controller.retain(1, avoid))
        assertEquals(avoid, h.draft.currentVariant)

        // Un point posé à la fin.
        h.controller.addPoint(E)
        h.run()
        assertEquals(avoid, h.engine.calls.last { it.maxRunningSeconds == null }.variant)
        assertEquals(avoid, h.draft.legs.last().variant)
        h.drain(::waysByVariant)
        assertEquals(setOf(classic, marked, shortest), h.draft.legs.last().others.keys)

        // Une boucle fermée.
        h.controller.closeLoop()
        h.run()
        assertEquals(avoid, h.engine.calls.last { it.maxRunningSeconds == null }.variant)
        h.drain(::waysByVariant)
        h.controller.undo()
        h.drain(::waysByVariant)

        // Un point déplacé garde l'itinéraire de chaque voisin.
        h.controller.movePoint(1, E)
        assertEquals(listOf(marked, avoid), h.draft.legs.take(2).map { it.variant })
        assertEquals(avoid, h.draft.currentVariant)
        h.drain(::waysByVariant)
        assertEquals(listOf(marked, avoid), h.draft.legs.take(2).map { it.variant })
        h.controller.undo()
        h.drain(::waysByVariant)

        // Un point inséré donne deux tronçons de l'itinéraire du tronçon coupé.
        h.controller.insertPoint(0, E)
        assertEquals(listOf(marked, marked), h.draft.legs.take(2).map { it.variant })
        h.controller.undo()
        h.drain(::waysByVariant)

        // Deux tronçons fondus par une suppression : le mode en cours.
        h.controller.deletePoint(2)
        h.run()
        assertEquals(avoid, h.draft.legs[1].variant)
        assertEquals(avoid, h.engine.calls.last { it.maxRunningSeconds == null }.variant)
        h.drain(::waysByVariant)
        h.controller.undo()
        h.drain(::waysByVariant)

        // Retour d'une ligne droite aux sentiers.
        h.controller.setLegMode(0, LegMode.STRAIGHT)
        assertEquals(classic, h.draft.legs[0].variant)
        h.drain(::waysByVariant)
        h.controller.setLegMode(0, LegMode.TRAILS)
        h.run()
        assertEquals(avoid, h.draft.legs[0].variant)
        assertEquals(avoid, h.engine.calls.last { it.maxRunningSeconds == null }.variant)
    }

    @Test
    fun undoGivesBackTheCurrentVariantOfTheStateBefore() {
        val h = readyDraft(A, B, C)
        h.controller.retain(0, shortest)
        assertEquals(shortest, h.draft.currentVariant)
        h.controller.undo()
        assertEquals(classic, h.draft.currentVariant)
    }

    // --- Tronçons proposés ---

    private fun ControllerHarness.proposed() = draft.proposedLegIndices

    @Test
    fun proposedLegsAreTheOnesTheLastActionCreated() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        assertEquals(emptyList<Int>(), h.proposed())
        h.controller.addPoint(B)
        assertEquals(listOf(0), h.proposed())
        h.drain(::waysByVariant)
        h.controller.addPoint(C)
        assertEquals("l'action suivante remplace", listOf(1), h.proposed())
        h.drain(::waysByVariant)
        h.controller.addPoint(D)
        h.drain(::waysByVariant)

        h.controller.retain(2, marked)
        assertEquals("retenir laisse le tronçon proposé", listOf(2), h.proposed())
        h.controller.retain(0, marked)
        assertEquals("même un tronçon qui n'est pas le proposé : la liste ne change pas", listOf(2), h.proposed())

        h.controller.undo()
        h.controller.undo()
        assertEquals("annuler rend ceux de l'état d'avant", listOf(2), h.proposed())
        h.controller.undo()
        assertEquals(listOf(1), h.proposed())

        h.controller.movePoint(1, E)
        assertEquals("déplacer : les deux voisins", listOf(0, 1), h.proposed())
        h.controller.undo()
        h.controller.insertPoint(1, E)
        assertEquals(listOf(1, 2), h.proposed())
        h.controller.undo()
        h.controller.deletePoint(1)
        assertEquals("deux tronçons fondus en un", listOf(0), h.proposed())
        h.controller.undo()
        h.controller.deletePoint(2)
        assertEquals("extrémité : rien de créé", emptyList<Int>(), h.proposed())
        h.controller.undo()
        h.controller.setLegMode(0, LegMode.STRAIGHT)
        assertEquals("un tronçon droit n'est pas proposé", emptyList<Int>(), h.proposed())
        h.controller.setLegMode(0, LegMode.TRAILS)
        assertEquals(listOf(0), h.proposed())
    }

    @Test
    fun noProposedLegsAfterLoadOrRestore() {
        val h = ControllerHarness()
        listOf(A, B).forEach { h.controller.addPoint(it) }
        h.drain()
        assertEquals(listOf(0), h.proposed())
        assertTrue(h.controller.load(h.draft))
        assertEquals(emptyList<Int>(), h.proposed())

        h.controller.addPoint(C)
        assertEquals(listOf(1), h.proposed())
        h.controller.restore(h.draft.skeleton())
        assertEquals(emptyList<Int>(), h.proposed())
    }

    // --- Calcul à la demande ---

    private fun fileDraft(variant: RouteVariant = classic, difficult: List<DifficultPassage> = emptyList()): RouteDraft {
        val geometry = FakeRoutingEngine.geometry(A, B, 1000.0, 1100.0, variant)
        return RouteDraft(listOf(A, B), listOf(RouteLeg(1, LegMode.TRAILS, LegState.Computed(geometry, variant, null, difficult))))
    }

    @Test
    fun aLegReadFromAFileHasNoOtherRoutesUntilAskedThenOwnMeasuresAreRecomputedToo() {
        val h = ControllerHarness()
        val passage = DifficultPassage(1, 2, 5, 60.0)
        assertTrue(h.controller.load(fileDraft(difficult = listOf(passage))))
        h.drain()
        assertTrue(h.engine.calls.isEmpty())
        assertTrue(h.draft.legs.single().others.isEmpty())
        val track = h.state(0).points

        assertTrue(h.controller.requestOthers(0))
        assertFalse("pas une action : rien d'empilé", h.controller.canUndo.value)
        assertFalse("déjà demandé", h.controller.requestOthers(0))
        h.run()
        assertEquals("son propre itinéraire d'abord", Triple(A, classic, 5), h.signature().single())
        h.drain(::waysByVariant)
        assertEquals(
            listOf(Triple(A, classic, 5), Triple(A, marked, 5), Triple(A, avoid, 5), Triple(A, shortest, 5)),
            h.signature(),
        )
        val state = h.state(0)
        assertEquals("le tracé du fichier n'est pas remplacé", track, state.points)
        assertEquals("mêmes tracés à 10 m : les mesures sont données", waysByVariant(h.engine.calls[0]).measures, state.measures)
        assertEquals(listOf(passage), state.difficult)
        assertEquals(3, h.draft.legs[0].others.size)
        assertFalse(h.controller.canUndo.value)
    }

    @Test
    fun ifTheRecomputedOwnRouteDiffersFromTheFileTheTrackStaysAndTheMeasuresAreDiscarded() {
        val h = ControllerHarness()
        h.controller.load(fileDraft(variant = marked))
        val track = h.state(0).points
        h.controller.requestOthers(0)
        h.run()
        val own = h.engine.calls.single()
        assertEquals(marked, own.variant)
        own.succeedShaped(classic, ways(2000.0, road = 10.0, marked = 5.0)) // un autre tracé que celui du fichier
        h.drain()
        val state = h.state(0)
        assertSame(track, state.points)
        assertNull("des mesures d'un autre tracé ne sont pas posées", state.measures)
        assertEquals(setOf(classic, avoid, shortest), h.draft.legs[0].others.keys)
        assertTrue(h.draft.legs[0].others.values.all { it is OtherRoute.Ready })
    }

    @Test
    fun aRestoredLegComputesItsOwnVariantAndNoOthersUntilAsked() {
        val h = ControllerHarness()
        val skeleton = RouteSkeleton(listOf(A, B, C), listOf(LegMode.TRAILS, LegMode.TRAILS), listOf(marked, shortest), avoid)
        h.controller.restore(skeleton)
        h.drain()
        assertEquals(listOf(Triple(A, marked, null), Triple(B, shortest, null)), h.signature())
        assertEquals(listOf(marked, shortest), h.draft.legs.map { (it.state as LegState.Computed).variant })
        assertTrue(h.draft.legs.all { it.others.isEmpty() })
        assertEquals(avoid, h.draft.currentVariant)
        assertFalse(h.controller.canUndo.value)
    }

    // --- Squelette ---

    @Test
    fun skeletonVersion2RoundTripsAndVersion1IsReadAsAllClassic() {
        val s = RouteSkeleton(listOf(A, B, C, D), listOf(LegMode.TRAILS, LegMode.STRAIGHT, LegMode.TRAILS), listOf(marked, classic, shortest), avoid)
        val bytes = s.encode()
        assertEquals(2, bytes[0].toInt())
        assertEquals(5 + 16 * 4 + 3 + 3 + 1, bytes.size)
        assertEquals(s, RouteSkeleton.decode(bytes))
        assertNull("version inconnue", RouteSkeleton.decode(bytes.copyOf().also { it[0] = 3 }))
        assertNull("itinéraire inconnu", RouteSkeleton.decode(bytes.copyOf().also { it[it.size - 1] = 9 }))
        assertNull("tronquée", RouteSkeleton.decode(bytes.copyOf(bytes.size - 1)))

        val v1 = ByteArrayOutputStream().also { b ->
            DataOutputStream(b).use { out ->
                out.writeByte(1)
                out.writeInt(3)
                listOf(A, B, C).forEach {
                    out.writeDouble(it.latitude)
                    out.writeDouble(it.longitude)
                }
                out.writeByte(LegMode.TRAILS.ordinal)
                out.writeByte(LegMode.STRAIGHT.ordinal)
            }
        }.toByteArray()
        val old = RouteSkeleton.decode(v1)
        assertNotNull(old)
        assertEquals(listOf(A, B, C), old!!.points)
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT), old.modes)
        assertEquals(listOf(classic, classic), old.variants)
        assertEquals(classic, old.currentVariant)
    }

    @Test
    fun theDraftSkeletonCarriesEachLegVariantAndTheCurrentVariantButTheCurrentOneIsNotARouteChange() {
        val h = readyDraft(A, B, C)
        val base = h.draft.skeleton()
        h.controller.retain(1, marked)
        h.controller.retain(0, avoid)
        val s = h.draft.skeleton()
        assertEquals(listOf(avoid, marked), s.variants)
        assertEquals(avoid, s.currentVariant)
        assertTrue("retenir un autre itinéraire est une modification", isRealChange(h.draft, base))

        h.controller.undo()
        h.controller.undo()
        assertFalse("annulé : plus une modification", isRealChange(h.draft, base))

        // Le mode en cours seul ne change pas le parcours.
        assertTrue(base.copy(currentVariant = shortest).sameRoute(base))
        assertFalse(isRealChange(h.draft, base.copy(currentVariant = shortest)))
    }

    @Test
    fun restoringFromTheDraftSkeletonRecomputesEachLegInItsVariant() {
        val h = readyDraft(A, B, C)
        h.controller.retain(0, marked)
        h.controller.retain(1, shortest)
        val bytes = h.draft.skeleton().encode()

        val after = ControllerHarness()
        after.controller.restore(RouteSkeleton.decode(bytes)!!)
        after.drain()
        assertEquals(listOf(marked, shortest), after.engine.calls.map { it.variant })
        assertEquals(shortest, after.draft.currentVariant)
    }
}
