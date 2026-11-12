package com.bivouac.app.route

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-23 : survie à la mort du processus par le SavedStateHandle. Un second ViewModel construit
 * sur le même handle tient lieu de recréation après la mort du processus (le handle est ce que le
 * système rend à ce moment-là).
 */
@RunWith(RobolectricTestRunner::class)
class RouteCreationViewModelTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun theSkeletonIsKeptInTheHandleAndRestoredWithEveryLegRecomputed() {
        val handle = SavedStateHandle()
        val engine = ImmediateRoutingEngine()
        val vm = RouteCreationViewModel(application, handle, engine)
        assertEquals(EngineAvailability.BOUND, vm.availability.value)
        vm.addPoint(Pts.A)
        vm.addPoint(Pts.B)
        vm.addPoint(Pts.C)
        vm.setLegMode(1, LegMode.STRAIGHT)
        idle()
        assertTrue(vm.state.value.draft.isComplete)
        assertNotNull(vm.state.value.totalStats)
        assertTrue(vm.state.value.canUndo)
        val stored = handle.get<ByteArray>("route_draft_skeleton")!!
        assertEquals("quelques octets : 3 points, 2 tronçons", 5 + 16 * 3 + 2 + 2 + 1, stored.size)

        val engineAfter = ImmediateRoutingEngine()
        val restored = RouteCreationViewModel(application, handle, engineAfter)
        idle()
        val d = restored.state.value.draft
        assertEquals(listOf(Pts.A, Pts.B, Pts.C), d.points)
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT), d.legs.map { it.mode })
        assertEquals("le tronçon par les sentiers recalculé par BRouter", 1, engineAfter.calls)
        assertTrue("le tronçon droit reconstruit sans BRouter", d.isComplete)
        assertFalse("la pile d'annulation ne survit pas", restored.state.value.canUndo)
    }

    @Test
    fun undoIsReflectedInTheHandle() {
        val handle = SavedStateHandle()
        val vm = RouteCreationViewModel(application, handle, ImmediateRoutingEngine())
        vm.addPoint(Pts.A)
        vm.addPoint(Pts.B)
        idle()
        vm.undo()
        idle()
        assertEquals(listOf(Pts.A), RouteSkeleton.decode(handle.get<ByteArray>("route_draft_skeleton")!!)!!.points)
    }
}
