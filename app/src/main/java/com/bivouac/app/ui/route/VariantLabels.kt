package com.bivouac.app.ui.route

import androidx.annotation.StringRes
import com.bivouac.app.R
import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.LegState
import com.bivouac.app.route.OtherAssessment
import com.bivouac.app.route.OtherRouteView
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.legOthers
import com.bivouac.app.route.revec.LocalProjection
import com.bivouac.app.route.revec.pointToSegmentMeters
import kotlin.math.abs
import kotlin.math.floor

/*
 * RIC-258 (lots R2 et R2b) : la partie pure de l'écran des itinéraires par tronçon : quelles étiquettes, quoi
 * écrire sur leurs deux lignes (gain, inconvénient), où les accrocher, comment les empiler, laquelle un toucher désigne.
 * Rien ici ne touche à Android (hors les ids de ressources) : tout se vérifie en JVM.
 */

/** Le nom d'un itinéraire, tel qu'il s'écrit dans l'étiquette, la fenêtre du tronçon et le panneau. */
@StringRes
internal fun RouteVariant.nameRes(): Int = when (this) {
    RouteVariant.CLASSIC -> R.string.route_variant_classic
    RouteVariant.MARKED -> R.string.route_variant_marked
    RouteVariant.AVOID_ROADS -> R.string.route_variant_avoid_roads
    RouteVariant.SHORTEST -> R.string.route_variant_shortest
}

/**
 * Ce qu'un autre itinéraire gagne par rapport au tracé retenu du tronçon (première ligne d'une étiquette,
 * en gras). Les écarts sont positifs : le sens est dans le type. Kilomètres en dixièmes, D+ en mètres
 * arrondis à 10 m.
 */
internal sealed interface VariantGain {
    data class LessLength(val tenthsKm: Int) : VariantGain

    data class LessAscent(val meters: Int) : VariantGain

    data class MoreMarked(val tenthsKm: Int) : VariantGain

    data class LessRoad(val tenthsKm: Int) : VariantGain
}

/** Ce qu'il coûte (seconde ligne, après « mais »), mêmes unités que [VariantGain]. */
internal sealed interface VariantCost {
    /** Passe par un passage de cote [sac] (4 à 6). */
    data class Difficult(val sac: Int) : VariantCost

    data class MoreLength(val tenthsKm: Int) : VariantCost

    data class MoreAscent(val meters: Int) : VariantCost

    data class MoreRoad(val tenthsKm: Int) : VariantCost

    data class LessMarked(val tenthsKm: Int) : VariantCost
}

/** Le gain et l'inconvénient d'un autre itinéraire : chacun est null quand rien ne s'écrit. */
internal data class VariantNote(val gain: VariantGain?, val cost: VariantCost?)

/** [meters] en dixièmes de kilomètre, valeur absolue, arrondi à l'unité la plus proche (50 m donnent 1). */
internal fun tenthsOfKm(meters: Double): Int = floor(abs(meters) / 100.0 + 0.5).toInt()

/** [meters] de D+ en valeur absolue, arrondis à 10 m (5 m donnent 10). */
internal fun ascentRounded(meters: Double): Int = floor(abs(meters) / 10.0 + 0.5).toInt() * 10

/** L'écart de D+ (autre moins retenu) ; null sans altitude utilisable sur l'un des deux tracés. */
internal fun ascentDeltaMeters(retained: TrackStats, other: TrackStats): Double? =
    if (retained.elevationAvailable && other.elevationAvailable) other.elevationGainMeters - retained.elevationGainMeters else null

/**
 * Un candidat de gain ou d'inconvénient : ce qui s'écrit ([value]) et son poids en kilomètres ([km], pour
 * comparer des unités différentes).
 */
private class Weighted<T>(val value: T, val km: Double)

/**
 * Le gain et l'inconvénient de l'autre itinéraire [assessment] par rapport au tracé retenu, de mode [retained].
 * [ascentDeltaMeters] : l'écart de D+ (autre moins retenu), null sans altitude utilisable ; [ratePerKm] : le
 * taux de la calibration active (mètres de D+ qui pèsent un kilomètre), qui ramène le D+ en kilomètres.
 *
 * **Gain** : Plus court, la longueur en moins ; Préférer le balisé, le balisé en plus ; Éviter les routes, la
 * route en moins ; Classique, son plus fort gain en kilomètres parmi le gain d'effort (le plus lourd de la
 * longueur en moins et du D+ en moins ramené en kilomètres), la route en moins et le balisé en plus.
 *
 * **Inconvénient**, le premier qui s'écrit : 1. une cote de 4 ou plus ; 2. le surcoût d'effort (le plus lourd
 * de la longueur en plus et du D+ en plus ramené en kilomètres) ; 3. ce que le retenu offrait : si c'est
 * Préférer le balisé, le balisé en moins ; Éviter les routes, la route en plus ; sinon la route en plus, puis
 * le balisé en moins ; 4. sinon rien.
 *
 * Une valeur qui s'arrondit à zéro ne s'écrit pas (kilomètres à une décimale, D+ à 10 m) et laisse la place à la
 * suivante ; un écart sans mesure ne compte pas.
 */
