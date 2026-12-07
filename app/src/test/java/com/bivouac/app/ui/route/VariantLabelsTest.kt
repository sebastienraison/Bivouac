package com.bivouac.app.ui.route

import com.bivouac.app.data.gpx.TrackStats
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

/** RIC-258 (lots R2 et R2b) : la partie pure des étiquettes : gain, inconvénient, arrondi, accroche, empilement, repères. */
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
    fun lengthsAreRoundedToTenthsOfAKilometreAndAscentToTenMeters() {
        assertEquals(0, tenthsOfKm(49.9))
        assertEquals(1, tenthsOfKm(50.0))
        assertEquals(4, tenthsOfKm(-400.0))
        assertEquals(0, ascentRounded(4.9))
        assertEquals(10, ascentRounded(5.0))
        assertEquals(200, ascentRounded(-204.0))
        assertEquals(210, ascentRounded(205.0))
    }

    private fun stats(gain: Double, available: Boolean = true) = TrackStats(1000.0, gain, 0.0, 10, elevationAvailable = available)

    @Test
    fun theAscentGapNeedsAnUsableAltitudeOnBothTracks() {
        assertEquals(200.0, ascentDeltaMeters(stats(100.0), stats(300.0))!!, 0.001)
        assertEquals(-50.0, ascentDeltaMeters(stats(100.0), stats(50.0))!!, 0.001)
        assertNull(ascentDeltaMeters(stats(100.0, available = false), stats(300.0)))
        assertNull(ascentDeltaMeters(stats(100.0), stats(300.0, available = false)))
    }

    private fun note(
        variant: RouteVariant,
        retained: RouteVariant = RouteVariant.CLASSIC,
        length: Double? = 0.0,
        road: Double? = 0.0,
        marked: Double? = 0.0,
        ascent: Double? = null,
        rate: Double = 150.0,
        sac: Int? = null,
    ) = variantNote(assessment(variant, road = road, marked = marked, length = length, sac = sac), retained, ascent, rate)

    // --- Gain (première ligne) ---

    @Test
    fun eachOtherRouteGainsOnItsOwnCriterion() {
        assertEquals(VariantGain.LessLength(3), note(RouteVariant.SHORTEST, length = -300.0, road = -900.0, marked = 700.0).gain)
        assertEquals(VariantGain.MoreMarked(8), note(RouteVariant.MARKED, length = 100.0, road = -900.0, marked = 800.0).gain)
        assertEquals(VariantGain.LessRoad(9), note(RouteVariant.AVOID_ROADS, length = 400.0, road = -900.0, marked = 700.0).gain)
    }

    @Test
    fun aCriterionThatGoesTheWrongWayOrRoundsToZeroHasNoGain() {
        assertNull(note(RouteVariant.SHORTEST, length = 300.0).gain)
        assertNull(note(RouteVariant.SHORTEST, length = -40.0).gain)
        assertNull(note(RouteVariant.MARKED, marked = -500.0).gain)
        assertNull(note(RouteVariant.AVOID_ROADS, road = 49.0).gain)
        assertEquals(VariantGain.LessRoad(1), note(RouteVariant.AVOID_ROADS, road = -50.0).gain)
        assertNull("sans mesures", note(RouteVariant.SHORTEST, length = null).gain)
    }

    @Test
    fun theClassicGainsOnItsStrongestOfEffortRoadAndMarked() {
        // Le D+ pèse plus que la longueur : 200 m de D+ en moins à 150 m par km, c'est 1,3 km ; la longueur n'en vaut que 0,1.
        assertEquals(VariantGain.LessAscent(200), note(RouteVariant.CLASSIC, length = -100.0, ascent = -200.0).gain)
        // La longueur pèse plus : 1 km contre 100 m de D+ (0,7 km).
        assertEquals(VariantGain.LessLength(10), note(RouteVariant.CLASSIC, length = -1000.0, ascent = -100.0).gain)
        // La route en moins ou le balisé en plus l'emportent quand ils pèsent plus que l'effort.
        assertEquals(VariantGain.LessRoad(20), note(RouteVariant.CLASSIC, length = -100.0, road = -2000.0, marked = 500.0, ascent = -150.0).gain)
        assertEquals(VariantGain.MoreMarked(25), note(RouteVariant.CLASSIC, length = -100.0, road = -900.0, marked = 2500.0).gain)
        // Un D+ en plus ou une longueur en plus ne sont pas des gains.
        assertEquals(VariantGain.LessLength(2), note(RouteVariant.CLASSIC, length = -200.0, ascent = 300.0).gain)
    }

    @Test
    fun theClassicWithNoGainHasNone() {
        assertNull(note(RouteVariant.CLASSIC, length = 500.0, road = 300.0, marked = -200.0, ascent = 100.0).gain)
        assertNull("tout s'arrondit à zéro", note(RouteVariant.CLASSIC, length = -40.0, road = -30.0, marked = 20.0, ascent = -4.0).gain)
    }

    @Test
    fun theRateOfTheCalibrationWeighsTheAscent() {
        // 100 m de D+ en moins : 1,0 km à 100 m par km (devant 0,8 km de longueur), 0,5 km à 200 m par km (derrière).
        assertEquals(VariantGain.LessAscent(100), note(RouteVariant.CLASSIC, length = -800.0, ascent = -100.0, rate = 100.0).gain)
        assertEquals(VariantGain.LessLength(8), note(RouteVariant.CLASSIC, length = -800.0, ascent = -100.0, rate = 200.0).gain)
    }

    // --- Inconvénient (seconde ligne) ---

    @Test
    fun aGradeOfFourOrMoreComesBeforeTheEffort() {
        val c = note(RouteVariant.SHORTEST, length = -300.0, road = 900.0, marked = -500.0, ascent = 500.0, sac = 4)
        assertEquals(VariantCost.Difficult(4), c.cost)
        assertEquals(VariantCost.Difficult(5), note(RouteVariant.AVOID_ROADS, length = 900.0, sac = 5).cost)
        assertEquals(VariantCost.Difficult(6), note(RouteVariant.MARKED, sac = 6).cost)
    }

    @Test
    fun theEffortCostIsTheHeavierOfLengthAndAscentInItsOwnUnit() {
        // L'exemple relevé sur appareil : balisé à +0,1 km et +200 m de D+ : « 200 m de D+ en plus », à 150 comme à 100 m par km.
        assertEquals(VariantCost.MoreAscent(200), note(RouteVariant.MARKED, length = 100.0, marked = 800.0, ascent = 200.0, rate = 150.0).cost)
        assertEquals(VariantCost.MoreAscent(200), note(RouteVariant.MARKED, length = 100.0, marked = 800.0, ascent = 200.0, rate = 100.0).cost)
        // La longueur pèse plus : 0,9 km contre 30 m de D+.
        assertEquals(VariantCost.MoreLength(9), note(RouteVariant.AVOID_ROADS, length = 900.0, road = -900.0, ascent = 30.0).cost)
        // Le D+ en moins ne coûte rien.
        assertNull(note(RouteVariant.SHORTEST, length = -300.0, ascent = -100.0).cost)
    }

    @Test
    fun theEffortComesBeforeWhatTheRetainedOffered() {
        val c = note(RouteVariant.CLASSIC, retained = RouteVariant.MARKED, length = 500.0, marked = -1100.0)
        assertEquals(VariantCost.MoreLength(5), c.cost)
    }

    @Test
    fun whenTheRetainedIsMarkedTheLostMarkedComesAlone() {
        assertEquals(VariantCost.LessMarked(11), note(RouteVariant.CLASSIC, retained = RouteVariant.MARKED, road = 300.0, marked = -1100.0).cost)
        assertNull(note(RouteVariant.CLASSIC, retained = RouteVariant.MARKED, road = 300.0, marked = 0.0).cost)
    }

    @Test
    fun whenTheRetainedAvoidsRoadsTheRoadGainedBackComesAlone() {
        assertEquals(VariantCost.MoreRoad(9), note(RouteVariant.CLASSIC, retained = RouteVariant.AVOID_ROADS, road = 900.0, marked = -400.0).cost)
        assertNull(note(RouteVariant.CLASSIC, retained = RouteVariant.AVOID_ROADS, road = 0.0, marked = -400.0).cost)
    }

    @Test
    fun otherwiseTheRoadGainedBackComesBeforeTheLostMarked() {
        assertEquals(VariantCost.MoreRoad(4), note(RouteVariant.SHORTEST, road = 400.0, marked = -700.0, length = -300.0).cost)
        assertEquals(VariantCost.LessMarked(7), note(RouteVariant.SHORTEST, road = 0.0, marked = -700.0, length = -300.0).cost)
        assertEquals(VariantCost.MoreRoad(3), note(RouteVariant.MARKED, retained = RouteVariant.SHORTEST, road = 300.0, marked = 700.0).cost)
    }

    @Test
    fun withNothingLeftThereIsNoSecondLine() {
        assertNull(note(RouteVariant.SHORTEST, length = -300.0).cost)
        assertNull(note(RouteVariant.SHORTEST, length = -300.0, road = 40.0, marked = -49.0, ascent = 4.0).cost)
        assertNull(note(RouteVariant.CLASSIC, length = null, road = null, marked = null).cost)
    }

    @Test
    fun withoutUsableAltitudeTheAscentDoesNotCount() {
        assertEquals(VariantCost.MoreRoad(4), note(RouteVariant.MARKED, retained = RouteVariant.CLASSIC, road = 400.0, marked = 800.0, ascent = null).cost)
        assertEquals(VariantGain.LessLength(2), note(RouteVariant.CLASSIC, length = -200.0, ascent = null).gain)
    }

    @Test
    fun aZeroOrNegativeRateIgnoresTheAscentInsteadOfDividingByIt() {
        assertNull(note(RouteVariant.MARKED, marked = 800.0, ascent = 200.0, rate = 0.0).cost)
        assertEquals(VariantGain.LessLength(1), note(RouteVariant.CLASSIC, length = -100.0, ascent = -500.0, rate = -3.0).gain)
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
    fun theLabelsOfAProposedLegCarryTheGainTheCostAndAnAnchorOnTheirOwnTrack() {
        val h = computedHarness()
        val labels = variantLabels(h.draft, h.draft.proposedLegIndices, ProposalLevel.NORMAL.thresholdPercent)
        assertEquals(listOf(RouteVariant.MARKED, RouteVariant.AVOID_ROADS, RouteVariant.SHORTEST), labels.map { it.variant })
        assertTrue(labels.all { it.legIndex == 0 })
        assertEquals(listOf(VariantGain.MoreMarked(6), VariantGain.LessRoad(5), VariantGain.LessLength(3)), labels.map { it.note.gain })
        assertEquals(listOf(VariantCost.Difficult(4), VariantCost.MoreLength(3), null), labels.map { it.note.cost })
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
