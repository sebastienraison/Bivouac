package com.bivouac.app.route

import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import com.bivouac.app.route.Pts.D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-23 (lot C) : du brouillon à la trace (points d'appui) et retour, puis chargement du brouillon
 * dans le contrôleur. Coordonnées génériques, inventées.
 */
class RouteDraftAnchorsTest {

    private fun tp(lat: Double, lon: Double, ele: Double = 1000.0) = TrackPoint(lat, lon, ele, null)

    private fun leg(id: Long, pts: List<TrackPoint>, mode: LegMode = LegMode.TRAILS) =
        RouteLeg(id, mode, LegState.Computed(pts))

    /** Trace, brouillon relu, réassemblage : mêmes points, mêmes appuis, mêmes modes, idempotent. */
    private fun assertRoundTrip(draft: RouteDraft): HikeTrack {
        val track = draft.toHikeTrack("Parcours")!!
        assertNotNull("la trace porte ses points d'appui", track.anchors)
        assertEquals(draft.points.size, track.anchors!!.size)
        val back = RouteDraft.fromHikeTrack(track)!!
        assertTrue(back.isComplete)
        assertEquals("réassemblage exact", track.points, back.assembledPoints())
        assertEquals(draft.assembledPoints(), back.assembledPoints())
        assertEquals(draft.points, back.points)
        assertEquals(draft.legs.map { it.mode }, back.legs.map { it.mode })
        assertEquals(draft.isLoop, back.isLoop)
        assertEquals("deuxième aller-retour identique", track, back.toHikeTrack("Parcours"))
        return track
    }

    @Test
    fun mergedJunctions() {
        // Chaque tronçon commence exactement où finit le précédent : jonctions fusionnées.
        val ab = listOf(tp(45.0, 6.0), tp(45.005, 6.001), tp(45.01, 6.0))
        val bc = listOf(tp(45.01, 6.0), tp(45.01, 6.005), tp(45.01, 6.01))
        val cd = listOf(tp(45.01, 6.01), tp(45.005, 6.011), tp(45.0, 6.01))
        val track = assertRoundTrip(RouteDraft(listOf(A, B, C, D), listOf(leg(1, ab), leg(2, bc), leg(3, cd))))
        assertEquals(7, track.points.size)
        assertEquals(listOf(0, 2, 4, 6), track.anchors!!.map { it.pointIndex })
        assertEquals(listOf(AnchorNext.TRAIL, AnchorNext.TRAIL, AnchorNext.TRAIL, null), track.anchors!!.map { it.next })
        assertEquals(A.latitude, track.anchors!![0].latitude, 0.0)
    }

    @Test
    fun junctionsNotMerged() {
        // Extrémités qui ne coïncident pas (accrochage différent) : rien n'est fusionné.
        val ab = listOf(tp(45.0001, 6.0), tp(45.005, 6.001), tp(45.0099, 6.0))
        val bc = listOf(tp(45.0101, 6.0), tp(45.01, 6.005), tp(45.0099, 6.01))
        val cd = listOf(tp(45.0101, 6.0101), tp(45.0, 6.0101))
        val track = assertRoundTrip(RouteDraft(listOf(A, B, C, D), listOf(leg(1, ab), leg(2, bc), leg(3, cd))))
        assertEquals(8, track.points.size)
        assertEquals("appui sur le dernier point du tronçon qui arrive", listOf(0, 2, 5, 7), track.anchors!!.map { it.pointIndex })
    }

    @Test
    fun loopWithAStraightLeg() {
        // A -> B par les sentiers (accroché), B -> C en ligne droite (positions posées exactes),
        // C -> A par les sentiers ; boucle fermée sur le départ. Jonctions B et C non fusionnées.
        val ab = listOf(tp(45.0001, 6.0001), tp(45.005, 6.001), tp(45.0099, 6.0001))
        // Les bouts d'un tronçon droit construit dans l'app n'ont pas d'altitude (lot F1) : avec
        // elle, la relecture (le tronçon commence alors au dernier point du tronçon précédent, et
        // le point posé devient « intérieur ») en ferait une altitude du modèle (lot F2, marqueur).
        val bc = listOf(TrackPoint(B.latitude, B.longitude, null, null), TrackPoint(C.latitude, C.longitude, null, null))
        val ca = listOf(tp(45.0099, 6.0099), tp(45.005, 6.005), tp(45.0001, 6.0001))
        val draft = RouteDraft(
            listOf(A, B, C, A),
            listOf(leg(1, ab), leg(2, bc, LegMode.STRAIGHT), leg(3, ca)),
        )
        assertTrue(draft.isLoop)
        val track = assertRoundTrip(draft)
        val anchors = track.anchors!!
        assertEquals(listOf(AnchorNext.TRAIL, AnchorNext.STRAIGHT, AnchorNext.TRAIL, null), anchors.map { it.next })
        assertEquals("dernier appui posé sur le départ", anchors.first().latitude, anchors.last().latitude, 0.0)
        assertEquals(anchors.first().longitude, anchors.last().longitude, 0.0)
    }

    @Test
    fun aLegOfASinglePointGivesAnOrdinaryTrack() {
        // Indices non strictement croissants : la trace reste remise, sans point d'appui.
        val ab = listOf(tp(45.0, 6.0), tp(45.01, 6.0))
        val bc = listOf(tp(45.01, 6.0))
        val track = RouteDraft(listOf(A, B, C), listOf(leg(1, ab), leg(2, bc))).toHikeTrack("x")!!
        assertEquals(2, track.points.size)
        assertNull(track.anchors)
        assertNull(RouteDraft.fromHikeTrack(track))
    }

    @Test
    fun aTrackWithoutAnchorsGivesNoDraft() {
        assertNull(RouteDraft.fromHikeTrack(HikeTrack("x", listOf(tp(45.0, 6.0), tp(45.01, 6.0)))))
    }

    // --- Chargement dans le contrôleur ---

    private fun savedDraft(): RouteDraft {
        val ab = listOf(tp(45.0, 6.0), tp(45.005, 6.001), tp(45.01, 6.0))
        val bc = listOf(tp(45.01, 6.0), tp(45.01, 6.01))
        val track = RouteDraft(listOf(A, B, C), listOf(leg(1, ab), leg(2, bc, LegMode.STRAIGHT))).toHikeTrack("x")!!
        return RouteDraft.fromHikeTrack(track)!!
    }

    @Test
    fun loadKeepsComputedLegsWithAnEmptyUndoStackAndNoComputation() {
        val h = ControllerHarness()
        // Un brouillon en cours, avec un calcul en vol et une pile d'annulation non vide.
        h.controller.addPoint(D)
        h.controller.addPoint(A)
        h.run()
        val inFlight = h.engine.calls.single()
        assertTrue(h.controller.canUndo.value)

        val loaded = savedDraft()
        assertTrue(h.controller.load(loaded))
        h.run()

        assertFalse(h.controller.canUndo.value)
        assertFalse("pile vide", h.controller.undo())
        assertEquals(loaded.points, h.draft.points)
        assertEquals(loaded.legs.map { it.mode to it.state }, h.draft.legs.map { it.mode to it.state })
        assertTrue(h.draft.isComplete)
        assertEquals("aucun calcul lancé", 1, h.engine.calls.size)
        assertTrue("le calcul en vol est abandonné", inFlight.cancelled)
        assertEquals(loaded.assembledPoints(), h.draft.assembledPoints())
        val ids = h.draft.legs.map { it.id }
        assertEquals(ids.distinct().size, ids.size)
        assertTrue("ids neufs, au-delà de ceux déjà attribués", ids.all { it > 1L })

        // Une modification après chargement recalcule seulement les tronçons touchés.
        assertTrue(h.controller.setLegMode(1, LegMode.TRAILS))
        h.run()
        assertEquals(2, h.engine.calls.size)
        assertTrue(h.controller.undo())
        assertEquals(loaded.legs.map { it.state }, h.draft.legs.map { it.state })
    }

    @Test
    fun loadRefusesAnIncompleteDraft() {
        val h = ControllerHarness()
        val incomplete = RouteDraft(listOf(A, B), listOf(RouteLeg(1, LegMode.TRAILS, LegState.Computing)))
        assertFalse(h.controller.load(incomplete))
        assertFalse(h.controller.load(RouteDraft.EMPTY))
        h.run()
        assertEquals(RouteDraft.EMPTY, h.draft)
        assertTrue(h.engine.calls.isEmpty())
    }
}