internal fun variantNote(
    assessment: OtherAssessment,
    retained: RouteVariant,
    ascentDeltaMeters: Double?,
    ratePerKm: Double,
): VariantNote {
    val length = assessment.lengthDeltaMeters
    val road = assessment.roadDeltaMeters
    val marked = assessment.markedDeltaMeters
    val ascent = ascentDeltaMeters?.takeIf { ratePerKm > 0.0 }

    fun lessLength() = length?.takeIf { it < 0 && tenthsOfKm(it) > 0 }
        ?.let { Weighted<VariantGain>(VariantGain.LessLength(tenthsOfKm(it)), -it / 1000.0) }
    fun lessAscent() = ascent?.takeIf { it < 0 && ascentRounded(it) > 0 }
        ?.let { Weighted<VariantGain>(VariantGain.LessAscent(ascentRounded(it)), -it / ratePerKm) }
    fun lessRoad() = road?.takeIf { it < 0 && tenthsOfKm(it) > 0 }
        ?.let { Weighted<VariantGain>(VariantGain.LessRoad(tenthsOfKm(it)), -it / 1000.0) }
    fun moreMarked() = marked?.takeIf { it > 0 && tenthsOfKm(it) > 0 }
        ?.let { Weighted<VariantGain>(VariantGain.MoreMarked(tenthsOfKm(it)), it / 1000.0) }

    val gain: VariantGain? = when (assessment.variant) {
        RouteVariant.SHORTEST -> lessLength()?.value
        RouteVariant.MARKED -> moreMarked()?.value
        RouteVariant.AVOID_ROADS -> lessRoad()?.value
        // Le gain d'effort d'abord : à poids égal, il passe devant la route et le balisé.
        RouteVariant.CLASSIC -> {
            val effort = listOfNotNull(lessLength(), lessAscent()).maxByOrNull { it.km }
            listOfNotNull(effort, lessRoad(), moreMarked()).maxByOrNull { it.km }?.value
        }
    }

    fun moreLength() = length?.takeIf { it > 0 && tenthsOfKm(it) > 0 }
        ?.let { Weighted<VariantCost>(VariantCost.MoreLength(tenthsOfKm(it)), it / 1000.0) }
    fun moreAscent() = ascent?.takeIf { it > 0 && ascentRounded(it) > 0 }
        ?.let { Weighted<VariantCost>(VariantCost.MoreAscent(ascentRounded(it)), it / ratePerKm) }
    fun moreRoad(): VariantCost? = road?.takeIf { it > 0 && tenthsOfKm(it) > 0 }?.let { VariantCost.MoreRoad(tenthsOfKm(it)) }
    fun lessMarked(): VariantCost? = marked?.takeIf { it < 0 && tenthsOfKm(it) > 0 }?.let { VariantCost.LessMarked(tenthsOfKm(it)) }

    val cost: VariantCost? = assessment.sac?.takeIf { it >= 4 }?.let { VariantCost.Difficult(it) }
        ?: listOfNotNull(moreLength(), moreAscent()).maxByOrNull { it.km }?.value
        ?: when (retained) {
            RouteVariant.MARKED -> lessMarked()
            RouteVariant.AVOID_ROADS -> moreRoad()
            else -> moreRoad() ?: lessMarked()
        }
    return VariantNote(gain, cost)
}

/**
 * Une étiquette : un autre itinéraire prêt et proposé du tronçon [legIndex], son tracé estompé
 * ([points]), le point de ce tracé où elle s'accroche ([anchor]) et ce qu'elle écrit ([note]).
 */
internal data class VariantLabel(
    val legIndex: Int,
    val variant: RouteVariant,
    val points: List<TrackPoint>,
    val anchor: TrackPoint,
    val note: VariantNote,
)

/**
 * Les étiquettes des tronçons [proposedLegIndices] du brouillon [draft], au seuil [thresholdPercent] de la
 * règle de proposition : pour chacun, ses autres itinéraires prêts ET proposés, dans l'ordre Classique,
 * balisé, éviter les routes, plus court. Le D+ et son poids viennent de la [calibration] active.
 */
internal fun variantLabels(
    draft: RouteDraft,
    proposedLegIndices: List<Int>,
    thresholdPercent: Int,
    calibration: SpeedCalibration = SpeedCalibration.DEFAULT,
): List<VariantLabel> =
    proposedLegIndices.flatMap { index ->
        val retained = (draft.legs.getOrNull(index)?.state as? LegState.Computed)?.points
        val others = draft.legOthers(index, thresholdPercent)
        if (retained == null || others == null) {
            emptyList()
        } else {
            val retainedStats = draft.legStats(index, calibration)
            others.others.filterIsInstance<OtherRouteView.Ready>().map { it.assessment }
                .filter { it.proposed && it.points.isNotEmpty() }
                .map { a ->
                    val ascent = retainedStats?.let { ascentDeltaMeters(it, a.stats(calibration)) }
                    VariantLabel(
                        legIndex = index,
                        variant = a.variant,
                        points = a.points,
                        anchor = a.points[farthestVertexIndex(a.points, retained)],
                        note = variantNote(a, others.retained, ascent, calibration.elevationGainPenaltyMetersPerKm),
                    )
                }
        }
    }

