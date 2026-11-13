package com.bivouac.app.ui.route

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** RIC-258 (lot R2) : l'overlay des étiquettes sur une vraie carte (Robolectric) : rectangles posés, jamais superposés, hors dessin sans étiquette. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr")
class VariantLabelsOverlayTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun map(): MapView = MapView(context).apply {
        measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY))
        layout(0, 0, 1000, 1000)
        controller.setZoom(14.0)
        controller.setCenter(GeoPoint(45.0, 6.0))
    }

    private fun label(variant: RouteVariant, cost: VariantCost?) =
        VariantLabel(0, variant, listOf(TrackPoint(45.0, 6.0, null, null)), TrackPoint(45.0, 6.0, null, null), VariantNote(VariantGain.LessLength(3), cost))

    @Test
    fun twoLabelsOnTheSamePointAreDrawnApartAndExposedForTheTouch() {
        val overlay = VariantLabelsOverlay(
            context,
            listOf(label(RouteVariant.SHORTEST, null), label(RouteVariant.AVOID_ROADS, VariantCost.Difficult(4))),
        )
        assertEquals("rien avant le premier dessin", emptyList<LabelTarget>(), overlay.targets)
        overlay.draw(Canvas(Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888)), map(), false)
        assertEquals(2, overlay.targets.size)
        assertEquals(listOf(RouteVariant.SHORTEST, RouteVariant.AVOID_ROADS), overlay.targets.map { it.variant })
        assertTrue(!overlay.targets[0].box.overlaps(overlay.targets[1].box))
        assertTrue("l'étiquette d'alerte est plus haute : deux lignes et l'icône", overlay.targets[1].box.let { it.bottom - it.top } > overlay.targets[0].box.let { it.bottom - it.top })
        assertEquals(2, overlay.descriptions.size)
    }

    @Test
    fun theShadowPassDrawsNothing() {
        val overlay = VariantLabelsOverlay(context, listOf(label(RouteVariant.SHORTEST, null)))
        overlay.draw(Canvas(Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888)), map(), true)
        assertEquals(emptyList<LabelTarget>(), overlay.targets)
    }
}
