package com.bivouac.app.ui.route

import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.ControllerHarness
import com.bivouac.app.route.FakeRoutingEngine
import com.bivouac.app.route.LegState
import com.bivouac.app.route.LegWays
import com.bivouac.app.route.OtherAssessment
import com.bivouac.app.route.Pts
import com.bivouac.app.route.ProposalLevel
import com.bivouac.app.route.ways
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RIC-258 (lot R2) : la partie pure des étiquettes : seconde ligne, arrondi, accroche, empilement, repères. */
class VariantLabelsTest {

    private fun assessment(
        variant: RouteVariant,
        road: Double? = 0.0,
        marked: Double? = 0.0,
        length: Double? = 0.0,
        sac: Int? = null,
    ) = OtherAssessment(
        variant = variant,
        points = emptyList(),
        proposed = true,
        sameAsRetained = false,
        duplicateOf = null,
        benefitMeters = null,
        lengthDeltaMeters = length,
        roadDeltaMeters = road,
        markedDeltaMeters = marked,
        sac = sac,
    )

    // --- Arrondi ---

    @Test
    fun deltasAreRoundedToTenthsOfAKilometreWithFiftyMetersAsTheFirstTenth() {
        assertEquals(0, tenthsOfKm(49.9))
        assertEquals(1, tenthsOfKm(50.0))
        assertEquals(4, tenthsOfKm(-400.0))
        assertEquals(-3, signedTenthsOfKm(-300.0))
        assertEquals(4, signedTenthsOfKm(420.0))
        assertEquals(0, signedTenthsOfKm(-30.0))
        assertNull(signedTenthsOfKm(null))
    }

    // --- Seconde ligne ---

    @Test
    fun aGradeOfFourOrMoreComesFirstWhateverTheOtherGaps() {
        val a = assessment(RouteVariant.SHORTEST, road = -900.0, marked = 500.0, sac = 4)
        assertEquals(VariantDetail.Difficult(4), variantDetail(a))
        assertEquals(VariantDetail.Difficult(5), variantDetail(assessment(RouteVariant.AVOID_ROADS, road = -900.0, sac = 5)))
        assertEquals(VariantDetail.Difficult(6), variantDetail(assessment(RouteVariant.MARKED, marked = 900.0, sac = 6)))
    }

    @Test
    fun theOwnCriterionComesBeforeTheOthers() {
        val avoid = assessment(RouteVariant.AVOID_ROADS, road = -900.0, marked = 700.0)
        assertEquals(VariantDetail.LessRoad(9), variantDetail(avoid))
        val marked = assessment(RouteVariant.MARKED, road = -900.0, marked = 700.0)
        assertEquals(VariantDetail.MoreMarked(7), variantDetail(marked))
        assertEquals(VariantDetail.LessMarked(2), variantDetail(assessment(RouteVariant.MARKED, road = 0.0, marked = -200.0)))
        assertEquals(VariantDetail.MoreRoad(3), variantDetail(assessment(RouteVariant.AVOID_ROADS, road = 300.0, marked = 700.0)))
    }

    @Test
    fun withoutAnOwnCriterionTheRoadGapComesBeforeTheMarkedGap() {
        assertEquals(VariantDetail.LessRoad(5), variantDetail(assessment(RouteVariant.CLASSIC, road = -500.0, marked = 900.0)))
        assertEquals(VariantDetail.MoreMarked(9), variantDetail(assessment(RouteVariant.CLASSIC, road = 0.0, marked = 900.0)))
        assertEquals(VariantDetail.LessRoad(4), variantDetail(assessment(RouteVariant.SHORTEST, road = -400.0, marked = 0.0)))
    }

    @Test
    fun aGapThatRoundsToZeroIsNotWrittenAndTheNextOneTakesOver() {
        // Critère propre à 0,0 km (40 m) : on passe à l'écart de balisé.
        assertEquals(VariantDetail.MoreMarked(6), variantDetail(assessment(RouteVariant.AVOID_ROADS, road = -40.0, marked = 600.0)))
        // 50 m s'arrondit à 0,1 km : il s'écrit.
        assertEquals(VariantDetail.LessRoad(1), variantDetail(assessment(RouteVariant.AVOID_ROADS, road = -50.0)))
    }

