package com.bivouac.app.route

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import com.bivouac.app.route.Pts.E
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-23 (lot H) : recalage des points d'appui sur les points d'accroche rendus par le service. Le
 * faux service accroche à 0,0003 degré de latitude (environ 33 m) du point demandé. Coordonnées
 * génériques, inventées.
 */
@RunWith(RobolectricTestRunner::class)
class RouteDraftSnapTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    /** Le point d'accroche inventé de [p] : 0,0003 degré plus au nord. */
    private fun snap(p: RoutePoint) = RoutePoint(p.latitude + 0.0003, p.longitude)

    private fun FakeRoutingEngine.Call.succeedSnapped() = succeedSnapped(snap(from), snap(to))

    /** Accroche [p] seulement ; les autres bouts sont rendus là où ils ont été demandés. */
    private fun FakeRoutingEngine.Call.succeedSnappingOnly(p: RoutePoint) =
        succeedSnapped(if (from == p) snap(p) else from, if (to == p) snap(p) else to)

    private fun first(d: RouteDraft, leg: Int) = (d.legs[leg].state as LegState.Computed).points.first()

    private fun last(d: RouteDraft, leg: Int) = (d.legs[leg].state as LegState.Computed).points.last()

    private fun RoutePoint.of(p: TrackPoint) = latitude == p.latitude && longitude == p.longitude

    @Test
    fun aRoutedLegSnapsBothPointsAndTheUndoStackToo() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.run()
        // Le premier tronçon répond accroché ailleurs ; l'état d'avant C (A, B, tronçon en calcul) est dans la pile.
        h.engine.calls.first { it.from == A }.succeedSnapped()
        h.run()
        assertEquals(listOf(snap(A), snap(B), C), h.draft.points)
        assertTrue(h.draft.points[0].of(first(h.draft, 0)))
        assertTrue(h.draft.points[1].of(last(h.draft, 0)))
        val callsBefore = h.engine.retainedCalls.size

        h.controller.undo()
        h.run()
        assertEquals("la pile porte la position recalée", listOf(snap(A), snap(B)), h.draft.points)
        assertTrue(h.draft.isComplete)
        assertEquals("aucun recalcul", callsBefore, h.engine.retainedCalls.size)
    }

    @Test
    fun aStraightNeighbourIsRebuiltFromTheSnappedPoint() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.controller.setLegMode(1, LegMode.STRAIGHT)
        h.run()
        val straightBefore = h.draft.legs[1]
        assertTrue(straightBefore.state is LegState.Computed)
        assertTrue(B.of(first(h.draft, 1)))

        h.engine.pending().single().succeedSnapped()
        h.run()
        val straight = h.draft.legs[1]
        assertNotEquals("id neuf : ses extrémités ont changé", straightBefore.id, straight.id)
        assertTrue(straight.state is LegState.Computed)
        assertEquals(straightLegGeometry(snap(B), C), (straight.state as LegState.Computed).points)
        // Plus aucun trou à la jonction : le tronçon droit part du bout du tronçon routé.
        assertTrue(h.draft.points[1].of(last(h.draft, 0)) && h.draft.points[1].of(first(h.draft, 1)))
        assertEquals(listOf(snap(A), snap(B), C), h.draft.points)
        val straightSize = (straight.state as LegState.Computed).points.size
        assertEquals("jonction fusionnée", 3 + straightSize - 1, h.draft.assembledPoints()!!.size)
    }

    @Test
    fun aComputedRoutedNeighbourIsLeftUntouched() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.run()
        // B -> C rendu sans décalage d'abord, puis A -> B rendu avec une accroche de B à 33 m.
        h.engine.calls.first { it.from == B }.succeed()
        h.run()
        val neighbour = h.draft.legs[1]
        h.engine.calls.first { it.from == A }.succeedSnapped()
        h.run()
        assertSame(neighbour, h.draft.legs[1])
        assertEquals("le dernier arrivé gagne", snap(B), h.draft.points[1])
        assertEquals(2, h.engine.retainedCalls.size)
    }

    @Test
    fun anOffsetOfAtMostOneMetreMovesNothing() {
        val h = ControllerHarness()
        listOf(A, B).forEach { h.controller.addPoint(it) }
        h.run()
        // 0,000005 degré de latitude : environ 0,56 m.
        val call = h.engine.calls.single()
        call.succeedSnapped(RoutePoint(A.latitude + 0.000005, A.longitude), RoutePoint(B.latitude - 0.000005, B.longitude))
        h.run()
        assertEquals(listOf(A, B), h.draft.points)
        assertTrue(h.draft.isComplete)
    }

    @Test
    fun insertThenMoveKeepTheSnappedPosition() {
        val h = ControllerHarness()
        listOf(A, B).forEach { h.controller.addPoint(it) }
        h.run()
        h.engine.pending().forEach { it.succeedSnapped() }
        h.run()
        h.controller.insertPoint(0, E)
        h.run()
        val calls = h.engine.pending()
        assertEquals("la position posée sert à l'appel", listOf(snap(A) to E, E to snap(B)), calls.map { it.from to it.to })
        calls.forEach { it.succeedSnappingOnly(E) }
        h.run()
        assertEquals(listOf(snap(A), snap(E), snap(B)), h.draft.points)

        val f = RoutePoint(45.006, 6.004)
        h.controller.movePoint(1, f)
        h.run()
        h.engine.pending().forEach { it.succeedSnappingOnly(f) }
        h.run()
        assertEquals(snap(f), h.draft.points[1])
        assertEquals("le squelette porte la position recalée", snap(f), h.draft.skeleton().points[1])
        val track = h.draft.toHikeTrack("Parcours")!!
        val anchor = track.anchors!![1]
        assertEquals(snap(f), RoutePoint(anchor.latitude, anchor.longitude))
        assertTrue(snap(f).of(track.points[anchor.pointIndex]))
    }

    @Test
    fun aClosedLoopStaysClosedWhenItsStartIsSnapped() {
        val h = ControllerHarness()
        listOf(A, B, C).forEach { h.controller.addPoint(it) }
        h.controller.closeLoop()
        h.run()
        // Seul le dernier tronçon (C -> A) répond, accroché ailleurs : le départ et l'arrivée bougent ensemble.
        h.engine.calls.first { it.from == C }.succeedSnapped()
        h.run()
        assertTrue(h.draft.isLoop)
        assertEquals(snap(A), h.draft.points.first())
    }

    @Test
    fun theSavedSkeletonCarriesTheSnappedPosition() {
        val handle = SavedStateHandle()
        val engine = object : RoutingEngine {
            override fun bind() = EngineAvailability.BOUND

            override fun unbind() = Unit

            override suspend fun route(
                from: RoutePoint,
                to: RoutePoint,
                maxRunningSeconds: Int?,
                variant: RouteVariant,
                markedLevel: MarkedLevel,
            ): RoutingResult =
                RoutingResult.Success(FakeRoutingEngine.geometry(snap(from), snap(to), 1000.0, 1100.0))
        }
        val vm = RouteCreationViewModel(application, handle, engine)
        vm.addPoint(A)
        vm.addPoint(B)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(snap(A), snap(B)), RouteSkeleton.decode(handle.get<ByteArray>("route_draft_skeleton")!!)!!.points)
    }
}
