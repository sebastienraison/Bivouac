package com.bivouac.app.route

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.prefs.SettingsPreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-258 (lot R2) : les deux réglages de la création de parcours, de la préférence au moteur et aux
 * étiquettes, par le ViewModel (qui les suit sans lecture bloquante).
 */
@RunWith(RobolectricTestRunner::class)
class RouteCreationViewModelSettingsTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun reset() {
        SettingsPreferences.resetCache()
    }

    @After
    fun tearDown() {
        SettingsPreferences.resetCache()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Laisse la lecture asynchrone des préférences arriver jusqu'au ViewModel. */
    private fun await(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition() && System.currentTimeMillis() < deadline) {
            idle()
            Thread.sleep(20)
        }
        assertTrue("la préférence n'est pas arrivée", condition())
    }

    @Test
    fun theViewModelStartsOnTheDefaultsAndPassesTheSavedMarkedLevelToTheEngine() {
        val prefs = SettingsPreferences(application)
        runBlocking { prefs.setRouteMarkedLevel(MarkedLevel.LOW) }
        val engine = FakeRoutingEngine()
        val vm = RouteCreationViewModel(application, SavedStateHandle(), engine)
        await { vm.routeMarkedLevel.value == MarkedLevel.LOW }

        vm.addPoint(Pts.A)
        vm.addPoint(Pts.B)
        idle()
        var rounds = 0
        while (engine.pending().isNotEmpty() && rounds++ < 50) {
            engine.pending().forEach { it.succeed() }
            idle()
        }
        assertEquals(4, engine.calls.size)
        assertTrue(engine.calls.all { it.markedLevel == MarkedLevel.LOW })
    }

    @Test
    fun aChangeAfterTheOpeningReachesTheCallsThatStartAfterIt() {
        val prefs = SettingsPreferences(application)
        val engine = FakeRoutingEngine()
        val vm = RouteCreationViewModel(application, SavedStateHandle(), engine)
        assertEquals(MarkedLevel.HIGH, vm.routeMarkedLevel.value)
        vm.addPoint(Pts.A)
        vm.addPoint(Pts.B)
        idle()
        assertEquals(MarkedLevel.HIGH, engine.calls.single().markedLevel)

        runBlocking { prefs.setRouteMarkedLevel(MarkedLevel.MEDIUM) }
        await { vm.routeMarkedLevel.value == MarkedLevel.MEDIUM }
        engine.pending().forEach { it.succeed() }
        idle()
        assertEquals("le premier calcul n'est pas refait", 1, engine.calls.count { it.maxRunningSeconds == null })
        assertTrue(engine.calls.drop(1).isNotEmpty())
        assertTrue("les suivants partent au nouveau niveau", engine.calls.drop(1).all { it.markedLevel == MarkedLevel.MEDIUM })
    }

    @Test
    fun theProposalThresholdAppliesAtOnceToTheAlreadyComputedOthers() {
        val prefs = SettingsPreferences(application)
        val engine = FakeRoutingEngine()
        val vm = RouteCreationViewModel(application, SavedStateHandle(), engine)
        vm.addPoint(Pts.A)
        vm.addPoint(Pts.B)
        idle()
        // Classique 1 000 m ; Plus court 880 m (12 % de moins) ; les deux autres sans bénéfice.
        fun waysOf(call: FakeRoutingEngine.Call) = when (call.variant) {
            RouteVariant.SHORTEST -> ways(880.0)
            else -> ways(1000.0)
        }
        var rounds = 0
        while (engine.pending().isNotEmpty() && rounds++ < 50) {
            engine.pending().forEach { it.succeed(ways = waysOf(it)) }
            idle()
        }
        fun shortestProposed() = (vm.legOthers(0)!!.others.first { it.variant == RouteVariant.SHORTEST } as OtherRouteView.Ready).assessment.proposed
        val calls = engine.calls.size

        assertEquals(ProposalLevel.NORMAL, vm.state.value.proposalLevel)
        assertTrue("12 % : proposé à Normalement (10 %)", shortestProposed())

        runBlocking { prefs.setRouteProposalLevel(ProposalLevel.FEW) }
        await { vm.state.value.proposalLevel == ProposalLevel.FEW }
        assertFalse("12 % : pas proposé à Peu (20 %)", shortestProposed())

        runBlocking { prefs.setRouteProposalLevel(ProposalLevel.MANY) }
        await { vm.state.value.proposalLevel == ProposalLevel.MANY }
        assertTrue(shortestProposed())
        assertEquals("aucun calcul de plus", calls, engine.calls.size)
    }
}
