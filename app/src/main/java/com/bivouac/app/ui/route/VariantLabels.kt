package com.bivouac.app.ui.route

import androidx.annotation.StringRes
import com.bivouac.app.R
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
 * RIC-258 (lot R2) : la partie pure de l'écran des itinéraires par tronçon : quelles étiquettes, quoi
 * écrire sur leur seconde ligne, où les accrocher, comment les empiler, laquelle un toucher désigne.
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
 * Le complément d'un autre itinéraire (seconde ligne d'une étiquette, fin du sous-titre dans la fenêtre du
 * tronçon). Les écarts sont en dixièmes de kilomètre, positifs : le sens est dans le type.
 */
internal sealed interface VariantDetail {
    /** Passe par un passage de cote [sac] (4 à 6). */
    data class Difficult(val sac: Int) : VariantDetail

    data class LessRoad(val tenthsKm: Int) : VariantDetail

    data class MoreRoad(val tenthsKm: Int) : VariantDetail

    data class MoreMarked(val tenthsKm: Int) : VariantDetail

    data class LessMarked(val tenthsKm: Int) : VariantDetail
}

/** [meters] en dixièmes de kilomètre, valeur absolue, arrondi à l'unité la plus proche (50 m donnent 1). */
internal fun tenthsOfKm(meters: Double): Int = floor(abs(meters) / 100.0 + 0.5).toInt()

/** Même arrondi que [tenthsOfKm], avec le signe ; 0 quand l'écart s'arrondit à 0,0 km. Null sans mesure. */
internal fun signedTenthsOfKm(meters: Double?): Int? {
    if (meters == null) return null
    val tenths = tenthsOfKm(meters)
    return if (meters < 0) -tenths else tenths
}

private fun roadDetail(deltaMeters: Double?): VariantDetail? {
    if (deltaMeters == null) return null
    val tenths = tenthsOfKm(deltaMeters)
    if (tenths == 0) return null
    return if (deltaMeters < 0) VariantDetail.LessRoad(tenths) else VariantDetail.MoreRoad(tenths)
}

private fun markedDetail(deltaMeters: Double?): VariantDetail? {
    if (deltaMeters == null) return null
    val tenths = tenthsOfKm(deltaMeters)
    if (tenths == 0) return null
    return if (deltaMeters > 0) VariantDetail.MoreMarked(tenths) else VariantDetail.LessMarked(tenths)
}

/**
 * Le complément d'un autre itinéraire, un seul, par ordre de priorité : 1. une cote de 4 ou plus ;
 * 2. son critère propre (l'écart de route pour Éviter les routes, de balisé pour Préférer le balisé) ;
 * 3. sinon l'écart de route, puis l'écart de balisé ; un écart qui s'arrondit à 0,0 km ne s'écrit pas ;
 * null quand il ne reste rien (le « Plus court » d'une route sans route ni balisé).
 */
internal fun variantDetail(assessment: OtherAssessment): VariantDetail? {
    assessment.sac?.takeIf { it >= 4 }?.let { return VariantDetail.Difficult(it) }
    val road = roadDetail(assessment.roadDeltaMeters)
    val marked = markedDetail(assessment.markedDeltaMeters)
    val own = when (assessment.variant) {
        RouteVariant.AVOID_ROADS -> road
        RouteVariant.MARKED -> marked
        else -> null
    }
    return own ?: road ?: marked
}

/**
 * Une étiquette : un autre itinéraire prêt et proposé du tronçon [legIndex], son tracé estompé
 * ([points]) et le point de ce tracé où elle s'accroche ([anchor]). [lengthDeltaTenthsKm] : l'écart de
 * longueur signé par rapport au tracé plein, en dixièmes de kilomètre (null sans mesures).
 */
internal data class VariantLabel(
    val legIndex: Int,
    val variant: RouteVariant,
    val points: List<TrackPoint>,
    val anchor: TrackPoint,
    val lengthDeltaTenthsKm: Int?,
    val detail: VariantDetail?,
)

/**
 * Les étiquettes des tronçons [proposedLegIndices] du brouillon [draft], au seuil [thresholdPercent] de la
 * règle de proposition : pour chacun, ses autres itinéraires prêts ET proposés, dans l'ordre Classique,
 * balisé, éviter les routes, plus court.
 */
internal fun variantLabels(draft: RouteDraft, proposedLegIndices: List<Int>, thresholdPercent: Int): List<VariantLabel> =
    proposedLegIndices.flatMap { index ->
        val retained = (draft.legs.getOrNull(index)?.state as? LegState.Computed)?.points
        val others = draft.legOthers(index, thresholdPercent)
        if (retained == null || others == null) {
            emptyList()
        } else {
            others.others.filterIsInstance<OtherRouteView.Ready>().map { it.assessment }
                .filter { it.proposed && it.points.isNotEmpty() }
                .map { a ->
                    VariantLabel(
                        legIndex = index,
                        variant = a.variant,
                        points = a.points,
                        anchor = a.points[farthestVertexIndex(a.points, retained)],
                        lengthDeltaTenthsKm = signedTenthsOfKm(a.lengthDeltaMeters),
                        detail = variantDetail(a),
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
