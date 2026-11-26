package com.bivouac.app.route

import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-258 (lot R1a) : l'itinéraire et les passages difficiles d'un tronçon, du brouillon à la trace et
 * retour. Coordonnées génériques.
 */
class RouteDraftPassagesTest {

    private fun p(i: Int) = TrackPoint(45.0 + i * 0.001, 6.0 + i * 0.002, 1000.0 + i, null)

    private fun pts(range: IntRange) = range.map(::p)

    private fun rp(i: Int) = RoutePoint(45.0 + i * 0.001, 6.0 + i * 0.002)

    private fun leg(id: Long, mode: LegMode, state: LegState) = RouteLeg(id, mode, state)

    private val passage = DifficultPassage(1, 3, 5, 120.0)

    /** Deux tronçons qui se rejoignent sur le même point : le second est de l'itinéraire MARKED et porte un passage. */
    private fun mergedDraft() = RouteDraft(
        listOf(rp(0), rp(2), rp(6)),
        listOf(
            leg(1, LegMode.TRAILS, LegState.Computed(pts(0..2))),
            leg(2, LegMode.TRAILS, LegState.Computed(pts(2..6), RouteVariant.MARKED, null, listOf(passage))),
        ),
    )

    @Test
    fun anUnflaggedLegIsClassicWithoutMeasuresOrPassages() {
        val state = LegState.Computed(pts(0..2))
        assertEquals(RouteVariant.CLASSIC, state.variant)
        assertEquals(null, state.measures)
        assertTrue(state.difficult.isEmpty())
    }

    @Test
    fun theAssembledProfileCarriesTheSamePointsAndPassagesAsTheTrack() {
        val draft = mergedDraft()
        val profile = draft.assembledProfile()!!
        val track = draft.toHikeTrack("T")!!
        assertEquals(track.points, profile.points)
        assertEquals(track.difficultPassages, profile.difficultPassages)
        assertEquals(listOf(DifficultPassage(3, 5, 5, 120.0)), profile.difficultPassages)
    }

    @Test
    fun noAssembledProfileWhileALegIsNotComputed() {
        val draft = RouteDraft(listOf(rp(0), rp(2)), listOf(leg(1, LegMode.TRAILS, LegState.Computing)))
        assertEquals(null, draft.assembledProfile())
    }

    @Test
    fun theTrackCarriesTheVariantOnTheAnchorAndThePassageInAssembledPoints() {
        val track = mergedDraft().toHikeTrack("T")!!
        assertEquals(7, track.points.size)
        assertEquals(listOf(RouteVariant.CLASSIC, RouteVariant.MARKED, RouteVariant.CLASSIC), track.anchors!!.map { it.variant })
        assertEquals(listOf(0, 2, 6), track.anchors!!.map { it.pointIndex })
        // Le point 1 du second tronçon est l'indice 3 des points assemblés (le tronçon commence sur l'indice 2).
        assertEquals(listOf(DifficultPassage(3, 5, 5, 120.0)), track.difficultPassages)
    }

    @Test
    fun draftToTrackToDraftLosesNothing() {
        val draft = mergedDraft()
        val track = draft.toHikeTrack("T")!!
        val back = RouteDraft.fromHikeTrack(track)!!
        val first = back.legs[0].state as LegState.Computed
        val second = back.legs[1].state as LegState.Computed
        assertEquals(RouteVariant.CLASSIC, first.variant)
        assertTrue(first.difficult.isEmpty())
        assertEquals(RouteVariant.MARKED, second.variant)
        assertEquals(listOf(passage), second.difficult)
        assertEquals(pts(2..6), second.points)
        assertEquals(track, back.toHikeTrack("T"))
    }

    @Test
    fun aJunctionThatWasNotMergedKeepsThePassageToo() {
        // Le second tronçon ne commence pas où finit le premier : pas de fusion, l'indice se décale d'un cran.
        val draft = RouteDraft(
            listOf(rp(0), rp(2), rp(9)),
            listOf(
                leg(1, LegMode.TRAILS, LegState.Computed(pts(0..2))),
                leg(2, LegMode.TRAILS, LegState.Computed(pts(5..9), RouteVariant.SHORTEST, null, listOf(DifficultPassage(0, 2, 4, 40.0)))),
            ),
        )
        val track = draft.toHikeTrack("T")!!
        assertEquals(listOf(DifficultPassage(3, 5, 4, 40.0)), track.difficultPassages)
        val back = RouteDraft.fromHikeTrack(track)!!
        assertEquals(track, back.toHikeTrack("T"))
        assertEquals(RouteVariant.SHORTEST, (back.legs[1].state as LegState.Computed).variant)
    }

    @Test
    fun aStraightLegHasNoVariantAndNoPassage() {
        val draft = RouteDraft(
            listOf(rp(0), rp(2), rp(4)),
            listOf(
                leg(1, LegMode.STRAIGHT, LegState.Computed(pts(0..2), RouteVariant.MARKED, null, listOf(passage))),
                leg(2, LegMode.TRAILS, LegState.Computed(pts(2..4))),
            ),
        )
        val track = draft.toHikeTrack("T")!!
        assertEquals(AnchorNext.STRAIGHT, track.anchors!![0].next)
        assertEquals(RouteVariant.CLASSIC, track.anchors!![0].variant)
        val back = RouteDraft.fromHikeTrack(track)!!
        assertEquals(RouteVariant.CLASSIC, (back.legs[0].state as LegState.Computed).variant)
        assertTrue((back.legs[0].state as LegState.Computed).difficult.isEmpty())
    }

    @Test
    fun aPassageThatIsInvalidForItsLegIsLeftOutAlone() {
        val draft = mergedDraft().let {
            val bad = LegState.Computed(pts(2..6), RouteVariant.CLASSIC, null, listOf(DifficultPassage(2, 9, 5, 10.0), passage))
            it.copy(legs = listOf(it.legs[0], it.legs[1].copy(state = bad)))
        }
        val track = draft.toHikeTrack("T")!!
        assertEquals(listOf(DifficultPassage(3, 5, 5, 120.0)), track.difficultPassages)
        assertNotNull(track.anchors)
    }

    @Test
    fun aPassageAcrossAnAnchorBelongsToNoLeg() {
        val track = mergedDraft().toHikeTrack("T")!!.copy(difficultPassages = listOf(DifficultPassage(1, 4, 4, 50.0)))
        val back = RouteDraft.fromHikeTrack(track)!!
        assertTrue(back.legs.all { (it.state as LegState.Computed).difficult.isEmpty() })
    }

    @Test
    fun aTrackWithoutPassageGivesLegsWithout() {
        val back = RouteDraft.fromHikeTrack(RouteDraft(listOf(rp(0), rp(3)), listOf(leg(1, LegMode.TRAILS, LegState.Computed(pts(0..3))))).toHikeTrack("T")!!)!!
        assertTrue((back.legs[0].state as LegState.Computed).difficult.isEmpty())
    }
}