    @Test
    fun withNothingLeftThereIsNoSecondLine() {
        assertNull(variantDetail(assessment(RouteVariant.SHORTEST, road = 0.0, marked = 0.0)))
        assertNull(variantDetail(assessment(RouteVariant.SHORTEST, road = -30.0, marked = 49.0)))
        assertNull(variantDetail(assessment(RouteVariant.CLASSIC, road = null, marked = null)))
    }

    // --- Accroche ---

    private fun tp(lat: Double, lon: Double) = TrackPoint(lat, lon, null, null)

    @Test
    fun theAnchorIsTheVertexFarthestFromTheSolidTrack() {
        val retained = listOf(tp(45.000, 6.000), tp(45.010, 6.000))
        val other = listOf(tp(45.000, 6.000), tp(45.003, 6.001), tp(45.005, 6.004), tp(45.007, 6.002), tp(45.010, 6.000))
        assertEquals(2, farthestVertexIndex(other, retained))
        assertEquals("rien à comparer : le premier", 0, farthestVertexIndex(other, emptyList()))
        assertEquals(0, farthestVertexIndex(listOf(tp(45.0, 6.0)), retained))
    }

    @Test
    fun aLongTrackIsSampledButTheFarthestRegionIsStillFound() {
        val retained = listOf(tp(45.000, 6.000), tp(45.100, 6.000))
        // Un détour de 200 sommets, culminant au 1000e : l'échantillon (un sommet sur 11) le trouve, à quelques sommets près.
        val other = List(2001) { i -> tp(45.0 + i * 0.00005, 6.0 + 0.0001 + maxOf(0, 100 - kotlin.math.abs(i - 1000)) * 0.0001) }
        val found = farthestVertexIndex(other, retained)
        assertTrue("trouvé : $found", found in 990..1010)
    }

    // --- Empilement ---

    @Test
    fun twoLabelsThatDoNotOverlapKeepTheirPlace() {
        val boxes = VariantLabelLayout.stack(
            listOf(VariantLabelLayout.Anchor(100f, 100f, 80f, 40f), VariantLabelLayout.Anchor(300f, 100f, 80f, 40f)),
            baseOffset = 8f,
            gap = 4f,
        )
        assertEquals(LabelBox(60f, 52f, 140f, 92f), boxes[0])
        assertEquals(LabelBox(260f, 52f, 340f, 92f), boxes[1])
    }

    @Test
    fun aLabelThatWouldOverlapGoesJustAboveTheOneAlreadyPlaced() {
        val boxes = VariantLabelLayout.stack(
            listOf(VariantLabelLayout.Anchor(100f, 100f, 80f, 40f), VariantLabelLayout.Anchor(120f, 110f, 80f, 40f)),
            baseOffset = 8f,
            gap = 4f,
        )
        assertEquals(LabelBox(60f, 52f, 140f, 92f), boxes[0])
        assertTrue(!boxes[0].overlaps(boxes[1]))
        assertEquals("juste au-dessus, avec l'écart", 52f - 4f, boxes[1].bottom, 0.001f)
        assertEquals("elle garde l'abscisse de son point", 120f, (boxes[1].left + boxes[1].right) / 2, 0.001f)
    }

    @Test
    fun threeLabelsOnTheSamePointFormAColumn() {
        val anchors = List(3) { VariantLabelLayout.Anchor(100f, 100f, 80f, 40f) }
        val boxes = VariantLabelLayout.stack(anchors, baseOffset = 8f, gap = 4f)
        assertTrue(boxes.indices.all { i -> boxes.indices.all { j -> i == j || !boxes[i].overlaps(boxes[j]) } })
        assertEquals(listOf(92f, 48f, 4f), boxes.map { it.bottom })
    }

