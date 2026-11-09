package com.bivouac.app.route.revec

import com.bivouac.app.data.gpx.GeoMath
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.LegMode
import com.bivouac.app.route.LegState
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RouteLeg
import com.bivouac.app.route.RoutePoint
import com.bivouac.app.route.RoutingEngine
import com.bivouac.app.route.RoutingResult
import com.bivouac.app.route.StraightLegBuilder
import com.bivouac.app.route.straightLegGeometry
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/*
 * RIC-23 (lot G1) : moteur de revectorisation. Transforme une trace importée en parcours de
 * Bivouac : des points d'appui, des tronçons recalculés par BRouter là où un chemin correspond, des
 * lignes droites ailleurs. Aucun texte destiné à l'utilisateur : des données et des événements,
 * que l'écran (lot G2) traduit.
 */

/** Événements de progression, émis dans l'ordre, sur la coroutine de [Revectorizer.revectorize]. */
sealed interface RevecEvent {
    /** Début de l'essai [attempt] (1 ou 2), Douglas-Peucker à [toleranceMeters]. */
    data class AttemptStarted(val attempt: Int, val toleranceMeters: Double) : RevecEvent

    /**
     * Phase 1, émis juste avant l'appel du tronçon de base [index] (1 à [total]) ; [total] est connu
     * dès l'extraction des points d'appui, donc dès le premier événement.
     */
    data class BaseLeg(val attempt: Int, val index: Int, val total: Int) : RevecEvent

    /**
     * Phase 2 : une fois à la fin de la phase 1 avec [done] = 0 (même si [max] vaut 0), puis juste
     * avant chaque appel de zoom, [done] comptant les appels de zoom réellement faits (1, 2, ...).
     * [max] = [ZOOM_CALLS_PER_LEG] × le nombre de tronçons divergents de l'essai (lot G2 : sans les
     * tronçons en échec, qui ne zooment pas) : un maximum, [done] peut s'arrêter avant.
     */
    data class Refining(val attempt: Int, val done: Int, val max: Int) : RevecEvent
}

/** Un tronçon du parcours produit : son mode et sa géométrie, prête pour [LegState.Computed]. */
data class RevecLeg(val mode: LegMode, val points: List<TrackPoint>)

/** Agrégats d'un essai. */
data class RevecAttemptStats(
    val attempt: Int,
    val toleranceMeters: Double,
    val straightLegCount: Int,
    /** Part de la longueur d'ORIGINE (haversine) couverte par des tronçons droits, en %. */
    val straightSharePercent: Double,
    val anchorCount: Int,
    /** Appels à BRouter (base et zoom) ; les lignes droites n'en font aucun. */
    val callCount: Int,
    val duration: Duration,
)

/** Bilan : les agrégats de l'essai retenu, les appels et la durée de toute la revectorisation. */
data class RevecSummary(
    val chosenAttempt: Int,
    val attempts: List<RevecAttemptStats>,
    val callCount: Int,
    val duration: Duration,
) {
    val chosen: RevecAttemptStats get() = attempts.first { it.attempt == chosenAttempt }
    val straightLegCount: Int get() = chosen.straightLegCount
    val straightSharePercent: Double get() = chosen.straightSharePercent
    val anchorCount: Int get() = chosen.anchorCount
}

/** Ce que rend [Revectorizer.revectorize]. Ni bivouacs ni nom : le lot G2 s'en occupe. */
sealed interface RevecResult {
    /**
     * Le parcours : [points] (points d'appui) et [legs] (`legs[i]` relie `points[i]` à
     * `points[i + 1]`). Lot H : un point d'appui touché par un tronçon routé est à la position du bout
     * de sa géométrie (le point d'accroche de BRouter) ; sinon au point de la trace d'origine.
     */
    data class Done(val points: List<RoutePoint>, val legs: List<RevecLeg>, val summary: RevecSummary) : RevecResult {
        /**
         * Le brouillon de l'écran de création, tous tronçons calculés. Ids provisoires (1, 2, ...)
         * comme [RouteDraft.fromHikeTrack] : [com.bivouac.app.route.RouteDraftController.load] les
         * renumérote.
         */
        fun toDraft(): RouteDraft =
            RouteDraft(points, legs.mapIndexed { i, leg -> RouteLeg(i + 1L, leg.mode, LegState.Computed(leg.points)) })
    }

