package com.bivouac.app.route

import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.TrackStatsCalculator
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-258 (lot R1b) : la règle de proposition, fonction pure. Tracés et mesures inventés. */
class RouteProposalTest {

    private val classic = RouteVariant.CLASSIC
    private val marked = RouteVariant.MARKED
    private val avoid = RouteVariant.AVOID_ROADS
    private val shortest = RouteVariant.SHORTEST

    /** Un tracé à peu près nord-sud, décalé de [shiftDegrees] de longitude (0,001 degré : environ 78 m). */
    private fun track(shiftDegrees: Double = 0.0) = (0..20).map { TrackPoint(45.0 + it * 0.001, 6.0 + shiftDegrees, 1000.0 + it, null) }

    private val far = 0.001
    private val near = 0.00005 // environ 4 m

    private fun retained(
        variant: RouteVariant = classic,
        length: Double = 2000.0,
        road: Double = 600.0,
        marked: Double = 300.0,
        sac: Int = 0,
        withMeasures: Boolean = true,
    ) = LegState.Computed(track(), variant, if (withMeasures) measures(length, road, marked, sac) else null)

    private fun ready(shift: Double, m: LegMeasures?) = OtherRoute.Ready(track(shift), m, emptyList())

    private fun assess(
        r: LegState.Computed,
        others: Map<RouteVariant, OtherRoute>,
        percent: Int = 10,
    ) = RouteProposal.assess(r, others, percent).associateBy { it.variant }

    // --- Même tracé ---

    @Test
    fun anOtherRouteOnTheSameTrackIsNeverProposed() {
        val a = assess(
            retained(),
            mapOf(
                marked to ready(near, measures(2000.0, 600.0, 1500.0)),
                shortest to ready(near, measures(900.0, 600.0, 300.0)),
                avoid to ready(far, measures(2000.0, 0.0, 300.0)),
            ),
        )
        assertTrue(a.getValue(marked).sameAsRetained)
        assertFalse(a.getValue(marked).proposed)
        assertFalse(a.getValue(shortest).proposed)
        assertFalse(a.getValue(avoid).sameAsRetained)
        assertTrue(a.getValue(avoid).proposed)
    }

    @Test
    fun sameTrackIsTenMetersOrLess() {
        val r = retained()
        val just = OtherRoute.Ready(track(0.0).map { it.copy(longitude = it.longitude + 0.00012) }, measures(2000.0), emptyList()) // environ 9,4 m
        val over = OtherRoute.Ready(track(0.0).map { it.copy(longitude = it.longitude + 0.00014) }, measures(2000.0), emptyList()) // environ 10,9 m
        val a = assess(r, mapOf(marked to just, avoid to over))
        assertTrue(a.getValue(marked).sameAsRetained)
        assertFalse(a.getValue(avoid).sameAsRetained)
    }

    // --- Bénéfices, seuil et plancher ---

    private fun markedWith(benefit: Double, length: Double = 2000.0, percent: Int = 10) =
        assess(retained(length = length, marked = 300.0), mapOf(marked to ready(far, measures(length, 600.0, 300.0 + benefit))), percent).getValue(marked)

    @Test
    fun markedBenefitIsMeasuredInExtraMarkedMetersAtTheThreshold() {
        assertTrue("juste au seuil : 10 % de 2000 m", markedWith(200.0).proposed)
        assertFalse("juste en dessous", markedWith(199.9).proposed)
        assertEquals(200.0, markedWith(200.0).benefitMeters!!, 1e-9)
        assertEquals(200.0, markedWith(200.0).markedDeltaMeters!!, 1e-9)
    }

