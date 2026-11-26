package com.bivouac.app.route

import com.bivouac.app.data.elevation.ElevationModel
import com.bivouac.app.data.elevation.GeoPosition
import com.bivouac.app.data.gpx.GeoMath
import com.bivouac.app.data.model.TrackPoint
import kotlin.math.ceil

/**
 * RIC-23 (lot F1) : géométrie d'un tronçon droit, construite dans l'app (BRouter ne rend aucune
 * altitude sur une ligne droite, mesuré le 09/11) : les deux points d'appui, plus un point tous les
 * [stepMeters] (le dernier intervalle est le plus court quand la longueur n'en est pas un
 * multiple), interpolés linéairement en latitude et en longitude. Aucune altitude, `time` nul.
 * Deux points confondus : les deux seuls.
 */
internal fun straightLegGeometry(from: RoutePoint, to: RoutePoint, stepMeters: Double = STRAIGHT_STEP_METERS): List<TrackPoint> {
    val length = GeoMath.haversineMeters(from.latitude, from.longitude, to.latitude, to.longitude)
    val full = (length / stepMeters).toInt()
    // Un dernier intervalle de longueur nulle (longueur multiple exact du pas) ne crée pas de point.
    val intervals = maxOf(1, if (length - full * stepMeters > 1e-6) full + 1 else full)
    return List(intervals + 1) { i ->
        when (i) {
            0 -> TrackPoint(from.latitude, from.longitude, null, null)
            intervals -> TrackPoint(to.latitude, to.longitude, null, null)
            else -> {
                // Fraction de la longueur : i pas pleins ; le dernier intervalle prend le reste.
                val t = (i * stepMeters / length).coerceAtMost(1.0)
                TrackPoint(
                    from.latitude + t * (to.latitude - from.latitude),
                    from.longitude + t * (to.longitude - from.longitude),
                    null,
                    null,
                )
            }
        }
    }
}

internal const val STRAIGHT_STEP_METERS = 30.0

/**
 * RIC-23 (lot F1) : construit un tronçon droit et demande au modèle de terrain l'altitude de ses
 * points intérieurs, en un appel. Les deux bouts restent sans altitude (décision 3 du 09/11 : aux
 * jonctions, l'altitude BRouter gagne ; l'interpolation de TrackStats les résout depuis les
 * voisins).
 *
 * [modelEnabled] est lu à chaque tronçon (interrupteur des fonctions non libres) : faux, le modèle
 * n'est pas consulté. Le modèle qui rend null, en tout ou en partie, laisse les points concernés
 * sans altitude : le tronçon est rendu quand même.
 */
class StraightLegBuilder(
    private val model: ElevationModel?,
    private val modelEnabled: suspend () -> Boolean,
) {
    suspend fun build(from: RoutePoint, to: RoutePoint): List<TrackPoint> {
        val geometry = straightLegGeometry(from, to)
        if (model == null || geometry.size <= 2 || !modelEnabled()) return geometry
        val interior = geometry.subList(1, geometry.size - 1)
        val elevations = model.elevationsAt(interior.map { GeoPosition(it.latitude, it.longitude) })
        if (elevations.size != interior.size) return geometry
        return listOf(geometry.first()) +
            interior.mapIndexed { i, p -> p.copy(elevationMeters = elevations[i]) } +
            geometry.last()
    }

    companion object {
        /** Sans modèle : la géométrie seule (tests, et repli tant qu'aucun modèle n'est fourni). */
        val WITHOUT_MODEL = StraightLegBuilder(null) { false }
    }
}

/** RIC-23 (lot F1) : d'où vient l'altitude d'un tronçon droit calculé (décision 2 du 09/11). */
enum class StraightLegElevation {
    /** Au moins un point intérieur porte une altitude du modèle. */
    MODEL,

    /**
     * Aucun point intérieur n'en porte, mais chaque bout en reçoit une d'un tronçon routé voisin
     * calculé ; ou (lot H) le tronçon n'a aucun point intérieur, quels que soient ses voisins.
     */
    UNIFORM_SLOPE,

    /**
     * Le tronçon a des points intérieurs, aucun ne porte d'altitude, et au moins un bout n'a pas de
     * voisin routé calculé avec altitude.
     */
    MISSING,
}

/**
 * Classe le tronçon [legIndex] s'il est droit et calculé ; null sinon. Un bout « reçoit une
 * altitude d'un tronçon routé voisin » quand l'autre tronçon qui le touche est par les sentiers,
 * calculé, et porte une altitude à ce bout (même lecture que [RouteDraft.pointElevation]). Sur
 * une boucle fermée, le départ et l'arrivée sont le même point : le premier et le dernier tronçon
 * se touchent.
 *
 * Lot H : un tronçon droit sans point intérieur (deux points, au plus [STRAIGHT_STEP_METERS]) n'est
 * jamais [StraightLegElevation.MISSING] : sa part du D+ est négligeable, et l'interpolation de
 * TrackStats la rend depuis les voisins.
 */
fun RouteDraft.straightLegElevation(legIndex: Int): StraightLegElevation? {
    val leg = legs.getOrNull(legIndex) ?: return null
    if (leg.mode != LegMode.STRAIGHT) return null
    val points = (leg.state as? LegState.Computed)?.points ?: return null
    if (points.size > 2 && points.subList(1, points.size - 1).any { it.elevationMeters != null }) return StraightLegElevation.MODEL
    if (points.size <= 2 && legLengthMeters(points) <= STRAIGHT_STEP_METERS + 1e-6) return StraightLegElevation.UNIFORM_SLOPE
    val startKnown = routedElevationAt(legIndex, start = true)
    val endKnown = routedElevationAt(legIndex, start = false)
    return if (startKnown && endKnown) StraightLegElevation.UNIFORM_SLOPE else StraightLegElevation.MISSING
}

/** Nombre de tronçons droits « sans altitude » : la mention « partiel » sous le D+ s'affiche dès 1. */
fun RouteDraft.missingElevationLegCount(): Int = legs.indices.count { straightLegElevation(it) == StraightLegElevation.MISSING }

private fun RouteDraft.routedElevationAt(legIndex: Int, start: Boolean): Boolean {
    val lastLeg = legs.lastIndex
    // Le tronçon voisin à ce bout, et le bout de ce voisin qui touche le point.
    val (neighbour, neighbourEndIsLast) = if (start) {
        when {
            legIndex > 0 -> legIndex - 1 to true
            isLoop -> lastLeg to true
            else -> return false
        }
    } else {
        when {
            legIndex < lastLeg -> legIndex + 1 to false
            isLoop -> 0 to false
            else -> return false
        }
    }
    if (neighbour == legIndex) return false
    val other = legs[neighbour]
    if (other.mode != LegMode.TRAILS) return false
    val pts = (other.state as? LegState.Computed)?.points ?: return false
    val p = if (neighbourEndIsLast) pts.lastOrNull() else pts.firstOrNull()
    return p?.elevationMeters != null
}

private fun legLengthMeters(points: List<TrackPoint>): Double =
    if (points.size < 2) 0.0 else GeoMath.haversineMeters(points.first().latitude, points.first().longitude, points.last().latitude, points.last().longitude)
