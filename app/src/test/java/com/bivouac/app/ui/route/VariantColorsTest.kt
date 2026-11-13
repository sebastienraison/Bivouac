package com.bivouac.app.ui.route

import android.content.Context
import android.graphics.Color
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.R
import com.bivouac.app.data.model.RouteVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** RIC-258 (lot R2b) : une couleur par itinéraire, pleine pour le retenu, à 38 % d'opacité pour le non retenu. */
@RunWith(RobolectricTestRunner::class)
class VariantColorsTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun solid(variant: RouteVariant) = ContextCompat.getColor(context, variant.colorRes())

    @Test
    fun eachRouteHasItsOwnSolidColor() {
        assertEquals(Color.parseColor("#1976D2"), solid(RouteVariant.CLASSIC))
        assertEquals(Color.parseColor("#43A047"), solid(RouteVariant.MARKED))
        assertEquals(Color.parseColor("#9E9D24"), solid(RouteVariant.AVOID_ROADS))
        assertEquals(Color.parseColor("#00ACC1"), solid(RouteVariant.SHORTEST))
        assertEquals(4, RouteVariant.entries.map { solid(it) }.toSet().size)
        assertEquals("le bleu actuel des tracés", ContextCompat.getColor(context, R.color.track_line), solid(RouteVariant.CLASSIC))
    }

    @Test
    fun theFadedColorKeepsTheHueAtAboutThirtyEightPercentOpacity() {
        RouteVariant.entries.forEach { v ->
            val faded = fadedVariantColor(context, v)
            assertEquals("même teinte : $v", solid(v) and 0x00FFFFFF, faded and 0x00FFFFFF)
            assertEquals(0.38, Color.alpha(faded) / 255.0, 0.01)
            assertEquals("le plein est opaque", 255, Color.alpha(solid(v)))
            assertNotEquals(solid(v), faded)
        }
    }

    @Test
    fun theFadedOutlineIsLighterThanTheSolidWhiteOutline() {
        val faded = ContextCompat.getColor(context, R.color.route_variant_line_outline)
        assertEquals(0x00FFFFFF, faded and 0x00FFFFFF)
        assertTrue(Color.alpha(faded) < 255)
        assertEquals(Color.WHITE, ContextCompat.getColor(context, R.color.track_line_outline))
    }
}