    /**
     * Arrêt sans parcours : BRouter absent ([RoutingResult.NotInstalled]), pas prêt
     * ([RoutingResult.NotReady]) ou carré manquant ([RoutingResult.MissingTile]), dans [cause].
     */
    data class Aborted(val cause: RoutingResult) : RevecResult
}

/** Écart maximal (Hausdorff symétrique) au-delà duquel un recalcul est refusé (décision 1, 09/11). */
internal const val ACCEPT_THRESHOLD_METERS = 60.0

/**
 * Lot H (décision de Seb du 09/11) : un recalcul dont la géométrie fait moins de cette fraction de la
 * longueur d'origine du tronçon est un échec (ligne droite, sans zoom), même sous le seuil d'écart.
 * Au banc du 09/11, 10 tronçons routés acceptés sur 731 avaient les deux bouts accrochés presque au
 * même nœud : géométrie de moins de la moitié de l'origine, écart de 41 à 60 m. Exemple relevé à la
 * recette (52 points, seuil 60 m) : 13 m de géométrie pour 63 m de trace, écart de 58,4 m, accepté
 * avant ce critère et invisible sous le marqueur.
 */
internal const val MIN_LENGTH_RATIO = 0.5

/** Essai 1 : Douglas-Peucker large, peu de points d'appui (décision 3, 09/11). */
internal const val FIRST_TOLERANCE_METERS = 50.0

/** Essai 2, seulement si l'essai 1 a produit un tronçon droit : plus de points, tronçons plus courts. */
internal const val SECOND_TOLERANCE_METERS = 25.0

/**
 * Délai BRouter par appel, pour ce flux seulement (décision 4, 09/11) : au banc, deux tronçons de
 * glacier ont réussi en 11 et 16 s, un tronçon de 1,5 km a dépassé 60 s.
 */
internal const val MAX_RUNNING_SECONDS = 20

/**
 * Appels de zoom au plus par tronçon divergent (décision 2, deux passes) : passe 1, deux morceaux
 * routés autour du milieu droit ; passe 2, chacun d'eux redécoupé en deux morceaux routés.
 */
internal const val ZOOM_CALLS_PER_LEG = 6

/** Égalité de part droite entre les deux essais, en points de pourcentage (décision 3, 09/11). */
internal const val SHARE_TIE_POINTS = 1.0

/**
 * Le meilleur des deux essais (décision 3) : la plus faible part droite ; à égalité à
 * [SHARE_TIE_POINTS] près, le moins de points d'appui ; à nombre égal, la plus faible part ; à part
 * égale, l'essai 1.
 */
internal fun preferredAttempt(first: RevecAttemptStats, second: RevecAttemptStats): RevecAttemptStats {
    val gap = second.straightSharePercent - first.straightSharePercent
    if (abs(gap) > SHARE_TIE_POINTS) return if (gap < 0) second else first
    if (first.anchorCount != second.anchorCount) return if (second.anchorCount < first.anchorCount) second else first
    return if (gap < 0) second else first
}

/**
 * RIC-23 (lot G1) : la revectorisation. Appels séquentiels, un à la fois, dans l'ordre du parcours,
 * chacun borné à [MAX_RUNNING_SECONDS]. Le cycle de vie de [engine] (bind, unbind) appartient à
 * l'appelant.
 */
