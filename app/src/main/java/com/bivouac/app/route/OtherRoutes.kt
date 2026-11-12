package com.bivouac.app.route

import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.revec.LocalProjection
import com.bivouac.app.route.revec.hausdorffMeters

/**
 * RIC-258 (lot R1b) : les deux réglages des itinéraires, valeurs par défaut en attendant le lot R2
 * (qui les fera choisir). Un seul endroit : le contrôleur et le ViewModel les lisent ici.
 */
object RouteVariantDefaults {
    val MARKED_LEVEL: MarkedLevel = MarkedLevel.DEFAULT

    /** Seuil de la règle de proposition, en pourcentage de la longueur du tracé retenu (20, 10 ou 5). */
    const val PROPOSAL_THRESHOLD_PERCENT = 10
}

/** Lot R1b : deux tracés à 10 m ou moins l'un de l'autre sont le même tracé. */
internal const val SAME_TRACK_METERS = 10.0

/** Deux tracés à [SAME_TRACK_METERS] ou moins l'un de l'autre (Hausdorff symétrique). */
internal fun sameTrack(a: List<TrackPoint>, b: List<TrackPoint>, projection: LocalProjection = LocalProjection.centeredOn(a)): Boolean {
    if (a.isEmpty() || b.isEmpty()) return false
    return hausdorffMeters(a, b, projection) <= SAME_TRACK_METERS
}
