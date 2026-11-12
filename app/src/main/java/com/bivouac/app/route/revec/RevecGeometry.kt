package com.bivouac.app.route.revec

import com.bivouac.app.data.gpx.GeoMath
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.LegWays
import com.bivouac.app.route.RoutePoint
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/*
 * RIC-23 (lot G1) : géométrie pure de la revectorisation, sans Android. Logique établie par le banc
 * du pilotage du 09/11 (17 traces), réécrite ici dans le style de l'app.
 */

/**
 * Projection locale équirectangulaire, en mètres, centrée sur ([lat0], [lon0]). Suffisante à
 * l'échelle d'une rando : on n'y compare que des distances de quelques dizaines de mètres entre
 * polylignes voisines.
 */
internal class LocalProjection(private val lat0: Double, private val lon0: Double) {
    private val kx = EARTH_RADIUS_METERS * Math.toRadians(1.0) * cos(Math.toRadians(lat0))
    private val ky = EARTH_RADIUS_METERS * Math.toRadians(1.0)

    fun x(p: TrackPoint): Double = (p.longitude - lon0) * kx

    fun y(p: TrackPoint): Double = (p.latitude - lat0) * ky

    companion object {
        /** Rayon moyen, le même que [GeoMath.haversineMeters]. */
        private const val EARTH_RADIUS_METERS = 6_371_000.0

        /** Centrée sur la moyenne des points ; (0, 0) pour une liste vide. */
        fun centeredOn(points: List<TrackPoint>): LocalProjection =
            if (points.isEmpty()) {
                LocalProjection(0.0, 0.0)
            } else {
                LocalProjection(points.sumOf { it.latitude } / points.size, points.sumOf { it.longitude } / points.size)
            }
    }
}

