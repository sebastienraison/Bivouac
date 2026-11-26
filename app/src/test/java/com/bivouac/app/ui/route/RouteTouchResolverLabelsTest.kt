package com.bivouac.app.ui.route

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.prefs.SettingsPreferences
import com.bivouac.app.route.ImmediateRoutingEngine
import com.bivouac.app.route.Pts
import com.bivouac.app.route.RoutePoint
import com.bivouac.app.route.RouteCreationViewModel
import com.bivouac.app.route.RouteDraft
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-258 (lot R2) : le toucher d'une étiquette, résolu avant celui de la carte : il retient l'itinéraire sans
 * poser de point ; ailleurs la carte fait ce qu'elle faisait.
 */
@RunWith(RobolectricTestRunner::class)
class RouteTouchResolverLabelsTest {

    private val application: Application = ApplicationProvider.getApplicationContext()
    private val tol = 24f * 2.5f

    @Before
    fun reset() = SettingsPreferences.resetCache()

    @After
    fun tearDown() = SettingsPreferences.resetCache()

    private fun p(x: Float, y: Float) = PixelPoint(x, y)

    private val labels = listOf(
        LabelTarget(0, RouteVariant.MARKED, LabelBox(100f, 100f, 200f, 140f)),
        LabelTarget(0, RouteVariant.SHORTEST, LabelBox(150f, 120f, 250f, 160f)),
    )

    @Test
    fun aTouchOnALabelTakesItsVariantAndNeverPlacesAPoint() {
        assertEquals(TapResolution.TakeVariant(0, RouteVariant.MARKED), RouteTouchResolver.tap(p(110f, 105f), labels, emptyList(), false, tol))
    }

    @Test
    fun whereTwoLabelsMeetTheLastDrawnWins() {
        assertEquals(TapResolution.TakeVariant(0, RouteVariant.SHORTEST), RouteTouchResolver.tap(p(170f, 130f), labels, emptyList(), false, tol))
    }

    @Test
    fun theTouchSlopWidensTheLabel() {
        val outside = p(98f, 120f)
        assertEquals(TapResolution.OnMap(ShortPressAction.ADD_POINT), RouteTouchResolver.tap(outside, labels, emptyList(), false, tol))
        assertEquals(TapResolution.TakeVariant(0, RouteVariant.MARKED), RouteTouchResolver.tap(outside, labels, emptyList(), false, tol, slopPx = 4f))
    }

    @Test
    fun elsewhereTheMapDoesWhatItDidBefore() {
        val points = listOf(p(400f, 400f), p(600f, 400f))
        assertEquals(TapResolution.OnMap(ShortPressAction.ADD_POINT), RouteTouchResolver.tap(p(10f, 10f), labels, points, false, tol))
        assertEquals(TapResolution.OnMap(ShortPressAction.CLOSE_LOOP), RouteTouchResolver.tap(p(405f, 400f), labels, points, false, tol))
        assertEquals(TapResolution.OnMap(ShortPressAction.NOTHING), RouteTouchResolver.tap(p(10f, 10f), labels, points, true, tol))
        assertEquals("sans étiquette : exactement shortPress", RouteTouchResolver.shortPress(p(10f, 10f), points, false, tol).let { TapResolution.OnMap(it) }, RouteTouchResolver.tap(p(10f, 10f), emptyList(), points, false, tol))
    }

    // --- Remise à l'écran, avec le ViewModel ---

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private class Recorder {
        val shortPresses = mutableListOf<Pair<RoutePoint, ShortPressAction>>()
        val variants = mutableListOf<Pair<Int, RouteVariant>>()
        val callbacks = RouteMapCallbacks(
            onShortPress = { location, action -> shortPresses += location to action },
            onLongPress = {},
            onPositionChanged = {},
            onVariantTapped = { leg, variant -> variants += leg to variant },
        )
    }

    @Test
    fun deliveringALabelTapCallsOnlyTheVariantCallbackAndAMapTapOnlyTheShortPress() {
        val r = Recorder()
        deliverTap(TapResolution.TakeVariant(2, RouteVariant.AVOID_ROADS), RoutePoint(45.0, 6.0), r.callbacks)
        assertEquals(listOf(2 to RouteVariant.AVOID_ROADS), r.variants)
        assertTrue(r.shortPresses.isEmpty())

        deliverTap(TapResolution.OnMap(ShortPressAction.ADD_POINT), RoutePoint(45.1, 6.1), r.callbacks)
        assertEquals(listOf(RoutePoint(45.1, 6.1) to ShortPressAction.ADD_POINT), r.shortPresses)
        assertEquals(1, r.variants.size)
    }

    @Test
    fun aLabelTouchRetainsTheVariantWithoutAddingAPointWhileAMapTouchAddsOne() {
        val vm = RouteCreationViewModel(application, SavedStateHandle(), ImmediateRoutingEngine())
        vm.addPoint(Pts.A)
        vm.addPoint(Pts.B)
        idle()
        val before = vm.state.value.draft
        assertEquals(2, before.points.size)

        // Comme l'écran : l'étiquette retient, la carte pose.
        val callbacks = RouteMapCallbacks(
            onShortPress = { location, action -> if (action == ShortPressAction.ADD_POINT) vm.addPoint(location) },
            onLongPress = {},
            onPositionChanged = {},
            onVariantTapped = { leg, variant -> vm.retainVariant(leg, variant) },
        )
        val label = LabelTarget(0, RouteVariant.MARKED, LabelBox(0f, 0f, 100f, 40f))
        deliverTap(RouteTouchResolver.tap(p(50f, 20f), listOf(label), emptyList(), false, tol), RoutePoint(45.5, 6.5), callbacks)
        idle()
        val afterLabel: RouteDraft = vm.state.value.draft
        assertEquals("aucun point posé", 2, afterLabel.points.size)
        assertEquals(RouteVariant.MARKED, vm.state.value.currentVariant)
        assertEquals("le tronçon reste proposé", listOf(0), vm.state.value.proposedLegIndices)

        deliverTap(RouteTouchResolver.tap(p(500f, 500f), listOf(label), emptyList(), false, tol), RoutePoint(45.5, 6.5), callbacks)
        idle()
        assertEquals("un point posé comme avant", 3, vm.state.value.draft.points.size)
        assertEquals("poser un point fait disparaître les étiquettes", listOf(1), vm.state.value.proposedLegIndices)
    }
}
