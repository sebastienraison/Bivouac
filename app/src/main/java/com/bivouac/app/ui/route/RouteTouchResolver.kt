package com.bivouac.app.ui.route

import com.bivouac.app.data.model.RouteVariant
import kotlin.math.hypot

/** RIC-23 : une position à l'écran, en pixels, dans le repère de la carte. */
data class PixelPoint(val x: Float, val y: Float)

/** RIC-23 : ce qu'un appui court déclenche sur la carte de création. */
enum class ShortPressAction {
    /** Poser un point (ou, en mode insertion ou déplacement, donner la position demandée). */
    ADD_POINT,

    /** Fermer la boucle : le toucher tombe sur le départ. */
    CLOSE_LOOP,

    /** Boucle fermée : l'appui court ne fait rien (Q46). */
    NOTHING,
}

/** RIC-23 : ce qu'un appui long désigne. */
sealed interface LongPressTarget {
    /** Le point d'index [index] du brouillon (le départ, 0, pour le départ-arrivée d'une boucle). */
    data class Point(val index: Int) : LongPressTarget

    /** Le tronçon d'index [index] du brouillon. */
    data class Leg(val index: Int) : LongPressTarget

    data object None : LongPressTarget
}

/**
 * RIC-258 (lot R2) : ce qu'un appui court sur la carte de création décide : retenir l'itinéraire d'une
 * étiquette, ou ce que la carte faisait déjà ([ShortPressAction]).
 */
sealed interface TapResolution {
    /** Le toucher tombe sur l'étiquette de l'itinéraire [variant] du tronçon [legIndex] : aucun point n'est posé. */
    data class TakeVariant(val legIndex: Int, val variant: RouteVariant) : TapResolution

    data class OnMap(val action: ShortPressAction) : TapResolution
}

/**
 * RIC-23 : la résolution des touchers de l'écran de création, en fonction pure. Tout se passe en
 * pixels écran : l'appelant convertit la position du toucher, celle des points et la géométrie des
 * tronçons avec la projection de la carte, et la tolérance de 24 dp (TRACK_TAP_TOLERANCE_DP) avec
 * la densité de l'écran.
 */
object RouteTouchResolver {

    /**
     * Appui court. [points] : les points posés, dans l'ordre. Boucle fermée : rien. À partir du 3e
     * point (au moins deux déjà posés), un toucher à [tolerancePx] ou moins du départ ferme la
     * boucle. Sinon, pose d'un point.
     */
    fun shortPress(
        touch: PixelPoint,
        points: List<PixelPoint>,
        isLoop: Boolean,
        tolerancePx: Float,
    ): ShortPressAction = when {
        isLoop -> ShortPressAction.NOTHING
        points.size >= 2 && distance(touch, points.first()) <= tolerancePx -> ShortPressAction.CLOSE_LOOP
        else -> ShortPressAction.ADD_POINT
    }

    /**
     * Appui court avec étiquettes (lot R2) : le toucher d'une étiquette est résolu AVANT celui de la
     * carte ; la dernière dessinée, donc la plus haute, l'emporte. [slopPx] élargit chaque rectangle
     * (zone de toucher). Hors étiquette : [shortPress], tel qu'avant.
     */
    internal fun tap(
        touch: PixelPoint,
        labels: List<LabelTarget>,
        points: List<PixelPoint>,
        isLoop: Boolean,
        tolerancePx: Float,
        slopPx: Float = 0f,
    ): TapResolution {
        labels.lastOrNull { it.box.contains(touch.x, touch.y, slopPx) }?.let {
            return TapResolution.TakeVariant(it.legIndex, it.variant)
        }
        return TapResolution.OnMap(shortPress(touch, points, isLoop, tolerancePx))
    }

    /**
     * Appui long. Les points priment sur les tronçons : le point le plus proche à [tolerancePx] ou
     * moins, sinon le tronçon le plus proche à [tolerancePx] ou moins, sinon rien. [legs] donne,
     * pour chaque tronçon, sa géométrie (calculée, ou à défaut le segment droit entre ses deux
     * points). À égalité, le premier gagne : le départ d'une boucle (index 0) l'emporte sur son
     * dernier point, qui est au même endroit.
     */
    fun longPress(
        touch: PixelPoint,
        points: List<PixelPoint>,
        legs: List<List<PixelPoint>>,
        tolerancePx: Float,
    ): LongPressTarget {
        var bestPoint = -1
        var bestPointDistance = Float.MAX_VALUE
        points.forEachIndexed { i, p ->
            val d = distance(touch, p)
            if (d <= tolerancePx && d < bestPointDistance) {
                bestPoint = i
                bestPointDistance = d
            }
        }
        if (bestPoint >= 0) return LongPressTarget.Point(bestPoint)

        var bestLeg = -1
        var bestLegDistance = Float.MAX_VALUE
        legs.forEachIndexed { i, geometry ->
            val d = distanceToPolyline(touch, geometry)
            if (d <= tolerancePx && d < bestLegDistance) {
                bestLeg = i
                bestLegDistance = d
            }
        }
        return if (bestLeg >= 0) LongPressTarget.Leg(bestLeg) else LongPressTarget.None
    }

    internal fun distance(a: PixelPoint, b: PixelPoint): Float = hypot(a.x - b.x, a.y - b.y)

    internal fun distanceToPolyline(touch: PixelPoint, polyline: List<PixelPoint>): Float {
        if (polyline.isEmpty()) return Float.MAX_VALUE
        if (polyline.size == 1) return distance(touch, polyline[0])
        var best = Float.MAX_VALUE
        for (i in 0 until polyline.size - 1) {
            best = minOf(best, distanceToSegment(touch, polyline[i], polyline[i + 1]))
        }
        return best
    }

    internal fun distanceToSegment(p: PixelPoint, a: PixelPoint, b: PixelPoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared == 0f) return distance(p, a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lengthSquared).coerceIn(0f, 1f)
        return distance(p, PixelPoint(a.x + t * dx, a.y + t * dy))
    }
}
