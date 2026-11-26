package com.bivouac.app.route

import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import com.bivouac.app.route.Pts.D
import com.bivouac.app.route.Pts.E
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-23 : actions du brouillon, leur annulation, et l'anti-obsolescence des calculs. Le faux
 * service ne répond que quand le test le décide ; le répartiteur n'avance que sur [ControllerHarness.run].
 */
class RouteDraftControllerTest {

    private fun computed(d: RouteDraft) = d.legs.map { it.state is LegState.Computed }

    // --- Poser, annuler ---

    @Test
    fun undoRemovesTheVeryFirstPoint() {
        val h = ControllerHarness()
        assertFalse(h.controller.canUndo.value)
        h.controller.addPoint(A)
        h.run()
        assertEquals(listOf(A), h.draft.points)
        assertTrue(h.draft.legs.isEmpty())
        assertTrue("un seul point : aucun calcul", h.engine.calls.isEmpty())
        assertTrue(h.controller.canUndo.value)

        assertTrue(h.controller.undo())
        assertEquals(RouteDraft.EMPTY, h.draft)
        assertFalse(h.controller.canUndo.value)
        assertFalse("pile vide : rien à annuler", h.controller.undo())
    }

    @Test
    fun secondPointCreatesATrailsLegComputedOnce() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        h.controller.addPoint(B)
        assertEquals(LegState.Computing, h.draft.legs.single().state)
        h.run()
        val call = h.engine.calls.single()
        assertEquals(A, call.from)
        assertEquals(B, call.to)
        call.succeed()
        h.run()
        assertEquals(listOf(true), computed(h.draft))
        assertEquals(LegMode.TRAILS, h.draft.legs.single().mode)

