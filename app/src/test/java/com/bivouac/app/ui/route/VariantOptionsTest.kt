package com.bivouac.app.ui.route

import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.LegOthers
import com.bivouac.app.route.LegState
import com.bivouac.app.route.LegMode
import com.bivouac.app.route.OtherAssessment
import com.bivouac.app.route.OtherRouteView
import com.bivouac.app.route.Pts
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RouteLeg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-258 (lot R2) : les quatre lignes de la fenêtre du tronçon et les lignes d'avertissement du panneau. */
class VariantOptionsTest {

    private fun assessment(variant: RouteVariant, same: Boolean = false, duplicateOf: RouteVariant? = null, proposed: Boolean = true) =
        OtherAssessment(variant, emptyList(), proposed, same, duplicateOf, null, 0.0, 0.0, 0.0, null)

    private fun options(retained: RouteVariant, vararg others: OtherRouteView) = variantOptions(LegOthers(retained, others.toList()))

    @Test
    fun theFourVariantsComeInTheFixedOrderWhateverTheRetainedOne() {
        val o = options(
            RouteVariant.AVOID_ROADS,
            OtherRouteView.Ready(assessment(RouteVariant.CLASSIC)),
            OtherRouteView.Ready(assessment(RouteVariant.MARKED)),
            OtherRouteView.Ready(assessment(RouteVariant.SHORTEST)),
        )
        assertEquals(listOf(RouteVariant.CLASSIC, RouteVariant.MARKED, RouteVariant.AVOID_ROADS, RouteVariant.SHORTEST), o.map { it.variant })
        assertEquals(listOf(false, false, true, false), o.map { it.selected })
        assertTrue(o[2].state is VariantOptionState.Retained)
    }

    @Test
    fun everyStateHasItsRowAndItsSelectability() {
        val o = options(
            RouteVariant.CLASSIC,
            OtherRouteView.Ready(assessment(RouteVariant.MARKED, same = true)),
            OtherRouteView.Computing(RouteVariant.AVOID_ROADS),
            OtherRouteView.Unavailable(RouteVariant.SHORTEST),
        )
        assertEquals(VariantOptionState.Retained, o[0].state)
        assertEquals(VariantOptionState.SameTrack(RouteVariant.CLASSIC), o[1].state)
        assertEquals(VariantOptionState.Computing, o[2].state)
        assertEquals(VariantOptionState.Unavailable, o[3].state)
        assertEquals("seul le retenu s'active, avec les prêts", listOf(true, false, false, false), o.map { it.selectable })
    }

    @Test
    fun aReadyVariantIsSelectableProposedOrNotAndNotRequestedReadsAsComputing() {
        val o = options(
            RouteVariant.CLASSIC,
            OtherRouteView.Ready(assessment(RouteVariant.MARKED, proposed = false)),
            OtherRouteView.Ready(assessment(RouteVariant.AVOID_ROADS, proposed = true)),
            OtherRouteView.NotRequested(RouteVariant.SHORTEST),
        )
        assertTrue(o[1].selectable && o[1].state is VariantOptionState.Ready)
        assertTrue(o[2].selectable)
        assertEquals(VariantOptionState.Computing, o[3].state)
        assertFalse(o[3].selectable)
    }

    @Test
    fun aDuplicateOfAnotherNamesThatOneAndTheSameAsTheRetainedWins() {
        val o = options(
            RouteVariant.CLASSIC,
            OtherRouteView.Ready(assessment(RouteVariant.MARKED)),
            OtherRouteView.Ready(assessment(RouteVariant.AVOID_ROADS, duplicateOf = RouteVariant.MARKED)),
            OtherRouteView.Ready(assessment(RouteVariant.SHORTEST, same = true, duplicateOf = RouteVariant.MARKED)),
        )
        assertEquals(VariantOptionState.SameTrack(RouteVariant.MARKED), o[2].state)
        assertEquals(VariantOptionState.SameTrack(RouteVariant.CLASSIC), o[3].state)
    }

    // --- Avertissements ---

    private fun leg(id: Long, difficult: List<DifficultPassage>, points: Int = 6, mode: LegMode = LegMode.TRAILS) = RouteLeg(
        id,
        mode,
        LegState.Computed(List(points) { TrackPoint(45.0 + it * 0.001, 6.0, null, null) }, RouteVariant.CLASSIC, null, difficult),
    )

    private fun draft(vararg legs: RouteLeg) =
        RouteDraft(List(legs.size + 1) { Pts.A.copy(latitude = 45.0 + it * 0.01) }, legs.toList())

    @Test
    fun aLegWithTwoPassagesGivesOneLineWithTheCumulatedLengthAndTheHighestGrade() {
        val d = draft(leg(1, listOf(DifficultPassage(0, 2, 4, 120.4), DifficultPassage(3, 5, 5, 230.4))))
        assertEquals(listOf(DifficultWarning(1, 351, 5, passages = 2)), difficultWarnings(d))
    }

    @Test
    fun twoLegsGiveTwoLinesInOrderAndALegWithoutPassageGivesNone() {
        val d = draft(
            leg(1, listOf(DifficultPassage(0, 1, 4, 350.0))),
            leg(2, emptyList()),
            leg(3, listOf(DifficultPassage(2, 4, 6, 60.0))),
        )
        assertEquals(listOf(DifficultWarning(1, 350, 4), DifficultWarning(3, 60, 6)), difficultWarnings(d))
    }

    @Test
    fun noPassageAnInvalidOneOrAnUncomputedLegGiveNoLine() {
        assertEquals(emptyList<DifficultWarning>(), difficultWarnings(RouteDraft.EMPTY))
        assertEquals(emptyList<DifficultWarning>(), difficultWarnings(draft(leg(1, emptyList()))))
        assertEquals("indice hors du tracé : écarté", emptyList<DifficultWarning>(), difficultWarnings(draft(leg(1, listOf(DifficultPassage(2, 9, 4, 50.0))))))
        val computing = RouteDraft(listOf(Pts.A, Pts.B), listOf(RouteLeg(1, LegMode.TRAILS, LegState.Computing)))
        assertEquals(emptyList<DifficultWarning>(), difficultWarnings(computing))
    }
}