    @Test
    fun avoidRoadsBenefitIsRoadMetersRemovedAndShortestIsLengthRemoved() {
        val r = retained()
        val a = assess(
            r,
            mapOf(
                avoid to ready(far, measures(2000.0, road = 400.0, marked = 300.0)), // 200 m de route en moins
                shortest to ready(2 * far, measures(1801.0, road = 600.0, marked = 300.0)), // 199 m de moins
            ),
        )
        assertTrue(a.getValue(avoid).proposed)
        assertEquals(200.0, a.getValue(avoid).benefitMeters!!, 1e-9)
        assertEquals(-200.0, a.getValue(avoid).roadDeltaMeters!!, 1e-9)
        assertFalse(a.getValue(shortest).proposed)
        assertEquals(199.0, a.getValue(shortest).benefitMeters!!, 1e-9)
        assertEquals(-199.0, a.getValue(shortest).lengthDeltaMeters!!, 1e-9)
        val b = assess(r, mapOf(shortest to ready(far, measures(1800.0, 600.0, 300.0))))
        assertTrue("200 m de moins : au seuil", b.getValue(shortest).proposed)
    }

    @Test
    fun aShortLegNeedsAtLeastFiftyMetersWhateverThePercentage() {
        // 400 m : 10 % font 40 m, 5 % font 20 m ; le plancher de 50 m s'applique.
        assertFalse(markedWith(45.0, length = 400.0).proposed)
        assertFalse(markedWith(49.9, length = 400.0, percent = 5).proposed)
        assertTrue(markedWith(50.0, length = 400.0).proposed)
        assertTrue(markedWith(50.0, length = 400.0, percent = 5).proposed)
        // 3000 m : 5 % font 150 m, au-dessus du plancher.
        assertFalse(markedWith(149.0, length = 3000.0, percent = 5).proposed)
        assertTrue(markedWith(150.0, length = 3000.0, percent = 5).proposed)
    }

    @Test
    fun theThreeThresholdsTwentyTenAndFive() {
        for ((benefit, expected) in listOf(
            150.0 to listOf(false, false, true),
            250.0 to listOf(false, true, true),
            450.0 to listOf(true, true, true),
        )) {
            val got = listOf(20, 10, 5).map { markedWith(benefit, percent = it).proposed }
            assertEquals("bénéfice $benefit m", expected, got)
        }
    }

    // --- Classique, doublons, mesures absentes ---

    @Test
    fun classicIsProposedAsSoonAsItsTrackDiffersEvenWithoutMeasures() {
        val r = retained(variant = marked, withMeasures = false)
        val a = assess(r, mapOf(classic to ready(far, null), avoid to ready(2 * far, null)))
        assertTrue(a.getValue(classic).proposed)
        assertFalse("sans mesures, pas de bénéfice", a.getValue(avoid).proposed)
        assertNull(a.getValue(avoid).benefitMeters)
        assertNull(a.getValue(avoid).lengthDeltaMeters)
        val same = assess(retained(variant = marked), mapOf(classic to ready(near, measures(2000.0))))
        assertFalse("même tracé : jamais proposé", same.getValue(classic).proposed)
    }

    @Test
    fun withoutMeasuresOnEitherSideNoBenefitIsComputable() {
        val noRetained = assess(retained(withMeasures = false), mapOf(marked to ready(far, measures(2000.0, 600.0, 1900.0))))
        assertFalse(noRetained.getValue(marked).proposed)
        assertNull(noRetained.getValue(marked).markedDeltaMeters)
        val noOther = assess(retained(), mapOf(marked to ready(far, null)))
        assertFalse(noOther.getValue(marked).proposed)
        assertNull(noOther.getValue(marked).sac)
    }

    @Test
    fun twoOtherRoutesOnTheSameTrackProposeOnlyTheFirstInOrder() {
        val m = measures(1700.0, road = 100.0, marked = 1500.0) // qualifie pour les trois
        val a = assess(retained(), mapOf(marked to ready(far, m), avoid to ready(far, m), shortest to ready(far, m)))
        assertTrue(a.getValue(marked).proposed)
        assertNull(a.getValue(marked).duplicateOf)
        assertFalse(a.getValue(avoid).proposed)
        assertEquals(marked, a.getValue(avoid).duplicateOf)
        assertFalse(a.getValue(shortest).proposed)
        assertEquals(marked, a.getValue(shortest).duplicateOf)

        val c = assess(retained(variant = shortest), mapOf(classic to ready(far, measures(2000.0)), marked to ready(far, m)))
        assertTrue("le Classique passe avant", c.getValue(classic).proposed)
        assertFalse(c.getValue(marked).proposed)
        assertEquals(classic, c.getValue(marked).duplicateOf)
    }