/** Au plus ce nombre de sommets de l'itinéraire estompé sont essayés pour l'accroche (le coût est sommets × segments du tracé plein). */
private const val MAX_ANCHOR_CANDIDATES = 200

/**
 * L'indice, dans [other], du sommet le plus éloigné du tracé [retained] (distance au segment le plus
 * proche) ; le premier à égalité. [other] est échantillonné régulièrement à [MAX_ANCHOR_CANDIDATES]
 * sommets au plus : l'accroche est alors approchée, jamais fausse. 0 quand [retained] est vide.
 */
internal fun farthestVertexIndex(other: List<TrackPoint>, retained: List<TrackPoint>): Int {
    if (other.size <= 1 || retained.isEmpty()) return 0
    val projection = LocalProjection.centeredOn(retained)
    val rx = DoubleArray(retained.size) { projection.x(retained[it]) }
    val ry = DoubleArray(retained.size) { projection.y(retained[it]) }
    fun distance(p: TrackPoint): Double {
        val px = projection.x(p)
        val py = projection.y(p)
        if (retained.size == 1) return kotlin.math.hypot(px - rx[0], py - ry[0])
        var best = Double.MAX_VALUE
        for (j in 0 until retained.size - 1) {
            val d = pointToSegmentMeters(px, py, rx[j], ry[j], rx[j + 1], ry[j + 1])
            if (d < best) best = d
        }
        return best
    }
    val step = maxOf(1, (other.size + MAX_ANCHOR_CANDIDATES - 1) / MAX_ANCHOR_CANDIDATES)
    var bestIndex = 0
    var bestDistance = -1.0
    var i = 0
    while (i < other.size) {
        val d = distance(other[i])
        if (d > bestDistance) {
            bestDistance = d
            bestIndex = i
        }
        i += step
    }
    return bestIndex
}

/** Un rectangle d'étiquette en pixels écran ([top] < [bottom]). */
internal data class LabelBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    /** Recouvrement strict : deux rectangles qui se touchent seulement par un bord ne se recouvrent pas. */
    fun overlaps(other: LabelBox): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top

    fun contains(x: Float, y: Float, slop: Float = 0f): Boolean =
        x >= left - slop && x <= right + slop && y >= top - slop && y <= bottom + slop
}

/** Le placement des étiquettes sur l'écran, fonction pure : le même principe d'empilement que [com.bivouac.app.ui.map.PauseLabelLayout]. */
internal object VariantLabelLayout {
    /** Un point d'accroche projeté ([x], [y] en pixels) et la taille de l'étiquette mesurée. */
    data class Anchor(val x: Float, val y: Float, val width: Float, val height: Float)

    /**
     * Un rectangle par élément de [anchors], dans le même ordre : centré sur l'abscisse du point
     * d'accroche, le bas à [baseOffset] au-dessus de lui. Une étiquette qui en recouvre une déjà placée
     * monte juste au-dessus du plus haut des rectangles qu'elle recouvre (écart [gap]), jusqu'à ne plus
     * rien recouvrir : l'ordre de placement est celui de la liste, donc stable quand on zoome. Imparfait
     * à dessein : rien n'évite le tracé, ni les bords de l'écran.
     */
    fun stack(anchors: List<Anchor>, baseOffset: Float, gap: Float): List<LabelBox> {
        val placed = ArrayList<LabelBox>(anchors.size)
        for (a in anchors) {
            val left = a.x - a.width / 2
            val right = a.x + a.width / 2
            var bottom = a.y - baseOffset
            while (true) {
                val candidate = LabelBox(left, bottom - a.height, right, bottom)
                val highestHit = placed.filter { it.overlaps(candidate) }.minOfOrNull { it.top } ?: break
                bottom = highestHit - gap
            }
            placed += LabelBox(left, bottom - a.height, right, bottom)
        }
        return placed
    }
}

/** Une étiquette posée à l'écran : ce qu'elle retient et où elle est. */
internal data class LabelTarget(val legIndex: Int, val variant: RouteVariant, val box: LabelBox)

/**
 * Les points de départ des passages difficiles des tracés retenus (tronçons calculés par les sentiers),
 * dans l'ordre du parcours : de quoi poser un repère « ! » sur la carte. Un passage invalide pour la
 * liste de points de son tronçon est ignoré.
 */
internal fun difficultMarkerPoints(draft: RouteDraft): List<TrackPoint> = draft.legs.flatMap { leg ->
    val state = leg.state as? LegState.Computed
    state?.difficult.orEmpty()
        .filter { it.isValidFor(state!!.points.size) }
        .map { state!!.points[it.startIndex] }
}
