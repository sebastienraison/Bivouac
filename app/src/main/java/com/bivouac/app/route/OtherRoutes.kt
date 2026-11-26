package com.bivouac.app.route

import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.revec.LocalProjection
import com.bivouac.app.route.revec.hausdorffMeters

/**
 * RIC-258 (lot R2) : le réglage « Itinéraires proposés », seuil de la règle de proposition en
 * pourcentage de la longueur du tracé retenu : Peu 20, Normalement 10, Beaucoup 5.
 *
 * Lot R2b : [NONE] (« Aucun ») ne montre ni tracé estompé ni étiquette ([showsLabels] faux) ; son seuil ne
 * sert à rien d'autre qu'à la fenêtre du tronçon, qui liste de toute façon les quatre itinéraires prêts.
 */
enum class ProposalLevel(val thresholdPercent: Int) {
    NONE(20),
    FEW(20),
    NORMAL(10),
    MANY(5),
    ;

    /** Faux pour [NONE] : ni tracé estompé, ni étiquette, ni ligne d'aide des étiquettes, ni ouverture de l'aide. */
    val showsLabels: Boolean get() = this != NONE
}

/**
 * RIC-258 (lots R1b, R2 et R2b) : les valeurs par défaut des réglages des itinéraires (section
 * « Création de parcours » des Réglages). Un seul endroit : les préférences, le contrôleur et le
 * ViewModel les lisent ici.
 */
object RouteVariantDefaults {
    val MARKED_LEVEL: MarkedLevel = MarkedLevel.DEFAULT

    val PROPOSAL_LEVEL: ProposalLevel = ProposalLevel.NORMAL

    /** Lot R2b : « Itinéraire par défaut », le mode en cours de tout brouillon qui commence. */
    val DEFAULT_VARIANT: RouteVariant = RouteVariant.CLASSIC

    /** Lot R2b : « Ne plus afficher » n'a jamais été touché : l'aide s'ouvre d'elle-même. */
    const val HELP_HIDDEN: Boolean = false
}

/** Lot R1b : deux tracés à 10 m ou moins l'un de l'autre sont le même tracé. */
internal const val SAME_TRACK_METERS = 10.0

/** Deux tracés à [SAME_TRACK_METERS] ou moins l'un de l'autre (Hausdorff symétrique). */
internal fun sameTrack(a: List<TrackPoint>, b: List<TrackPoint>, projection: LocalProjection = LocalProjection.centeredOn(a)): Boolean {
    if (a.isEmpty() || b.isEmpty()) return false
    return hausdorffMeters(a, b, projection) <= SAME_TRACK_METERS
}