    @Test
    fun edgesThatOnlyTouchDoNotOverlapAndABoxContainsItsEdgesWithTheSlop() {
        assertTrue(!LabelBox(0f, 0f, 10f, 10f).overlaps(LabelBox(10f, 0f, 20f, 10f)))
        val box = LabelBox(0f, 0f, 10f, 10f)
        assertTrue(box.contains(10f, 10f))
        assertTrue(!box.contains(11f, 5f))
        assertTrue(box.contains(11f, 5f, slop = 2f))
    }

    // --- Étiquettes d'un brouillon et repères ---

    private fun waysOf(call: FakeRoutingEngine.Call): LegWays = when (call.variant) {
        RouteVariant.CLASSIC -> ways(2000.0, road = 600.0, marked = 300.0)
        RouteVariant.MARKED -> ways(2100.0, road = 600.0, marked = 900.0, sac = 4, difficult = listOf(DifficultPassage(1, 2, 4, 80.0)))
        RouteVariant.AVOID_ROADS -> ways(2300.0, road = 100.0, marked = 300.0)
        RouteVariant.SHORTEST -> ways(1700.0, road = 600.0, marked = 300.0)
    }

    private fun computedHarness(): ControllerHarness {
        val h = ControllerHarness()
        h.controller.addPoint(Pts.A)
        h.controller.addPoint(Pts.B)
        h.run()
        var rounds = 0
        while (h.engine.pending().isNotEmpty() && rounds++ < 100) {
            h.engine.pending().forEach { it.succeed(ways = waysOf(it)) }
            h.run()
        }
        return h
    }

    @Test
    fun theLabelsOfAProposedLegCarryTheLengthGapTheDetailAndAnAnchorOnTheirOwnTrack() {
        val h = computedHarness()
        val labels = variantLabels(h.draft, h.draft.proposedLegIndices, ProposalLevel.NORMAL.thresholdPercent)
        assertEquals(listOf(RouteVariant.MARKED, RouteVariant.AVOID_ROADS, RouteVariant.SHORTEST), labels.map { it.variant })
        assertTrue(labels.all { it.legIndex == 0 })
        assertEquals(listOf(1, 3, -3), labels.map { it.lengthDeltaTenthsKm })
        assertEquals(
            listOf(VariantDetail.Difficult(4), VariantDetail.LessRoad(5), null),
            labels.map { it.detail },
        )
        assertTrue(labels.all { it.anchor in it.points })
    }

    @Test
    fun theThresholdOfTheSettingDecidesWhichOthersGetALabel() {
        val h = computedHarness()
        val few = variantLabels(h.draft, h.draft.proposedLegIndices, ProposalLevel.FEW.thresholdPercent)
        assertEquals("20 % de 2 000 m : 400 m ; Plus court n'en gagne que 300", listOf(RouteVariant.MARKED, RouteVariant.AVOID_ROADS), few.map { it.variant })
        val many = variantLabels(h.draft, h.draft.proposedLegIndices, ProposalLevel.MANY.thresholdPercent)
        assertEquals(3, many.size)
    }

    @Test
    fun noLabelsWithoutProposedLegsOrForAnUnknownLeg() {
        val h = computedHarness()
        assertEquals(emptyList<VariantLabel>(), variantLabels(h.draft, emptyList(), 10))
        assertEquals(emptyList<VariantLabel>(), variantLabels(h.draft, listOf(7), 10))
    }

    @Test
    fun theDifficultMarkersAreTheStartsOfThePassagesOfTheRetainedTracks() {
        val h = computedHarness()
        assertEquals("le Classique retenu n'a aucun passage difficile", emptyList<TrackPoint>(), difficultMarkerPoints(h.draft))
        assertTrue(h.controller.retain(0, RouteVariant.MARKED))
        val state = h.draft.legs[0].state as LegState.Computed
        assertEquals(listOf(state.points[1]), difficultMarkerPoints(h.draft))
    }
}