/** Distance du point (px, py) au segment [(ax, ay), (bx, by)] ; segment réduit à un point géré. */
internal fun pointToSegmentMeters(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
    val dx = bx - ax
    val dy = by - ay
    val len2 = dx * dx + dy * dy
    if (len2 == 0.0) return hypot(px - ax, py - ay)
    val t = (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
    return hypot(px - (ax + t * dx), py - (ay + t * dy))
}

/** Polyligne projetée une fois, pour les distances répétées. */
private class Projected(points: List<TrackPoint>, projection: LocalProjection) {
    val xs = DoubleArray(points.size) { projection.x(points[it]) }
    val ys = DoubleArray(points.size) { projection.y(points[it]) }
    val size get() = xs.size

    /** Distance de (px, py) au segment le plus proche ; au point lui-même si la polyligne n'en a qu'un. */
    fun distanceTo(px: Double, py: Double): Double {
        if (size == 1) return hypot(px - xs[0], py - ys[0])
        var best = Double.MAX_VALUE
        for (j in 0 until size - 1) {
            val d = pointToSegmentMeters(px, py, xs[j], ys[j], xs[j + 1], ys[j + 1])
            if (d < best) best = d
        }
        return best
    }
}

/**
 * Douglas-Peucker ITÉRATIF (une pile explicite : une trace peut avoir 5 000 points) : indices
 * gardés de [points], croissants, premier et dernier toujours compris. Un point est gardé quand il
 * est à plus de [toleranceMeters] du segment qui joint les bornes de sa plage. Deux bornes
 * confondues (boucle fermée) : la distance au segment devient la distance au point.
 */
internal fun douglasPeuckerIndices(
    points: List<TrackPoint>,
    toleranceMeters: Double,
    projection: LocalProjection = LocalProjection.centeredOn(points),
): List<Int> {
    val n = points.size
    if (n <= 2) return points.indices.toList()
    val p = Projected(points, projection)
    val keep = BooleanArray(n)
    keep[0] = true
    keep[n - 1] = true
    val stack = ArrayDeque<Long>()
    stack.addLast(span(0, n - 1))
    while (stack.isNotEmpty()) {
        val s = stack.removeLast()
        val a = (s ushr 32).toInt()
        val b = s.toInt()
        var far = -1
        var farDistance = toleranceMeters
        for (i in a + 1 until b) {
            val d = pointToSegmentMeters(p.xs[i], p.ys[i], p.xs[a], p.ys[a], p.xs[b], p.ys[b])
            if (d > farDistance) {
                farDistance = d
                far = i
            }
        }
        if (far >= 0) {
            keep[far] = true
            stack.addLast(span(a, far))
            stack.addLast(span(far, b))
        }
    }
    return keep.indices.filter { keep[it] }
}

private fun span(a: Int, b: Int): Long = (a.toLong() shl 32) or (b.toLong() and 0xFFFF_FFFFL)

/**
 * Distance dirigée : le maximum, sur les sommets de [from], de la distance au segment le plus
 * proche de [to]. NaN si l'une des deux est vide.
 */
internal fun directedHausdorffMeters(from: List<TrackPoint>, to: List<TrackPoint>, projection: LocalProjection): Double {
    if (from.isEmpty() || to.isEmpty()) return Double.NaN
    val target = Projected(to, projection)
    var worst = 0.0
    for (p in from) worst = max(worst, target.distanceTo(projection.x(p), projection.y(p)))
    return worst
}

/** Hausdorff symétrique : le maximum des deux sens ; un raccourci vu d'un seul côté est capté. */
internal fun hausdorffMeters(a: List<TrackPoint>, b: List<TrackPoint>, projection: LocalProjection): Double =
    max(directedHausdorffMeters(a, b, projection), directedHausdorffMeters(b, a, projection))

/**
 * Partie divergente du tronçon d'origine [a, b] de [track] face à son recalcul [recalc], au seuil
 * [thresholdMeters] : D réunit les indices i de [a, b] à plus du seuil de [recalc] et, pour chaque
 * point de [recalc] à plus du seuil de l'origine, l'indice du sommet d'origine le plus proche.
 * Rend (c1, c2) = (max(a, min(D) - 1), min(b, max(D) + 1)) en indices de [track], ou null si D est
 * vide.
 */
internal fun localizeDivergence(
    track: List<TrackPoint>,
    a: Int,
    b: Int,
    recalc: List<TrackPoint>,
    thresholdMeters: Double,
    projection: LocalProjection,
): Pair<Int, Int>? {
    if (recalc.isEmpty()) return null
    val origin = Projected(track.subList(a, b + 1), projection)
    val rec = Projected(recalc, projection)
    var low = Int.MAX_VALUE
    var high = -1
    for (k in 0 until origin.size) {
        if (rec.distanceTo(origin.xs[k], origin.ys[k]) > thresholdMeters) {
            low = min(low, a + k)
            high = max(high, a + k)
        }
    }
    for (j in 0 until rec.size) {
        if (origin.distanceTo(rec.xs[j], rec.ys[j]) > thresholdMeters) {
            var nearest = 0
            var nearestDistance = Double.MAX_VALUE
            for (k in 0 until origin.size) {
                val d = hypot(rec.xs[j] - origin.xs[k], rec.ys[j] - origin.ys[k])
                if (d < nearestDistance) {
                    nearestDistance = d
                    nearest = k
                }
            }
            low = min(low, a + nearest)
            high = max(high, a + nearest)
        }
    }
    if (high < 0) return null
    return max(a, low - 1) to min(b, high + 1)
}

/** Un morceau [start, end] de la trace d'origine, à recalculer par les sentiers ou à tracer droit. */
internal data class RevecSpan(val start: Int, val end: Int, val straight: Boolean)

/** Découpe [a, b] en [a, c1] routé, [c1, c2] droit, [c2, b] routé ; un morceau vide est omis. */
internal fun splitAtDivergence(a: Int, b: Int, c1: Int, c2: Int): List<RevecSpan> {
    val out = ArrayList<RevecSpan>(3)
    if (c1 > a) out.add(RevecSpan(a, c1, straight = false))
    out.add(RevecSpan(c1, c2, straight = true))
    if (c2 < b) out.add(RevecSpan(c2, b, straight = false))
    return out
}

/**
 * Localisation puis découpe ; si la localisation ne trouve rien ou couvre tout [a, b], le tronçon
 * entier, droit. Les morceaux rendus couvrent exactement [a, b], contigus, sans recouvrement.
 */
internal fun divergenceSpans(
    track: List<TrackPoint>,
    a: Int,
    b: Int,
    recalc: List<TrackPoint>,
    thresholdMeters: Double,
    projection: LocalProjection,
): List<RevecSpan> {
    val cut = localizeDivergence(track, a, b, recalc, thresholdMeters, projection)
    if (cut == null || (cut.first == a && cut.second == b)) return listOf(RevecSpan(a, b, straight = true))
    return splitAtDivergence(a, b, cut.first, cut.second)
}

/** Longueur cumulée (haversine) en mètres, une valeur par point, 0 au premier. */
internal fun cumulativeLengthsMeters(points: List<TrackPoint>): DoubleArray {
    val c = DoubleArray(points.size)
    for (i in 1 until points.size) {
        val p = points[i - 1]
        val q = points[i]
        c[i] = c[i - 1] + GeoMath.haversineMeters(p.latitude, p.longitude, q.latitude, q.longitude)
    }
    return c
}

/**
 * Lot H : un morceau [start, end] d'un essai avant la construction des lignes droites : [routed] est
 * la géométrie acceptée d'un tronçon routé, null pour une ligne droite (construite à la fin, depuis
 * les positions recalées). RIC-258 (lot R1a) : [ways] dit ce que les voies de [routed] sont (mesures et
 * passages difficiles de cette géométrie, que les fusions ne changent jamais), null pour une ligne droite.
 */
internal class RevecPiece(val start: Int, val end: Int, val routed: List<TrackPoint>?, val ways: LegWays? = null) {
    val straight: Boolean get() = routed == null
}

/**
 * Lot H : la position de chaque borne de [pieces] : le bout de la géométrie routée qui y finit, sinon
 * de celle qui y commence (le point d'accroche de BRouter) ; sinon le point de [track].
 */
internal fun recalibratedPositions(pieces: List<RevecPiece>, track: List<TrackPoint>): Map<Int, RoutePoint> {
    val out = HashMap<Int, RoutePoint>()
    for (s in pieces) {
        out[s.start] = track[s.start].toRoutePoint()
        out[s.end] = track[s.end].toRoutePoint()
    }
    // Ce qui commence à une borne, écrasé ensuite par ce qui y finit.
    for (s in pieces) s.routed?.let { out[s.start] = it.first().toRoutePoint() }
    for (s in pieces) s.routed?.let { out[s.end] = it.last().toRoutePoint() }
    return out
}

/**
 * Lot H : les morceaux droits consécutifs de [pieces] fusionnés ([cumulative] : longueurs cumulées
 * de [track]).
 *
 * 1. Un morceau droit de longueur d'origine nulle (deux indices au même endroit) est fusionné
 *    d'office avec un voisin droit (celui d'avant, sinon celui d'après) ; sans voisin droit, il est
 *    retiré et ses voisins routés se touchent : le suivant commence à l'indice où le droit
 *    commençait (même endroit) ; en toute fin, le précédent finit où le droit finissait.
 * 2. Deux droits consécutifs [a, c] et [c, b] deviennent [a, b] quand tout point de [track] entre a et
 *    b est à moins de [thresholdMeters] de la corde qui joint les positions recalées de a et b
 *    ([recalibratedPositions] : la ligne droite sera tracée entre elles), en projection locale. On
 *    recommence tant que quelque chose fusionne.
 */
internal fun mergeStraightPieces(
    pieces: List<RevecPiece>,
    track: List<TrackPoint>,
    cumulative: DoubleArray,
    projection: LocalProjection,
    thresholdMeters: Double = THRESHOLD_TRAILS_METERS,
): List<RevecPiece> {
    val out = pieces.toMutableList()
    var i = 0
    while (i < out.size && out.size > 1) {
        val s = out[i]
        if (!s.straight || cumulative[s.end] - cumulative[s.start] > 0.0) {
            i++
            continue
        }
        val prev = out.getOrNull(i - 1)
        val next = out.getOrNull(i + 1)
        when {
            prev != null && prev.straight -> out[i - 1] = RevecPiece(prev.start, s.end, null)
            next != null && next.straight -> out[i + 1] = RevecPiece(s.start, next.end, null)
            next != null -> out[i + 1] = RevecPiece(s.start, next.end, next.routed, next.ways)
            prev != null -> out[i - 1] = RevecPiece(prev.start, s.end, prev.routed, prev.ways)
        }
        out.removeAt(i)
    }
    val positions = recalibratedPositions(out, track)
    var merged = true
    while (merged) {
        merged = false
        var k = 0
        while (k < out.size - 1) {
            val first = out[k]
            val second = out[k + 1]
            if (first.straight && second.straight &&
                chordHolds(track, first.start, second.end, positions.getValue(first.start), positions.getValue(second.end), projection, thresholdMeters)
            ) {
                out[k] = RevecPiece(first.start, second.end, null)
                out.removeAt(k + 1)
                merged = true
            } else {
                k++
            }
        }
    }
    return out
}

/** Tout point de [track] entre [a] et [b] est-il à moins de [thresholdMeters] de la corde [from, to] ? */
private fun chordHolds(
    track: List<TrackPoint>,
    a: Int,
    b: Int,
    from: RoutePoint,
    to: RoutePoint,
    projection: LocalProjection,
    thresholdMeters: Double,
): Boolean {
    val f = TrackPoint(from.latitude, from.longitude, null, null)
    val t = TrackPoint(to.latitude, to.longitude, null, null)
    val ax = projection.x(f)
    val ay = projection.y(f)
    val bx = projection.x(t)
    val by = projection.y(t)
    return (a..b).all { i ->
        val p = track[i]
        pointToSegmentMeters(projection.x(p), projection.y(p), ax, ay, bx, by) < thresholdMeters
    }
}

private fun TrackPoint.toRoutePoint() = RoutePoint(latitude, longitude)
