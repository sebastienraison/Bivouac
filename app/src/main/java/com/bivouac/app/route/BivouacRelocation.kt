package com.bivouac.app.route

import com.bivouac.app.data.gpx.GeoMath
import com.bivouac.app.data.gpx.TrackGeometry
import com.bivouac.app.data.model.HikeTrack

/**
 * RIC-23 (lot C) : les bivouacs d'un parcours dont le tracé vient de changer.
 *
 * [trackPointIndices] : les nouveaux indices, dans la nouvelle trace, croissants et sans doublon
 * (comme la Planification les tient). [removedRanks] : les bivouacs retirés, désignés par leur rang
 * dans l'ordre d'origine (1 pour le premier), croissants, pour le dialogue du lot D.
 */
data class BivouacRelocation(val trackPointIndices: List<Int>, val removedRanks: List<Int>)

object BivouacRelocator {

    /** Décision de Seb (Q59 a, Q67) : au-delà, le bivouac est retiré. */
    const val MAX_DISTANCE_METERS = 200.0

    /**
     * Replace chaque bivouac de [bivouacIndices] (indices dans [oldTrack]) sur le point de
     * [newTrack] le plus proche de son ancienne position ([TrackGeometry.nearestPointIndex], le
     * premier en cas d'égalité), s'il en est à [MAX_DISTANCE_METERS] au plus. Fonction pure.
     *
     * Règles de la Planification sur les indices de bivouacs, appliquées ici
     * (GpxImportViewModel.addBivouacPoint, moveBivouacPoint) :
     * - jamais deux bivouacs sur le même point : traités dans l'ordre d'origine, un bivouac qui
     *   tomberait sur un point déjà pris est retiré ;
     * - liste tenue croissante : le résultat est trié, comme après un déplacement de bivouac.
     * Un indice d'origine hors de [oldTrack] (aucune position connue) est retiré aussi.
     */
    fun relocate(oldTrack: HikeTrack, bivouacIndices: List<Int>, newTrack: HikeTrack): BivouacRelocation {
        val kept = sortedSetOf<Int>()
        val removed = ArrayList<Int>()
        bivouacIndices.forEachIndexed { i, oldIndex ->
            val rank = i + 1
            val old = oldTrack.points.getOrNull(oldIndex)
            if (old == null || newTrack.points.isEmpty()) {
                removed += rank
                return@forEachIndexed
            }
            val nearest = TrackGeometry.nearestPointIndex(newTrack.points, old.latitude, old.longitude)
            val p = newTrack.points[nearest]
            val distance = GeoMath.haversineMeters(old.latitude, old.longitude, p.latitude, p.longitude)
            if (distance > MAX_DISTANCE_METERS || !kept.add(nearest)) removed += rank
        }
        return BivouacRelocation(kept.toList(), removed)
    }
}