    @Test
    fun aDuplicateIsProposedWhenTheFirstOneDoesNotQualify() {
        val a = assess(
            retained(),
            mapOf(
                marked to ready(far, measures(2000.0, 600.0, 310.0)), // 10 m de balisé en plus : pas proposé
                avoid to ready(far, measures(2000.0, 100.0, 300.0)), // 500 m de route en moins : proposé
            ),
        )
        assertFalse(a.getValue(marked).proposed)
        assertTrue(a.getValue(avoid).proposed)
        assertEquals(marked, a.getValue(avoid).duplicateOf)
    }

    @Test
    fun onlyReadyRoutesAreAssessedInTheOrderOfTheVariants() {
        val a = RouteProposal.assess(
            retained(),
            mapOf(shortest to ready(far, measures(1000.0)), marked to OtherRoute.Computing, avoid to OtherRoute.Unavailable),
            10,
        )
        assertEquals(listOf(shortest), a.map { it.variant })
    }

    // --- Cote ---

    @Test
    fun theHighestGradeIsGivenWhenItIsFourOrMoreAndAboveTheRetainedOne() {
        fun sac(retained: Int, other: Int) =
            assess(retained(sac = retained), mapOf(marked to ready(far, measures(2000.0, 600.0, 300.0, other)))).getValue(marked).sac
        assertEquals(5, sac(3, 5))
        assertEquals(4, sac(0, 4))
        assertNull("égale", sac(5, 5))
        assertNull("plus basse", sac(5, 4))
        assertNull("au-dessus du retenu mais sous 4", sac(1, 3))
    }

    // --- Statistiques et vues ---

    @Test
    fun anAssessmentGivesTheStatsOfItsTrackByTheUsualCalculation() {
        val a = assess(retained(), mapOf(marked to ready(far, measures(2000.0)))).getValue(marked)
        val calibration = SpeedCalibration.DEFAULT
        assertEquals(TrackStatsCalculator.compute(a.points, calibration), a.stats(calibration))
    }

    @Test
    fun legOthersGivesTheFourStatesAndNothingForAStraightOrUncomputedLeg() {
        val ready = ready(far, measures(1000.0, 600.0, 300.0))
        val leg = RouteLeg(
            1, LegMode.TRAILS, retained(),
            others = mapOf(marked to ready, avoid to OtherRoute.Computing, shortest to OtherRoute.Unavailable),
        )
        val draft = RouteDraft(listOf(Pts.A, Pts.B), listOf(leg))
        val views = draft.legOthers(0, 10)!!
        assertEquals(classic, views.retained)
        assertEquals(listOf(classic, marked, avoid, shortest), listOf(classic) + views.others.map { it.variant })
        assertEquals(OtherRouteView.NotRequested(classic).variant, RouteVariant.CLASSIC)
        assertTrue(views.others[0] is OtherRouteView.Ready)
        assertEquals(OtherRouteView.Computing(avoid), views.others[1])
        assertEquals(OtherRouteView.Unavailable(shortest), views.others[2])
        val notAsked = RouteDraft(listOf(Pts.A, Pts.B), listOf(leg.copy(others = emptyMap()))).legOthers(0, 10)!!
        assertTrue(notAsked.others.all { it is OtherRouteView.NotRequested })
        assertNull(RouteDraft(listOf(Pts.A, Pts.B), listOf(leg.copy(mode = LegMode.STRAIGHT))).legOthers(0, 10))
        assertNull(RouteDraft(listOf(Pts.A, Pts.B), listOf(leg.copy(state = LegState.Computing))).legOthers(0, 10))
        assertNull(draft.legOthers(4, 10))
    }
}
