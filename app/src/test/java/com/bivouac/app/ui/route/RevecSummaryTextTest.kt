package com.bivouac.app.ui.route

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.R
import com.bivouac.app.route.revec.RevecSummaryLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** RIC-23 (lot G2) : le bilan du mode résultat : pluriel sur les tronçons droits, part sans décimale, cas « aucun ». */
@RunWith(RobolectricTestRunner::class)
class RevecSummaryTextTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun noStraightLegGivesTheNoneMessage() {
        assertEquals(RevecSummaryMessage.None, revecSummaryMessage(RevecSummaryLine(0, 0.0)))
    }

    @Test
    fun theShareIsRoundedWithoutDecimals() {
        assertEquals(RevecSummaryMessage.Straight(1, 12), revecSummaryMessage(RevecSummaryLine(1, 12.4)))
        assertEquals(RevecSummaryMessage.Straight(3, 13), revecSummaryMessage(RevecSummaryLine(3, 12.5)))
        assertEquals(RevecSummaryMessage.Straight(2, 0), revecSummaryMessage(RevecSummaryLine(2, 0.3)))
    }

    @Test
    fun thePluralFollowsTheNumberOfStraightLegs() {
        val one = context.resources.getQuantityString(R.plurals.revec_result_summary, 1, 1, "12")
        val three = context.resources.getQuantityString(R.plurals.revec_result_summary, 3, 3, "40")
        assertTrue(one, one.startsWith("1 straight section, 12"))
        assertTrue(three, three.startsWith("3 straight sections, 40"))
        assertEquals("The whole track follows known trails", context.getString(R.string.revec_result_none))
    }
}
