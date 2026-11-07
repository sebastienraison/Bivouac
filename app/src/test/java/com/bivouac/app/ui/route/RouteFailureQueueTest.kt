package com.bivouac.app.ui.route

import com.bivouac.app.route.ControllerHarness
import com.bivouac.app.route.LegState
import com.bivouac.app.route.Pts
import com.bivouac.app.route.RoutingResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-23 : un dialogue BRouter par tronçon et par échec, jamais répété pour le même tronçon. */
class RouteFailureQueueTest {

    private fun harnessWithThreeLegs(): ControllerHarness {
        val h = ControllerHarness()
        listOf(Pts.A, Pts.B, Pts.C, Pts.D).forEach { h.controller.addPoint(it) }
        h.run()
        return h
    }

    @Test
    fun aFailedLegIsAnnouncedOnceAndNotRepeatedByLaterDrafts() {
        val h = harnessWithThreeLegs()
        h.engine.calls[1].fail(RoutingResult.NotReady)
        h.engine.calls[0].succeed()
        h.engine.calls[2].succeed()
        h.run()
        var queue = FailureQueue().update(h.draft)
        val failure = queue.head(h.draft)
        assertNotNull(failure)
        assertEquals(1, failure!!.legIndex)
        assertEquals(RoutingResult.NotReady, failure.result)

        queue = queue.dismiss(failure.legId)
        assertNull(queue.head(h.draft))
        // Un nouveau brouillon (même tronçon toujours en échec) ne ré-annonce rien.
        queue = queue.update(h.draft).update(h.draft)
        assertNull("jamais répété pour le même tronçon", queue.head(h.draft))
    }

    @Test
    fun oneDialogPerFailedLegShownOneAtATime() {
        val h = harnessWithThreeLegs()
        h.engine.calls[0].fail(RoutingResult.MissingTile("E5_N45"))
        h.engine.calls[1].succeed()
        h.engine.calls[2].fail(RoutingResult.OtherError("x"))
        h.run()
        var queue = FailureQueue().update(h.draft)
        val first = queue.head(h.draft)!!
        assertEquals(0, first.legIndex)
        queue = queue.dismiss(first.legId)
        val second = queue.head(h.draft)!!
        assertEquals(2, second.legIndex)
        assertEquals(RoutingResult.OtherError("x"), second.result)
        queue = queue.dismiss(second.legId)
        assertNull(queue.head(h.draft))
    }

    @Test
    fun aLegThatFailsAgainAfterARetryIsAnnouncedAgain() {
        val h = ControllerHarness()
        h.controller.addPoint(Pts.A)
        h.controller.addPoint(Pts.B)
        h.run()
        h.engine.calls[0].fail(RoutingResult.NotReady)
        h.run()
        var queue = FailureQueue().update(h.draft)
        queue = queue.dismiss(queue.head(h.draft)!!.legId)

        // Retour de BRouter : relance, puis nouvel échec du même tronçon.
        h.controller.retryFailedLegs()
        assertTrue(h.draft.legs.single().state is LegState.Computing)
        queue = queue.update(h.draft)
        h.run()
        h.engine.calls[1].fail(RoutingResult.MissingTile("E5_N45"))
        h.run()
        queue = queue.update(h.draft)
        assertEquals(RoutingResult.MissingTile("E5_N45"), queue.head(h.draft)?.result)
    }

    @Test
    fun forgetAnnouncesAgainEvenWithoutSeeingTheIntermediateComputingState() {
        val h = ControllerHarness()
        h.controller.addPoint(Pts.A)
        h.controller.addPoint(Pts.B)
        h.run()
        h.engine.calls[0].fail(RoutingResult.NotReady)
        h.run()
        var queue = FailureQueue().update(h.draft)
        queue = queue.dismiss(queue.head(h.draft)!!.legId)

        queue = queue.forget()
        h.controller.retryFailedLegs()
        h.run()
        h.engine.calls[1].fail(RoutingResult.NotReady)
        h.run()
        queue = queue.update(h.draft)
        assertNotNull(queue.head(h.draft))
    }

    @Test
    fun aFailureUndoneByUndoIsNotShown() {
        val h = ControllerHarness()
        h.controller.addPoint(Pts.A)
        h.controller.addPoint(Pts.B)
        h.run()
        h.engine.calls[0].fail(RoutingResult.NotReady)
        h.run()
        val queue = FailureQueue().update(h.draft)
        h.controller.undo()
        assertNull(queue.head(h.draft))
    }

    @Test
    fun firstFailureIsWhatTheFinishButtonReopens() {
        val h = harnessWithThreeLegs()
        h.engine.calls[0].succeed()
        h.engine.calls[1].fail(RoutingResult.OtherError("boom"))
        h.engine.calls[2].fail(RoutingResult.NotReady)
        h.run()
        val failure = FailureQueue.firstFailure(h.draft)!!
        assertEquals(1, failure.legIndex)
        assertEquals(RoutingResult.OtherError("boom"), failure.result)
    }
}