class Revectorizer(
    private val engine: RoutingEngine,
    private val straightLegs: StraightLegBuilder,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    /**
     * Revectorise [track] (au moins deux points). Annulation : la coroutine s'arrête avant l'appel
     * suivant et lève [CancellationException], aucun résultat n'est rendu ; un appel BRouter en
     * cours va à son terme ou à son délai.
     */
    suspend fun revectorize(track: HikeTrack, onEvent: (RevecEvent) -> Unit = {}): RevecResult {
        val points = track.points
        require(points.size >= 2) { "${points.size} points" }
        val start = timeSource.markNow()
        val context = TrackContext(points, cumulativeLengthsMeters(points), LocalProjection.centeredOn(points))
        return try {
            val first = Attempt(context, 1, FIRST_TOLERANCE_METERS, onEvent).run()
            val outcomes = if (first.stats.straightLegCount == 0) {
                listOf(first)
            } else {
                listOf(first, Attempt(context, 2, SECOND_TOLERANCE_METERS, onEvent).run())
            }
            val chosen = outcomes.singleOrNull() ?: outcomes.first { it.stats === preferredAttempt(first.stats, outcomes[1].stats) }
            RevecResult.Done(
                points = chosen.positions,
                legs = chosen.pieces.map { RevecLeg(it.mode, it.geometry) },
                summary = RevecSummary(
                    chosenAttempt = chosen.stats.attempt,
                    attempts = outcomes.map { it.stats },
                    callCount = outcomes.sumOf { it.stats.callCount },
                    duration = start.elapsedNow(),
                ),
            )
        } catch (abort: AbortSignal) {
            RevecResult.Aborted(abort.refusal)
        }
    }

    private class TrackContext(val points: List<TrackPoint>, val cumulative: DoubleArray, val projection: LocalProjection)

    private class Piece(val start: Int, val end: Int, val mode: LegMode, val geometry: List<TrackPoint>)

    private class AttemptOutcome(val pieces: List<Piece>, val positions: List<RoutePoint>, val stats: RevecAttemptStats)

    /** Un refus qui arrête tout ; jamais une [CancellationException]. */
    private class AbortSignal(val refusal: RoutingResult) : Exception() {
        override fun fillInStackTrace(): Throwable = this
    }

    /** Ce que le moteur retient d'un appel : un recalcul (et son écart) ou un échec du tronçon. */
    private sealed interface CallOutcome {
        class Routed(val points: List<TrackPoint>, val deviation: Double) : CallOutcome

        data object Failed : CallOutcome
    }

    private inner class Attempt(
        private val ctx: TrackContext,
        private val number: Int,
        private val tolerance: Double,
        private val onEvent: (RevecEvent) -> Unit,
    ) {
        private var calls = 0
        private var zoomCalls = 0
        private var zoomMax = 0

        suspend fun run(): AttemptOutcome {
            val mark = timeSource.markNow()
            onEvent(RevecEvent.AttemptStarted(number, tolerance))
            val anchors = douglasPeuckerIndices(ctx.points, tolerance, ctx.projection)
            val n = anchors.size - 1
            val perLeg = arrayOfNulls<List<RevecPiece>>(n)
            val divergent = ArrayList<Pair<Int, List<TrackPoint>>>()
            // Phase 1 : un appel par tronçon de base.
            for (k in 0 until n) {
                onEvent(RevecEvent.BaseLeg(number, k + 1, n))
                val a = anchors[k]
                val b = anchors[k + 1]
                when (val outcome = call(a, b)) {
                    is CallOutcome.Routed ->
                        if (outcome.deviation <= ACCEPT_THRESHOLD_METERS) {
                            perLeg[k] = listOf(RevecPiece(a, b, outcome.points))
                        } else {
                            divergent += k to outcome.points
                        }
                    CallOutcome.Failed -> {
                        // Échec, quel qu'en soit le motif : ligne droite, sans zoom (décision 2).
                        perLeg[k] = listOf(RevecPiece(a, b, null))
                    }
                }
            }
            // Phase 2 : zoom ciblé sur les tronçons divergents ; les tronçons en échec ne zooment
            // pas, ils ne comptent pas dans le maximum (lot G2).
            zoomMax = ZOOM_CALLS_PER_LEG * divergent.size
            onEvent(RevecEvent.Refining(number, 0, zoomMax))
            for ((k, recalc) in divergent) perLeg[k] = zoom(anchors[k], anchors[k + 1], recalc, pass = 1)

            // Lot H : fusion des lignes droites consécutives, puis, depuis les positions recalées,
            // construction des lignes droites ; les statistiques viennent après.
            val spans = mergeStraightPieces(perLeg.flatMap { it!! }, ctx.points, ctx.cumulative, ctx.projection)
            val positions = recalibratedPositions(spans, ctx.points)
            val pieces = spans.map { span ->
                span.routed?.let { Piece(span.start, span.end, LegMode.TRAILS, it) }
                    ?: straight(span.start, span.end, positions.getValue(span.start), positions.getValue(span.end))
            }
            val boundaries = listOf(pieces.first().start) + pieces.map { it.end }
            val total = ctx.cumulative.last()
            val straightLength = pieces.filter { it.mode == LegMode.STRAIGHT }.sumOf { ctx.cumulative[it.end] - ctx.cumulative[it.start] }
            val stats = RevecAttemptStats(
                attempt = number,
                toleranceMeters = tolerance,
                straightLegCount = pieces.count { it.mode == LegMode.STRAIGHT },
                // Trace de longueur nulle (tous points confondus) : rien n'est « en ligne droite » au sens de la part.
                straightSharePercent = if (total > 0) straightLength / total * 100 else 0.0,
                anchorCount = boundaries.size,
                callCount = calls,
                duration = mark.elapsedNow(),
            )
            return AttemptOutcome(pieces, boundaries.map { positions.getValue(it) }, stats)
        }

        /**
         * Passe [pass] (1 ou 2) du zoom de [a, b] face à [recalc] : localisation, découpe ; un morceau
         * routé encore divergent est redécoupé en passe 2, et passe entier en ligne droite après.
         */
        private suspend fun zoom(a: Int, b: Int, recalc: List<TrackPoint>, pass: Int): List<RevecPiece> {
            val out = ArrayList<RevecPiece>()
            for (span in divergenceSpans(ctx.points, a, b, recalc, ACCEPT_THRESHOLD_METERS, ctx.projection)) {
                if (span.straight) {
                    out += RevecPiece(span.start, span.end, null)
                    continue
                }
                val outcome = call(span.start, span.end, zoom = true)
                when {
                    outcome !is CallOutcome.Routed -> out += RevecPiece(span.start, span.end, null)
                    outcome.deviation <= ACCEPT_THRESHOLD_METERS -> out += RevecPiece(span.start, span.end, outcome.points)
                    pass == 1 -> out += zoom(span.start, span.end, outcome.points, pass = 2)
                    else -> out += RevecPiece(span.start, span.end, null)
                }
            }
            return out
        }

        /** Longueur d'origine (haversine, le long de la trace) du morceau [a, b]. */
        private fun originLength(a: Int, b: Int): Double = ctx.cumulative[b] - ctx.cumulative[a]

        private suspend fun call(a: Int, b: Int, zoom: Boolean = false): CallOutcome {
            if (zoom) onEvent(RevecEvent.Refining(number, ++zoomCalls, zoomMax))
            currentCoroutineContext().ensureActive()
            val from = ctx.points[a].toRoutePoint()
            val to = ctx.points[b].toRoutePoint()
            calls++
            val result = try {
                engine.route(from, to, MAX_RUNNING_SECONDS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Même lecture que le brouillon de l'écran de création.
                RoutingResult.OtherError(e.toString())
            }
            return when (result) {
                // Un GPX d'un seul point (les deux bouts accrochés au même nœud) est un échec du tronçon ;
                // lot H : une géométrie de moins de MIN_LENGTH_RATIO de la longueur d'origine aussi.
                is RoutingResult.Success ->
                    if (result.points.size < 2 || polylineLengthMeters(result.points) < MIN_LENGTH_RATIO * originLength(a, b)) {
                        CallOutcome.Failed
                    } else {
                        CallOutcome.Routed(result.points, hausdorffMeters(result.points, ctx.points.subList(a, b + 1), ctx.projection))
                    }
                is RoutingResult.OtherError -> CallOutcome.Failed
                // Sonde ou série : sans BRouter prêt, ou avec un carré manquant, tout se ferait en
                // lignes droites, en silence ; on s'arrête.
                RoutingResult.NotInstalled, RoutingResult.NotReady, is RoutingResult.MissingTile -> throw AbortSignal(result)
            }
        }

        /**
         * Ligne droite par [StraightLegBuilder] (lot F1), jamais par BRouter, de [from] à [to] : les
         * positions recalées des bornes [a] et [b] (lot H).
         */
        private suspend fun straight(a: Int, b: Int, from: RoutePoint, to: RoutePoint): Piece {
            currentCoroutineContext().ensureActive()
            val geometry = try {
                straightLegs.build(from, to)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Modèle de terrain en erreur : la géométrie seule, sans altitude.
                straightLegGeometry(from, to)
            }
            return Piece(a, b, LegMode.STRAIGHT, geometry)
        }
    }
}

private fun TrackPoint.toRoutePoint() = RoutePoint(latitude, longitude)


/** Longueur haversine d'une polyligne, en mètres. */
private fun polylineLengthMeters(points: List<TrackPoint>): Double =
    points.zipWithNext().sumOf { (p, q) -> GeoMath.haversineMeters(p.latitude, p.longitude, q.latitude, q.longitude) }
