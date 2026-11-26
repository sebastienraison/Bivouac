package com.bivouac.app.route

import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-258 (lot R2) : le niveau du balisé est relu au départ de chaque appel au service : un
 * changement vaut pour tout calcul qui commence après lui, jamais pour ceux déjà partis.
 */
class RouteDraftMarkedLevelTest {

    private val dispatcher = ManualDispatcher()
    private val engine = FakeRoutingEngine()
    private var level = MarkedLevel.HIGH
    private val controller = RouteDraftController(engine, CoroutineScope(SupervisorJob() + dispatcher)) { level }

    private fun drain() {
        dispatcher.runAll()
        var rounds = 0
        while (engine.pending().isNotEmpty() && rounds++ < 200) {
            engine.pending().forEach { it.succeed() }
            dispatcher.runAll()
        }
    }

    @Test
    fun theLevelOfEachCallIsTheOneInForceWhenItStarts() {
        controller.addPoint(A)
        controller.addPoint(B)
        drain()
        val first = engine.calls.size
        assertEquals("le retenu puis ses trois autres", 4, first)
        assertTrue(engine.calls.all { it.markedLevel == MarkedLevel.HIGH })

        level = MarkedLevel.LOW
        controller.addPoint(C)
        drain()
        assertEquals(8, engine.calls.size)
        assertTrue("les appels déjà faits gardent leur niveau", engine.calls.take(first).all { it.markedLevel == MarkedLevel.HIGH })
        assertTrue("tout calcul suivant prend le niveau changé", engine.calls.drop(first).all { it.markedLevel == MarkedLevel.LOW })
        assertEquals("rien n'est recalculé", 1, engine.calls.count { it.from == A && it.variant == RouteVariant.MARKED })
    }

    @Test
    fun aCallAlreadyInFlightKeepsItsLevelWhenTheSettingChanges() {
        controller.addPoint(A)
        controller.addPoint(B)
        dispatcher.runAll()
        val inFlight = engine.calls.single()
        assertEquals(MarkedLevel.HIGH, inFlight.markedLevel)
        level = MarkedLevel.MEDIUM
        inFlight.succeed()
        dispatcher.runAll()
        assertEquals("les autres itinéraires du tronçon démarrent après le changement", MarkedLevel.MEDIUM, engine.calls[1].markedLevel)
        assertEquals(MarkedLevel.HIGH, inFlight.markedLevel)
    }

    @Test
    fun withoutALookupTheDefaultOfTheEngineIsUsed() {
        val h = ControllerHarness()
        h.controller.addPoint(A)
        h.controller.addPoint(B)
        h.succeedAll()
        assertTrue(h.engine.calls.all { it.markedLevel == RouteVariantDefaults.MARKED_LEVEL })
    }
}