        h.controller.undo()
        assertEquals(listOf(A), h.draft.points)
        assertTrue(h.draft.legs.isEmpty())
    }

    @Test
    fun undoRestoresComputedGeometryWithoutRecomputing() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.succeedAll()
        val before = h.draft
        val callsBefore = h.engine.retainedCalls.size

        h.controller.movePoint(1, E)
        h.succeedAll()
        h.controller.undo()
        h.run()

        assertEquals(before, h.draft)
        assertEquals("annuler un déplacement ne recalcule rien", callsBefore + 2, h.engine.retainedCalls.size)
    }

    // --- Insérer ---

    @Test
    fun insertSplitsOnlyTheTouchedLeg() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.succeedAll()
        val untouched = h.draft.legs[1]
        val callsBefore = h.engine.calls.size

        assertTrue(h.controller.insertPoint(0, E))
        assertEquals(listOf(A, E, B, C), h.draft.points)
        assertEquals(LegState.Computing, h.draft.legs[0].state)
        assertEquals(LegState.Computing, h.draft.legs[1].state)
        assertSame("le tronçon non touché est conservé tel quel", untouched, h.draft.legs[2])
        h.run()
        val newCalls = h.engine.calls.drop(callsBefore)
        assertEquals(listOf(A to E, E to B), newCalls.map { it.from to it.to })
        h.succeedAll()
        assertEquals(listOf(true, true, true), computed(h.draft))

        h.controller.undo()
        assertEquals(listOf(A, B, C), h.draft.points)
        assertEquals(listOf(true, true), computed(h.draft))
        assertFalse(h.controller.insertPoint(5, E))
    }

    @Test
    fun insertIntoAStraightLegKeepsStraightOnBothHalves() {
        // Q44, décision de Seb du 07/11 : un point inséré dans un tronçon droit donne deux tronçons droits.
        val h = ControllerHarness()
        listOf(A, B).forEach { h.controller.addPoint(it) }
        h.controller.setLegMode(0, LegMode.STRAIGHT)
        h.controller.insertPoint(0, E)
        assertEquals(listOf(LegMode.STRAIGHT, LegMode.STRAIGHT), h.draft.legs.map { it.mode })
    }

    // --- Déplacer ---

    @Test
    fun moveRecomputesOnlyTheTwoNeighbourLegsAndKeepsTheirModes() {
        val h = ControllerHarness()
        listOf(A, B, C, D).forEach { h.controller.addPoint(it) }
        h.succeedAll()
        h.controller.setLegMode(1, LegMode.STRAIGHT)
        h.succeedAll()
        val first = h.draft.legs[0]
        val callsBefore = h.engine.calls.size

        assertTrue(h.controller.movePoint(2, E))
        assertSame(first, h.draft.legs[0])
        h.run()
        val newCalls = h.engine.calls.drop(callsBefore)
        // Lot F1 : le tronçon droit B-E se construit sans BRouter ; seul E-D l'appelle.
        assertEquals(listOf(E to D), newCalls.map { it.from to it.to })
        assertTrue(h.draft.legs[1].state is LegState.Computed)
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT, LegMode.TRAILS), h.draft.legs.map { it.mode })

        assertFalse("même place : refusé, rien empilé", h.controller.movePoint(2, E))
        h.controller.undo()
        assertEquals(listOf(A, B, C, D), h.draft.points)
    }

    @Test
    fun moveFirstAndLastPointTouchOneLegEach() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.succeedAll()
        val n = h.engine.calls.size
        h.controller.movePoint(0, E)
        h.run()
        assertEquals(listOf(E to B), h.engine.calls.drop(n).map { it.from to it.to })
        h.succeedAll()
        val m = h.engine.calls.size
        h.controller.movePoint(2, D)
        h.run()
        assertEquals(listOf(B to D), h.engine.calls.drop(m).map { it.from to it.to })
    }

    // --- Supprimer ---

    @Test
    fun deletingAnInteriorPointMergesItsLegsIntoOneTrailsLeg() {
        val h = ControllerHarness()
        listOf(A, B, C, D).forEach { h.controller.addPoint(it) }
        h.controller.setLegMode(0, LegMode.STRAIGHT)
        h.controller.setLegMode(1, LegMode.STRAIGHT)
        h.succeedAll()
        val last = h.draft.legs[2]
        val n = h.engine.calls.size

        assertTrue(h.controller.deletePoint(1))
        assertEquals(listOf(A, C, D), h.draft.points)
        assertEquals("le tronçon fusionné passe par les sentiers", LegMode.TRAILS, h.draft.legs[0].mode)
        assertEquals(LegState.Computing, h.draft.legs[0].state)
        assertSame(last, h.draft.legs[1])
        h.run()
        assertEquals(listOf(A to C), h.engine.calls.drop(n).map { it.from to it.to })

        h.controller.undo()
        assertEquals(listOf(A, B, C, D), h.draft.points)
        assertEquals(listOf(LegMode.STRAIGHT, LegMode.STRAIGHT, LegMode.TRAILS), h.draft.legs.map { it.mode })
        assertEquals(listOf(true, true, true), computed(h.draft))
    }

    @Test
    fun deletingAnEndPointDropsItsLegWithoutAnyComputation() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.succeedAll()
        val n = h.engine.calls.size
        h.controller.deletePoint(0)
        assertEquals(listOf(B, C), h.draft.points)
        h.controller.deletePoint(1)
        assertEquals(listOf(B), h.draft.points)
        assertTrue(h.draft.legs.isEmpty())
        h.controller.deletePoint(0)
        assertEquals(RouteDraft.EMPTY, h.draft)
        h.run()
        assertEquals(n, h.engine.calls.size)
        assertFalse(h.controller.deletePoint(0))
        h.controller.undo()
        h.controller.undo()
        h.controller.undo()
        assertEquals(listOf(A, B, C), h.draft.points)
    }

    // --- Ligne droite, sentiers ---

    @Test
    fun straightThenBackToTrails() {
        val h = ControllerHarness()
        listOf(A, B).forEach { h.controller.addPoint(it) }
        h.succeedAll()

        val callsBefore = h.engine.calls.size
        assertTrue(h.controller.setLegMode(0, LegMode.STRAIGHT))
        h.run()
        // Lot F1 : construit dans l'app, un point tous les 30 m (A-B : environ 1 112 m, 38 intervalles).
        assertEquals("aucun appel à BRouter", callsBefore, h.engine.calls.size)
        val straightPoints = (h.draft.legs[0].state as LegState.Computed).points.size
        assertEquals(39, straightPoints)
        assertFalse("déjà en ligne droite : refusé", h.controller.setLegMode(0, LegMode.STRAIGHT))

        assertTrue(h.controller.setLegMode(0, LegMode.TRAILS))
        h.run()
        assertEquals(callsBefore + 1, h.engine.calls.size)
        h.succeedAll()
        assertEquals(LegMode.TRAILS, h.draft.legs[0].mode)
        assertEquals(3, (h.draft.legs[0].state as LegState.Computed).points.size)

        h.controller.undo()
        assertEquals(LegMode.STRAIGHT, h.draft.legs[0].mode)
        assertEquals(straightPoints, (h.draft.legs[0].state as LegState.Computed).points.size)
        h.controller.undo()
        assertEquals(LegMode.TRAILS, h.draft.legs[0].mode)
    }

    // --- Boucle ---

    @Test
    fun closeLoopSnapsExactlyOnTheStartFromTheThirdPointAndUndoes() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        assertFalse("le point qui ferme serait le 2e", h.controller.closeLoop())
        h.controller.addPoint(B)
        assertTrue(h.draft.canCloseLoop)
        assertTrue(h.controller.closeLoop())
        assertEquals(listOf(A, B, A), h.draft.points)
        assertTrue(h.draft.isLoop)
        assertFalse("déjà fermée", h.controller.closeLoop())
        h.run()
        assertEquals(B to A, h.engine.calls.last().let { it.from to it.to })

        h.controller.undo()
        assertEquals(listOf(A, B), h.draft.points)
        assertFalse(h.draft.isLoop)
    }

    // --- Boucle fermée : un seul point départ-arrivée (Q45), pas de prolongement (Q46) ---

    private fun closedLoop(): ControllerHarness {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.controller.closeLoop()
        h.succeedAll()
        assertTrue(h.draft.isLoop)
        return h
    }

    @Test
    fun addPointIsRefusedOnAClosedLoopAndPushesNothing() {
        val h = closedLoop()
        val before = h.draft
        assertFalse(h.controller.addPoint(E))
        assertEquals(before, h.draft)
        h.controller.undo() // annule la fermeture, pas une pose refusée
        assertEquals(listOf(A, B, C), h.draft.points)
        assertTrue("rouverte : on peut prolonger", h.controller.addPoint(E))
    }

    @Test
    fun movingTheStartOrTheEndOfALoopMovesBothAndKeepsItClosed() {
        for (index in listOf(0, 3)) {
            val h = closedLoop()
            val middle = h.draft.legs[1]
            val n = h.engine.calls.size
            assertTrue(h.controller.movePoint(index, E))
            assertEquals(listOf(E, B, C, E), h.draft.points)
            assertTrue(h.draft.isLoop)
            assertSame("le tronçon du milieu est conservé", middle, h.draft.legs[1])
            h.run()
            assertEquals(
                "premier et dernier tronçons recalculés, rien d'autre",
                listOf(E to B, C to E),
                h.engine.calls.drop(n).map { it.from to it.to },
            )
            h.succeedAll()
            assertEquals(listOf(true, true, true), computed(h.draft))

            h.controller.undo() // une seule annulation défait tout le déplacement
            assertEquals(listOf(A, B, C, A), h.draft.points)
            assertTrue(h.draft.isLoop)
            assertEquals(listOf(true, true, true), computed(h.draft))
        }
    }

    @Test
    fun movingAnInteriorPointOfALoopTouchesOnlyItsTwoLegs() {
        val h = closedLoop()
        val n = h.engine.calls.size
        assertTrue(h.controller.movePoint(1, E))
        assertEquals(listOf(A, E, C, A), h.draft.points)
        h.run()
        assertEquals(listOf(A to E, E to C), h.engine.calls.drop(n).map { it.from to it.to })
    }

    @Test
    fun deletingTheStartOrTheEndOfALoopRemovesTheClosingPointAndReopensIt() {
        for (index in listOf(0, 3)) {
            val h = closedLoop()
            val n = h.engine.calls.size
            assertTrue(h.controller.deletePoint(index))
            assertEquals(listOf(A, B, C), h.draft.points)
            assertFalse(h.draft.isLoop)
            assertEquals(listOf(true, true), computed(h.draft))
            h.run()
            assertEquals("aucun calcul : le tronçon de fermeture disparaît", n, h.engine.calls.size)

            h.controller.undo()
            assertEquals(listOf(A, B, C, A), h.draft.points)
            assertTrue(h.draft.isLoop)
        }
    }

    // --- Obsolescence ---

    @Test
    fun undoDuringComputationNeverWritesTheResult() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        h.controller.addPoint(B)
        h.run()
        val slow = h.engine.calls.single()

        h.controller.undo()
        h.run()
        assertTrue("le calcul abandonné est annulé", slow.cancelled)
        slow.succeed()
        h.run()
        assertEquals(listOf(A), h.draft.points)
        assertTrue(h.draft.legs.isEmpty())

        // Le même tronçon reposé est un tronçon neuf, calculé à part.
        h.controller.addPoint(B)
        h.run()
        assertEquals(2, h.engine.calls.size)
        assertEquals(LegState.Computing, h.draft.legs.single().state)
    }

    @Test
    fun moveDuringComputationNeverWritesTheOldResult() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        h.controller.addPoint(B)
        h.run()
        val old = h.engine.calls.single()

        h.controller.movePoint(1, C)
        h.run()
        val fresh = h.engine.calls.last()
        assertEquals(A to C, fresh.from to fresh.to)
        assertTrue(old.cancelled)

        // Le nouveau répond d'abord, l'ancien ensuite : l'ancien ne doit rien écraser.
        fresh.succeed(elevationTo = 1500.0)
        h.run()
        old.succeed(elevationTo = 9999.0)
        h.run()
        val pts = (h.draft.legs.single().state as LegState.Computed).points
        assertEquals(C.latitude, pts.last().latitude, 0.0)
        assertEquals(1500.0, pts.last().elevationMeters!!, 0.0)
    }

    @Test
    fun twoQuickPosesEachReceiveTheirOwnResultWhateverTheOrder() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        h.controller.addPoint(B)
        h.controller.addPoint(C)
        h.run()
        val (ab, bc) = h.engine.calls
        bc.succeed(elevationTo = 1300.0)
        h.run()
        assertEquals(listOf(false, true), computed(h.draft))
        ab.succeed(elevationTo = 1200.0)
        h.run()
        val legs = h.draft.legs.map { (it.state as LegState.Computed).points }
        assertEquals(B.latitude, legs[0].last().latitude, 0.0)
        assertEquals(C.longitude, legs[1].last().longitude, 0.0)
    }

    @Test
    fun aResultForALegNoLongerInTheDraftIsRejectedByItsId() {
        // Seconde protection, indépendante de l'annulation : le contrôle par id.
        val h = ControllerHarness()
        h.controller.addPoint(A)
        h.controller.addPoint(B)
        h.run()
        val staleId = h.draft.legs.single().id
        h.controller.movePoint(1, C)
        val before = h.draft
        h.controller.applyResult(staleId, RoutingResult.Success(FakeRoutingEngine.geometry(A, B, 1.0, 2.0)))
        assertSame(before, h.draft)
    }

    @Test
    fun aLegCompletedAfterALaterActionIsNotRecomputedOnUndo() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        h.controller.addPoint(B)
        h.run()
        val ab = h.engine.calls.single()
        h.controller.addPoint(C) // AB toujours en calcul au moment où l'état est empilé
        h.run()
        ab.succeed()
        h.run()
        h.controller.undo()
        h.run()
        assertEquals(listOf(true), computed(h.draft))
        assertEquals("AB et BC seulement", 2, h.engine.retainedCalls.size)
    }

    // --- Échecs ---

    @Test
    fun aFailedLegKeepsItsRefusalAndCanBeRetried() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        h.controller.addPoint(B)
        h.run()
        h.engine.calls.single().fail(RoutingResult.MissingTile("E5_N45"))
        h.run()
        assertEquals(LegState.Failed(RoutingResult.MissingTile("E5_N45")), h.draft.legs.single().state)
        assertEquals(null, h.draft.toHikeTrack("x"))

        assertTrue(h.controller.retryFailedLegs())
        assertEquals(LegState.Computing, h.draft.legs.single().state)
        h.succeedAll()
        assertEquals(listOf(true), computed(h.draft))
        assertFalse(h.controller.retryFailedLegs())
    }

    // --- Restauration ---

    @Test
    fun restoreRecomputesEveryLegAndStartsWithAnEmptyUndoStack() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.controller.setLegMode(1, LegMode.STRAIGHT)
        h.succeedAll()
        val bytes = h.draft.skeleton().encode()

        val after = ControllerHarness()
        after.controller.restore(RouteSkeleton.decode(bytes)!!)
        assertEquals(listOf(A, B, C), after.draft.points)
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT), after.draft.legs.map { it.mode })
        assertTrue(after.draft.legs.all { it.state == LegState.Computing })
        assertFalse(after.controller.canUndo.value)
        after.run()
        assertEquals("seul le tronçon par les sentiers appelle BRouter", listOf(A to B), after.engine.calls.map { it.from to it.to })
        after.succeedAll()
        assertTrue(after.draft.isComplete)
    }
}
