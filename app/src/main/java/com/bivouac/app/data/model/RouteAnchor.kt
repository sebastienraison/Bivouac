package com.bivouac.app.data.model

/** RIC-23 : comment le tronçon qui part d'un point d'appui rejoint le suivant. */
enum class AnchorNext { TRAIL, STRAIGHT }

/**
 * RIC-23 : un point d'appui d'un parcours créé dans Bivouac, ce qui permet de le rééditer après son
 * enregistrement.
 *
 * - [pointIndex] : indice, dans [HikeTrack.points], du point de la trace où il se trouve ;
 * - [latitude], [longitude] : la position posée par l'utilisateur, qui peut différer de celle de ce
 *   point (le service de routage l'accroche au réseau) ;
 * - [next] : le mode du tronçon qui le suit, null sur le dernier.
 */
data class RouteAnchor(
    val pointIndex: Int,
    val latitude: Double,
    val longitude: Double,
    val next: AnchorNext?,
) {
    companion object {

        /**
         * [anchors] tels quels s'ils respectent les invariants pour une trace de [pointCount] points,
         * null sinon (jamais d'exception) :
         * - au moins deux points d'appui ;
         * - le premier sur l'indice 0, le dernier sur le dernier indice ;
         * - indices strictement croissants ;
         * - un mode sur tous sauf le dernier, aucun sur le dernier ;
         * - positions finies, latitude dans [-90, 90], longitude dans [-180, 180].
         */
        fun validOrNull(anchors: List<RouteAnchor>?, pointCount: Int): List<RouteAnchor>? {
            if (anchors == null || anchors.size < 2) return null
            if (anchors.first().pointIndex != 0 || anchors.last().pointIndex != pointCount - 1) return null
            for (i in anchors.indices) {
                val a = anchors[i]
                if (i > 0 && a.pointIndex <= anchors[i - 1].pointIndex) return null
                val isLast = i == anchors.lastIndex
                if (isLast != (a.next == null)) return null
                if (!a.latitude.isFinite() || a.latitude !in -90.0..90.0) return null
                if (!a.longitude.isFinite() || a.longitude !in -180.0..180.0) return null
            }
            return anchors.toList()
        }
    }
}
