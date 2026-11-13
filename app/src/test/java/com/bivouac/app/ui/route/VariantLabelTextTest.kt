package com.bivouac.app.ui.route

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** RIC-258 (lot R2) : ce qui s'écrit sur une étiquette, en français et en anglais (le signe de l'écart est celui de la langue). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr")
class VariantLabelTextTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val p = TrackPoint(45.0, 6.0, null, null)

    private fun label(variant: RouteVariant, delta: Int?, detail: VariantDetail?) =
        VariantLabel(0, variant, listOf(p), p, delta, detail)

    @Test
    fun theFirstLineIsTheNameAndTheSignedLengthGap() {
        assertEquals("Plus court · -0,3 km", variantLabelText(context, label(RouteVariant.SHORTEST, -3, null)).first)
        assertEquals("Éviter les routes · +0,4 km", variantLabelText(context, label(RouteVariant.AVOID_ROADS, 4, null)).first)
        assertEquals("Classique · 0,0 km", variantLabelText(context, label(RouteVariant.CLASSIC, 0, null)).first)
        assertEquals("sans mesures : le nom seul", "Préférer le balisé", variantLabelText(context, label(RouteVariant.MARKED, null, null)).first)
    }

    @Test
    fun theSecondLineSaysTheDifficultGradeOrTheGap() {
        val t4 = variantLabelText(context, label(RouteVariant.SHORTEST, -81, VariantDetail.Difficult(4)))
        assertEquals("par un sentier difficile (T4)", t4.second)
        assertTrue(t4.difficult)
        val t5 = variantLabelText(context, label(RouteVariant.SHORTEST, -81, VariantDetail.Difficult(5)))
        assertEquals("par un sentier très difficile (T5)", t5.second)
        assertEquals("par un sentier très difficile (T6)", variantLabelText(context, label(RouteVariant.SHORTEST, 0, VariantDetail.Difficult(6))).second)
        assertEquals("0,9 km de route en moins", variantLabelText(context, label(RouteVariant.AVOID_ROADS, 4, VariantDetail.LessRoad(9))).second)
        assertEquals("0,9 km de route en plus", variantLabelText(context, label(RouteVariant.CLASSIC, 4, VariantDetail.MoreRoad(9))).second)
        assertEquals("1,2 km de balisé en plus", variantLabelText(context, label(RouteVariant.MARKED, 4, VariantDetail.MoreMarked(12))).second)
        assertEquals("0,2 km de balisé en moins", variantLabelText(context, label(RouteVariant.CLASSIC, 4, VariantDetail.LessMarked(2))).second)
        val none = variantLabelText(context, label(RouteVariant.SHORTEST, -3, null))
        assertNull(none.second)
        assertTrue(!none.difficult)
    }

    @Test
    fun theDescriptionNamesTheRouteItTakes() {
        assertEquals("Prendre l'itinéraire Plus court", variantLabelText(context, label(RouteVariant.SHORTEST, -3, null)).description)
    }

    @Test
    @Config(qualifiers = "en")
    fun inEnglishTheStringsComeFromTheEnglishResources() {
        assertEquals("Shortest · -0.3 km", variantLabelText(context, label(RouteVariant.SHORTEST, -3, null)).first)
        assertEquals("via a difficult trail (T4)", variantLabelText(context, label(RouteVariant.SHORTEST, -3, VariantDetail.Difficult(4))).second)
        assertEquals("Take the Shortest route", variantLabelText(context, label(RouteVariant.SHORTEST, -3, null)).description)
    }
}
