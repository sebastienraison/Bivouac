package com.bivouac.app.data.model

/**
 * RIC-23 (lot Q) : le parcours dans l'autre sens, sans aucun recalcul d'itinéraire.
 *
 * - les points sont pris dans l'ordre inverse, chacun avec sa position et son altitude ;
 * - les horodatages sont retirés : une trace inversée n'en a plus (le sens de marche enregistré ne
 *   vaut plus) ;
 * - les points d'appui sont retournés : l'indice `i` devient `n - 1 - i`, et le mode d'un tronçon
 *   reste attaché au même tronçon, donc passe au point d'appui qui le précède dans le nouveau sens ;
 *   le dernier n'en porte pas. Les invariants de [RouteAnchor.validOrNull] tiennent. Il en va de même
 *   de l'itinéraire du tronçon ([RouteAnchor.variant], RIC-258) ;
 * - les passages difficiles gardent leur cote et leur longueur, leur début devient leur ancienne fin
 *   (`n - 1 - fin`) et leur fin leur ancien début ;
 * - le nom et le marqueur d'origine de l'altitude ([HikeTrack.elevationEstimated]) sont conservés.
 *
 * Deux inversions de suite redonnent la trace de départ, horodatages mis à part.
 */
internal fun reversedTrack(track: HikeTrack): HikeTrack {
    val last = track.points.lastIndex
    val points = track.points.asReversed().map { it.copy(time = null) }
    val anchors = track.anchors?.let { original ->
        val reversed = original.asReversed()
        reversed.mapIndexed { j, anchor ->
            RouteAnchor(
                pointIndex = last - anchor.pointIndex,
                latitude = anchor.latitude,
                longitude = anchor.longitude,
                // Le tronçon qui part de ce point dans le nouveau sens est celui qui, dans l'ancien,
                // arrivait sur lui : le mode du point d'appui précédent.
                next = if (j == reversed.lastIndex) null else original[original.lastIndex - j - 1].next,
                variant = if (j == reversed.lastIndex) RouteVariant.CLASSIC else original[original.lastIndex - j - 1].variant,
            )
        }
    }
    val passages = track.difficultPassages.map {
        it.copy(startIndex = last - it.endIndex, endIndex = last - it.startIndex)
    }
    return track.copy(points = points, anchors = anchors, difficultPassages = passages)
}

/**
 * Les bivouacs d'une trace de [pointCount] points inversée : même endroit (l'indice `i` devient
 * `n - 1 - i`), ordre inversé, identifiants conservés.
 */
internal fun reversedBivouacPoints(bivouacs: List<BivouacPoint>, pointCount: Int): List<BivouacPoint> =
    bivouacs
        .map { it.copy(trackPointIndex = pointCount - 1 - it.trackPointIndex) }
        .sortedBy { it.trackPointIndex }
