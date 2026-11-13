package com.bivouac.app.ui.route

import android.content.Context
import androidx.core.content.ContextCompat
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

/** RIC-258 (lots R2 et R2b) : ce qui s'écrit sur une étiquette (gain en gras, puis « mais » et l'inconvénient), en français et en anglais. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr")
class VariantLabelTextTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val p = TrackPoint(45.0, 6.0, null, null)

    private fun label(variant: RouteVariant, gain: VariantGain?, cost: VariantCost?) =
        VariantLabel(0, variant, listOf(p), p, VariantNote(gain, cost))

    @Test
    fun theFirstLineIsTheGainOfTheRoute() {
        assertEquals("0,3 km de moins", variantLabelText(context, label(RouteVariant.SHORTEST, VariantGain.LessLength(3), null)).first)
        assertEquals("0,8 km de balisé en plus", variantLabelText(context, label(RouteVariant.MARKED, VariantGain.MoreMarked(8), null)).first)
        assertEquals("0,9 km de route en moins", variantLabelText(context, label(RouteVariant.AVOID_ROADS, VariantGain.LessRoad(9), null)).first)
        assertEquals("200 m de D+ en moins", variantLabelText(context, label(RouteVariant.CLASSIC, VariantGain.LessAscent(200), null)).first)
        assertEquals("1 200 m de D+ en moins", variantLabelText(context, label(RouteVariant.CLASSIC, VariantGain.LessAscent(1200), null)).first.replace(' ', ' ').replace(' ', ' '))
    }

    @Test
    fun withNoGainTheFirstLineIsTheNameOfTheRoute() {
        assertEquals("Classique", variantLabelText(context, label(RouteVariant.CLASSIC, null, null)).first)
        assertEquals("Préférer le balisé", variantLabelText(context, label(RouteVariant.MARKED, null, VariantCost.MoreLength(2))).first)
    }

    @Test
    fun theSecondLineIsTheCostAfterBut() {
        val t4 = variantLabelText(context, label(RouteVariant.SHORTEST, VariantGain.LessLength(81), VariantCost.Difficult(4)))
        assertEquals("mais par un sentier difficile (T4)", t4.second)
        assertTrue(t4.difficult)
        assertEquals("mais par un sentier très difficile (T5)", variantLabelText(context, label(RouteVariant.SHORTEST, null, VariantCost.Difficult(5))).second)
        assertEquals("mais par un sentier très difficile (T6)", variantLabelText(context, label(RouteVariant.SHORTEST, null, VariantCost.Difficult(6))).second)
        assertEquals("mais 200 m de D+ en plus", variantLabelText(context, label(RouteVariant.MARKED, null, VariantCost.MoreAscent(200))).second)
        assertEquals("mais 0,4 km de plus", variantLabelText(context, label(RouteVariant.AVOID_ROADS, null, VariantCost.MoreLength(4))).second)
        assertEquals("mais 0,9 km de route en plus", variantLabelText(context, label(RouteVariant.CLASSIC, null, VariantCost.MoreRoad(9))).second)
        assertEquals("mais 1,1 km de balisé en moins", variantLabelText(context, label(RouteVariant.CLASSIC, null, VariantCost.LessMarked(11))).second)
        val none = variantLabelText(context, label(RouteVariant.SHORTEST, VariantGain.LessLength(3), null))
        assertNull(none.second)
        assertTrue(!none.difficult)
    }

    @Test
    fun theDotIsTheColorOfTheRoute() {
        RouteVariant.entries.forEach { v ->
            assertEquals(ContextCompat.getColor(context, v.colorRes()), variantLabelText(context, label(v, null, null)).dotColor)
        }
    }

    @Test
    fun theDescriptionStillNamesTheRouteItTakes() {
        assertEquals("Prendre l'itinéraire Plus court", variantLabelText(context, label(RouteVariant.SHORTEST, VariantGain.LessLength(3), null)).description)
    }

    @Test
    fun theWindowComplementJoinsGainAndCostOrKeepsOne() {
        assertEquals(
            "0,8 km de balisé en plus, mais 200 m de D+ en plus",
            variantNoteLine(context, VariantNote(VariantGain.MoreMarked(8), VariantCost.MoreAscent(200))),
        )
        assertEquals("0,3 km de moins", variantNoteLine(context, VariantNote(VariantGain.LessLength(3), null)))
        assertEquals("mais par un sentier difficile (T4)", variantNoteLine(context, VariantNote(null, VariantCost.Difficult(4))))
        assertNull(variantNoteLine(context, VariantNote(null, null)))
    }

    @Test
    @Config(qualifiers = "en")
    fun inEnglishTheStringsComeFromTheEnglishResources() {
        assertEquals("0.3 km shorter", variantLabelText(context, label(RouteVariant.SHORTEST, VariantGain.LessLength(3), null)).first)
        assertEquals("200 m less ascent", variantLabelText(context, label(RouteVariant.CLASSIC, VariantGain.LessAscent(200), null)).first)
        assertEquals("but via a difficult trail (T4)", variantLabelText(context, label(RouteVariant.SHORTEST, null, VariantCost.Difficult(4))).second)
        assertEquals("but 0.4 km longer", variantLabelText(context, label(RouteVariant.SHORTEST, null, VariantCost.MoreLength(4))).second)
        assertEquals("Take the Shortest route", variantLabelText(context, label(RouteVariant.SHORTEST, null, null)).description)
    }
}
