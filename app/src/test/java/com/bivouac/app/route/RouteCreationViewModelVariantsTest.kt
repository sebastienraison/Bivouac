package com.bivouac.app.route

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.model.RouteVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-258 (lot R1b) : ce que le ViewModel expose au lot R2 (mode en cours, tronçons proposés, autres
 * itinéraires et leur règle, retenir, demander), sans changer ce que l'écran d'aujourd'hui lit. Le
 * faux service rend le même tracé pour tous les itinéraires : aucun n'est donc proposé.
 */
@RunWith(RobolectricTestRunner::class)
class RouteCreationViewModelVariantsTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun theOthersComputeInTheBackgroundAndTheStateExposesCurrentVariantAndProposedLegs() {
        val engine = ImmediateRoutingEngine()
        val vm = RouteCreationViewModel(application, SavedStateHandle(), engine)
        vm.addPoint(Pts.A)
        vm.addPoint(Pts.B)
        idle()
        assertEquals("le retenu puis ses trois autres", 4, engine.calls)
        assertEquals(RouteVariant.CLASSIC, vm.state.value.currentVariant)
        assertEquals(listOf(0), vm.state.value.proposedLegIndices)
        assertTrue(vm.state.value.draft.isComplete)
        assertNotNull(vm.state.value.totalStats)

        val others = vm.legOthers(0)!!
        assertEquals(RouteVariant.CLASSIC, others.retained)
        assertEquals(listOf(RouteVariant.MARKED, RouteVariant.AVOID_ROADS, RouteVariant.SHORTEST), others.others.map { it.variant })
        assertTrue(others.others.all { it is OtherRouteView.Ready && it.assessment.sameAsRetained && !it.assessment.proposed })
        assertNull(vm.legOthers(1))
    }

    @Test
    fun retainingIsAnUndoableActionThatSetsTheCurrentVariantAndLeavesTheProposedLeg() {
        val engine = ImmediateRoutingEngine()
        val vm = RouteCreationViewModel(application, SavedStateHandle(), engine)
        vm.addPoint(Pts.A)
        vm.addPoint(Pts.B)
        idle()
        val calls = engine.calls

        assertTrue(vm.retainVariant(0, RouteVariant.MARKED))
        idle()
        assertEquals("aucun appel", calls, engine.calls)
        assertEquals(RouteVariant.MARKED, vm.state.value.currentVariant)
        assertEquals(listOf(0), vm.state.value.proposedLegIndices)
        assertEquals(RouteVariant.MARKED, vm.legOthers(0)!!.retained)
        assertFalse(vm.retainVariant(0, RouteVariant.MARKED))

        assertTrue(vm.undo())
        assertEquals(RouteVariant.CLASSIC, vm.state.value.currentVariant)
        assertEquals(RouteVariant.CLASSIC, vm.legOthers(0)!!.retained)
    }

    @Test
    fun aRestoredDraftHasNoOthersUntilAskedAndKeepsItsVariants() {
        val handle = SavedStateHandle()
        val vm = RouteCreationViewModel(application, handle, ImmediateRoutingEngine())
        vm.addPoint(Pts.A)
        vm.addPoint(Pts.B)
        idle()
        vm.retainVariant(0, RouteVariant.SHORTEST)
        idle()

        val engineAfter = ImmediateRoutingEngine()
        val restored = RouteCreationViewModel(application, handle, engineAfter)
        idle()
        assertEquals("le tronçon est recalculé dans son itinéraire, rien d'autre", 1, engineAfter.calls)
        assertEquals(RouteVariant.SHORTEST, restored.state.value.currentVariant)
        assertEquals(emptyList<Int>(), restored.state.value.proposedLegIndices)
        val others = restored.legOthers(0)!!
        assertEquals(RouteVariant.SHORTEST, others.retained)
        assertTrue(others.others.all { it is OtherRouteView.NotRequested })

        assertTrue(restored.requestOthers(0))
        idle()
        assertEquals("son propre itinéraire (mesures) et les trois autres", 1 + 4, engineAfter.calls)
        assertTrue(restored.legOthers(0)!!.others.all { it is OtherRouteView.Ready })
        assertFalse(restored.requestOthers(0))
    }
}
