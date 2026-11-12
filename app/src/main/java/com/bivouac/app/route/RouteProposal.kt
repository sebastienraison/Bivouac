package com.bivouac.app.route

import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.gpximport.planificationTotalStats
import com.bivouac.app.route.revec.LocalProjection
import kotlin.math.max

/**
 * Ce que la règle dit d'un autre itinéraire prêt, de quoi écrire son étiquette et sa ligne de feuille.
 * Écarts signés, par rapport au tracé retenu (autre moins retenu), null sans mesures d'un côté ou de
 * l'autre.
 *
 * - [proposed] : l'itinéraire mérite d'être proposé ;
 * - [sameAsRetained] : même tracé que le retenu (10 m ou moins) ; [duplicateOf] : même tracé qu'un
 *   autre itinéraire prêt placé avant lui dans l'ordre Classique, balisé, éviter les routes, plus court
 *   (le premier d'un groupe a null) ;
 * - [benefitMeters] : le bénéfice de la règle (balisé en plus, route en moins, longueur en moins),
 *   null pour le Classique ou sans mesures ;
 * - [sac] : sa cote la plus haute quand elle vaut 4 ou plus et dépasse celle du retenu, null sinon.
 */
data class OtherAssessment(
    val variant: RouteVariant,
    val points: List<TrackPoint>,
    val proposed: Boolean,
    val sameAsRetained: Boolean,
    val duplicateOf: RouteVariant?,
    val benefitMeters: Double?,
    val lengthDeltaMeters: Double?,
    val roadDeltaMeters: Double?,
    val markedDeltaMeters: Double?,
    val sac: Int?,
) {
    /** Distance, D+, D- et durée de cet itinéraire, par le calcul habituel (celui de [RouteDraft.legStats]). */
    fun stats(calibration: SpeedCalibration): TrackStats = planificationTotalStats(points, calibration)
}

/** RIC-258 (lot R1b) : la règle de proposition, pure. */
object RouteProposal {
    /** Plancher du bénéfice, en mètres, quel que soit le pourcentage. */
    const val MIN_BENEFIT_METERS = 50.0

    /**
     * Pour le tracé [retained] et ses autres itinéraires [others] (seuls les prêts comptent), dans
     * l'ordre Classique, balisé, éviter les routes, plus court. Un de ces trois derniers est proposé si
     * son tracé diffère ET si son bénéfice atteint [thresholdPercent] % de la longueur retenue ET au
     * moins [MIN_BENEFIT_METERS] ; le Classique, dès que son tracé diffère ; sans mesures, pas de
     * bénéfice donc pas de proposition (le Classique excepté) ; entre deux tracés identiques, seul le
     * premier proposable l'est.
     */
    fun assess(retained: LegState.Computed, others: Map<RouteVariant, OtherRoute>, thresholdPercent: Int): List<OtherAssessment> {
        val ready = RouteVariant.entries
            .filter { it != retained.variant }
            .mapNotNull { v -> (others[v] as? OtherRoute.Ready)?.let { v to it } }
        val projection = LocalProjection.centeredOn(retained.points)
        val rm = retained.measures
        val result = ArrayList<OtherAssessment>(ready.size)
        for ((k, entry) in ready.withIndex()) {
            val (variant, r) = entry
            val m = r.measures
            val same = sameTrack(retained.points, r.points, projection)
            val duplicateOf = ready.take(k).firstOrNull { sameTrack(it.second.points, r.points, projection) }?.first
            val benefit = if (rm != null && m != null) {
                when (variant) {
                    RouteVariant.MARKED -> m.markedMeters - rm.markedMeters
                    RouteVariant.AVOID_ROADS -> rm.roadMeters - m.roadMeters
                    RouteVariant.SHORTEST -> rm.lengthMeters - m.lengthMeters
                    RouteVariant.CLASSIC -> null
                }
            } else {
                null
            }
            val candidate = !same && when (variant) {
                RouteVariant.CLASSIC -> true
                else -> benefit != null && benefit >= max(MIN_BENEFIT_METERS, rm!!.lengthMeters * thresholdPercent / 100.0)
            }
            val taken = duplicateOf != null && result.any { it.proposed && sameTrack(it.points, r.points, projection) }
            result += OtherAssessment(
                variant = variant,
                points = r.points,
                proposed = candidate && !taken,
                sameAsRetained = same,
                duplicateOf = duplicateOf,
                benefitMeters = benefit,
                lengthDeltaMeters = if (rm != null && m != null) m.lengthMeters - rm.lengthMeters else null,
                roadDeltaMeters = if (rm != null && m != null) m.roadMeters - rm.roadMeters else null,
                markedDeltaMeters = if (rm != null && m != null) m.markedMeters - rm.markedMeters else null,
                sac = if (rm != null && m != null && m.maxSac >= 4 && m.maxSac > rm.maxSac) m.maxSac else null,
            )
        }
        return result
    }
}

/** Un autre itinéraire d'un tronçon tel que l'écran le lira : ses quatre états. */
sealed interface OtherRouteView {
    val variant: RouteVariant

    data class NotRequested(override val variant: RouteVariant) : OtherRouteView

    data class Computing(override val variant: RouteVariant) : OtherRouteView

    data class Unavailable(override val variant: RouteVariant) : OtherRouteView

    data class Ready(val assessment: OtherAssessment) : OtherRouteView {
        override val variant: RouteVariant get() = assessment.variant
    }
}

/** L'itinéraire retenu d'un tronçon et ses trois autres, dans l'ordre Classique, balisé, éviter les routes, plus court. */
data class LegOthers(val retained: RouteVariant, val others: List<OtherRouteView>)

/**
 * Les autres itinéraires du tronçon [legIndex], avec le résultat de la règle ; null si le tronçon
 * n'existe pas, n'est pas calculé ou n'est pas par les sentiers (jamais d'autre itinéraire alors).
 */
fun RouteDraft.legOthers(legIndex: Int, thresholdPercent: Int): LegOthers? {
    val leg = legs.getOrNull(legIndex) ?: return null
    val state = leg.state as? LegState.Computed ?: return null
    if (leg.mode != LegMode.TRAILS) return null
    val assessed = RouteProposal.assess(state, leg.others, thresholdPercent).associateBy { it.variant }
    val views = RouteVariant.entries.filter { it != state.variant }.map { v ->
        when (val o = leg.others[v]) {
            null -> OtherRouteView.NotRequested(v)
            OtherRoute.Computing -> OtherRouteView.Computing(v)
            OtherRoute.Unavailable -> OtherRouteView.Unavailable(v)
            is OtherRoute.Ready -> OtherRouteView.Ready(assessed.getValue(v))
        }
    }
    return LegOthers(state.variant, views)
}
