package com.bivouac.app.route.revec

import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.EngineAvailability
import com.bivouac.app.route.LegMeasures
import com.bivouac.app.route.LegMode
import com.bivouac.app.route.LegState
import com.bivouac.app.route.LegWays
import com.bivouac.app.route.MarkedLevel
import com.bivouac.app.route.RoutePoint
import com.bivouac.app.route.RoutingEngine
import com.bivouac.app.route.RoutingResult
import com.bivouac.app.route.StraightLegBuilder
import com.bivouac.app.route.straightLegGeometry
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-23 (lot G1) : le moteur de revectorisation face à un moteur de routage scripté par paire de
 * points. Coordonnées inventées, sur l'équateur : 0,001 degré vaut environ 111,2 m. Aucun appel
 * réel à BRouter.
 */
class RevectorizerTest {

    private fun p(lat: Double, lon: Double) = TrackPoint(lat, lon, null, null)

    /** [n] points alignés vers l'est, espacés de 0,001 degré. */
    private fun line(n: Int) = (0 until n).map { p(0.0, it * 0.001) }

    /** 11 points vers l'est puis 10 vers le nord : un coude à l'indice 10, gardé par Douglas-Peucker. */
    private fun corner() = line(11) + (1..10).map { p(it * 0.001, 0.010) }

    /**
     * Faux moteur : retrouve les indices de la trace par les coordonnées (points distincts dans ces
     * tests) et répond par [script]. Journalise les appels, le délai demandé, la concurrence ; chaque
     * appel avance l'horloge de 12 ms (médiane du banc).
     */
    private class ScriptedEngine(
        private val track: List<TrackPoint>,
        private val clock: TestTimeSource = TestTimeSource(),
        private val log: MutableList<Any> = mutableListOf(),
        private val script: (Int, Int) -> RoutingResult,
    ) : RoutingEngine {
        val calls = mutableListOf<Pair<Int, Int>>()
        val delays = mutableListOf<Int?>()
        private var inFlight = 0
        var maxInFlight = 0

        override fun bind() = EngineAvailability.BOUND

        override fun unbind() = Unit

        override suspend fun route(
            from: RoutePoint,
            to: RoutePoint,
            maxRunningSeconds: Int?,
            variant: RouteVariant,
            markedLevel: MarkedLevel,
        ): RoutingResult {
            val a = indexOf(from)
            val b = indexOf(to)
            calls += a to b
            delays += maxRunningSeconds
            log += "call $a-$b"
            inFlight++
            maxInFlight = max(maxInFlight, inFlight)
            yield()
            clock += 12.milliseconds
            inFlight--
            return script(a, b)
        }

        private fun indexOf(r: RoutePoint) = track.indexOfFirst { it.latitude == r.latitude && it.longitude == r.longitude }.also { check(it >= 0) }
    }

    private fun follow(track: List<TrackPoint>, a: Int, b: Int) = RoutingResult.Success(track.subList(a, b + 1).toList())

    /** Le recalcul suit l'origine sauf son milieu, décalé de 0,002 degré (~222 m) : il diverge toujours. */
    private fun bumped(track: List<TrackPoint>, a: Int, b: Int): RoutingResult {
        val rec = track.subList(a, b + 1).toMutableList()
        if (b - a >= 2) {
            val m = (b - a) / 2
            rec[m] = p(rec[m].latitude + 0.002, rec[m].longitude)
        } else {
            rec.add(1, p(track[a].latitude + 0.002, (track[a].longitude + track[b].longitude) / 2))
        }
        return RoutingResult.Success(rec)
    }

    private fun revectorizer(engine: RoutingEngine, clock: TestTimeSource = TestTimeSource()) =
        Revectorizer(engine, StraightLegBuilder.WITHOUT_MODEL, clock)

    private fun run(engine: RoutingEngine, track: List<TrackPoint>, clock: TestTimeSource = TestTimeSource(), events: MutableList<Any> = mutableListOf()) =
        runBlocking { revectorizer(engine, clock).revectorize(HikeTrack("trace", track)) { events += it } }

    /** Lot I : la variante « Par les sentiers » (seuil 60 m), celle des lots G1 à H. */
    private fun done(result: RevecResult) = (result as RevecResult.Done).variant(RevecLevel.TRAILS)!!

    // --- Tronçon par tronçon ---

    @Test
    fun anAcceptedLegKeepsTheRecalcAndASingleAttemptIsEnough() {
        val track = line(21)
        val engine = ScriptedEngine(track) { a, b -> follow(track, a, b) }
        val r = done(run(engine, track))
        assertEquals(listOf(0 to 20), engine.calls)
        assertEquals(listOf(RevecLeg(LegMode.TRAILS, track)), r.legs)
        assertEquals(listOf(RoutePoint(0.0, 0.0), RoutePoint(0.0, 0.020)), r.points)
        assertEquals(1, r.summary.attempts.size)
        assertEquals(1, r.summary.chosenAttempt)
        assertEquals(0, r.summary.straightLegCount)
        assertEquals(0.0, r.summary.straightSharePercent, 0.0)
        assertEquals(2, r.summary.anchorCount)
        assertEquals(1, r.summary.callCount)
    }

    @Test
    fun aRoutedLegCarriesItsWaysIntoTheDraftInClassic() {
        // RIC-258 (lot R1a) : « Rendre modifiable » calcule en Classique ; les passages difficiles de la
        // réponse arrivent dans l'état calculé du tronçon, comme pour l'écran de création.
        val track = line(21)
        val ways = LegWays(LegMeasures(2000.0, 1500.0, 0.0, 500.0, 900.0, 5), listOf(DifficultPassage(4, 9, 5, 450.0)))
        val engine = ScriptedEngine(track) { a, b -> RoutingResult.Success(track.subList(a, b + 1).toList(), ways) }
        val r = done(run(engine, track))
        assertEquals(ways, r.legs.single().ways)
        val state = r.toDraft().legs.single().state as LegState.Computed
        assertEquals(RouteVariant.CLASSIC, state.variant)
        assertEquals(ways.measures, state.measures)
        assertEquals(ways.difficult, state.difficult)
        assertEquals(ways.difficult, r.toDraft().toHikeTrack("x")!!.difficultPassages)
    }

    @Test
    fun aDivergentLegIsZoomedThenAcceptedAroundAStraightMiddle() {
        val track = line(21)
        val clock = TestTimeSource()
        val engine = ScriptedEngine(track, clock) { a, b ->
            if (a == 0 && b == 20) {
                RoutingResult.Success(track.toMutableList().also { it[10] = p(0.002, 0.010) })
            } else {
                follow(track, a, b)
            }
        }
        val r = done(run(engine, track, clock))
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT, LegMode.TRAILS), r.legs.map { it.mode })
        assertEquals(listOf(0, 9, 11, 20).map { RoutePoint(track[it].latitude, track[it].longitude) }, r.points)
        assertEquals(track.subList(0, 10), r.legs[0].points)
        assertEquals(straightLegGeometry(r.points[1], r.points[2]), r.legs[1].points)
        assertEquals(track.subList(11, 21), r.legs[2].points)
        // Une part droite non nulle : l'essai 2 a lieu ; même découpe, essai 1 gardé à égalité.
        assertEquals(listOf(0 to 20, 0 to 9, 11 to 20, 0 to 20, 0 to 9, 11 to 20), engine.calls)
        assertEquals(2, r.summary.attempts.size)
        assertEquals(1, r.summary.chosenAttempt)
        assertEquals(1, r.summary.straightLegCount)
        assertEquals(10.0, r.summary.straightSharePercent, 1e-9)
        assertEquals(4, r.summary.anchorCount)
        assertEquals(6, r.summary.callCount)
        assertEquals(listOf(3, 3), r.summary.attempts.map { it.callCount })
        assertEquals(72.milliseconds, r.summary.duration)
        assertEquals(36.milliseconds, r.summary.attempts[0].duration)
        // Directement consommable par l'écran de création.
        val draft = r.toDraft()
        assertTrue(draft.isComplete)
        assertEquals(r.points, draft.points)
        assertNotNull(draft.toHikeTrack("x")?.anchors)
    }

    @Test
    fun aLegStillDivergentAfterTwoPassesEndsStraight() {
        val track = line(41)
        val events = mutableListOf<Any>()
        val engine = ScriptedEngine(track) { a, b -> bumped(track, a, b) }
        val r = done(run(engine, track, events = events))
        // Passe 0 : [0, 40] ; passe 1 : [0, 19] et [21, 40] ; passe 2 : [0, 8], [10, 19], [21, 29], [31, 40].
        assertEquals(
            listOf(0 to 40, 0 to 19, 0 to 8, 10 to 19, 21 to 40, 21 to 29, 31 to 40),
            engine.calls.take(7),
        )
        // Lot H : les sept morceaux droits, sur une trace rectiligne, fusionnent en un seul.
        assertEquals(listOf(LegMode.STRAIGHT), r.legs.map { it.mode })
        assertEquals(listOf(0, 40).map { RoutePoint(track[it].latitude, track[it].longitude) }, r.points)
        assertEquals(1, r.summary.straightLegCount)
        assertEquals(2, r.summary.anchorCount)
        assertEquals(100.0, r.summary.straightSharePercent, 1e-9)
        assertEquals(7, r.summary.attempts[0].callCount)
        // Six appels de zoom, le maximum annoncé pour un niveau. Lot I : le tronçon diverge aux deux
        // seuils, le maximum compte les deux niveaux (12) ; les découpes sont les mêmes à 30 et à 60 m,
        // le cache de l'essai sert le second niveau sans appel : six appels réels seulement.
        val refining = events.filterIsInstance<RevecEvent.Refining>().filter { it.attempt == 1 }
        assertEquals((0..6).map { RevecEvent.Refining(1, it, 12) }, refining)
        val result = run(ScriptedEngine(track) { a, b -> bumped(track, a, b) }, track) as RevecResult.Done
        assertEquals(14, result.callCount)
        assertEquals(listOf(7, 7), result.variant(RevecLevel.TRAILS)!!.summary.attempts.map { it.callCount })
    }

    @Test
    fun aFailedLegGoesStraightWithoutZoom() {
        val track = line(21)
        for (failure in listOf(RoutingResult.OtherError("pass1 timeout after 20 seconds"), RoutingResult.Success(listOf(track[0])))) {
            val events = mutableListOf<Any>()
            val engine = ScriptedEngine(track) { _, _ -> failure }
            val r = done(run(engine, track, events = events))
            assertEquals(listOf(RevecLeg(LegMode.STRAIGHT, straightLegGeometry(r.points[0], r.points[1]))), r.legs)
            // Un appel par essai, aucun zoom.
            assertEquals(listOf(0 to 20, 0 to 20), engine.calls)
            // Lot G2 : un tronçon en échec ne compte pas dans le maximum de la phase 2.
            assertTrue(events.filterIsInstance<RevecEvent.Refining>().all { it.done == 0 && it.max == 0 })
            assertEquals(100.0, r.summary.straightSharePercent, 1e-9)
        }
    }

    @Test
    fun theRefineMaximumCountsDivergentLegsOnlyNotFailedOnes() {
        // Lot G2, retouche du moteur : le premier tronçon diverge, le second échoue ; M = 6, pas 12.
        val track = corner()
        val events = mutableListOf<Any>()
        val engine = ScriptedEngine(track) { a, b ->
            when {
                a == 0 && b == 10 -> bumped(track, a, b)
                a == 10 && b == 20 -> RoutingResult.OtherError("x")
                else -> follow(track, a, b)
            }
        }
        run(engine, track, events = events)
        val refining = events.filterIsInstance<RevecEvent.Refining>().filter { it.attempt == 1 }
        assertTrue(refining.isNotEmpty())
        // Lot I : le tronçon diverge aux deux seuils, 6 par niveau ; toujours pas 24.
        assertTrue(refining.all { it.max == 12 })
    }

    // --- Abandon ---

    @Test
    fun aProbeRefusalAbortsWithoutAnyOtherCall() {
        val track = corner()
        for (refusal in listOf(RoutingResult.NotInstalled, RoutingResult.NotReady, RoutingResult.MissingTile("E0_N0"))) {
            val engine = ScriptedEngine(track) { _, _ -> refusal }
            assertEquals(RevecResult.Aborted(refusal), run(engine, track))
            assertEquals(1, engine.calls.size)
        }
    }

    @Test
    fun aMissingTileInTheMiddleOfTheSeriesAbortsEverything() {
        val track = corner()
        val engine = ScriptedEngine(track) { a, b -> if (a == 10) RoutingResult.MissingTile("E0_N0") else follow(track, a, b) }
        assertEquals(RevecResult.Aborted(RoutingResult.MissingTile("E0_N0")), run(engine, track))
        assertEquals(listOf(0 to 10, 10 to 20), engine.calls)
    }

    @Test
    fun aMissingTileDuringTheZoomAbortsToo() {
        val track = line(21)
        val engine = ScriptedEngine(track) { a, b ->
            when {
                a == 0 && b == 20 -> RoutingResult.Success(track.toMutableList().also { it[10] = p(0.002, 0.010) })
                a == 11 -> RoutingResult.MissingTile("E0_N0")
                else -> follow(track, a, b)
            }
        }
        assertEquals(RevecResult.Aborted(RoutingResult.MissingTile("E0_N0")), run(engine, track))
        assertEquals(listOf(0 to 20, 0 to 9, 11 to 20), engine.calls)
    }

    // --- Deux essais ---

    @Test
    fun theSecondAttemptWinsWithALowerStraightShare() {
        // Rampe inventée culminant à ~40 m au point 10 : ignorée à 50 m (un tronçon), gardée à 25 m (deux).
        val track = (0..20).map { p(0.000036 * min(it, 20 - it), it * 0.001) }
        val engine = ScriptedEngine(track) { a, b -> if (a == 0 && b == 20) RoutingResult.OtherError("x") else follow(track, a, b) }
        val r = done(run(engine, track))
        assertEquals(listOf(0 to 20, 0 to 10, 10 to 20), engine.calls)
        assertEquals(2, r.summary.chosenAttempt)
        assertEquals(listOf(100.0, 0.0), r.summary.attempts.map { it.straightSharePercent })
        assertEquals(listOf(50.0, 25.0), r.summary.attempts.map { it.toleranceMeters })
        assertEquals(listOf(LegMode.TRAILS, LegMode.TRAILS), r.legs.map { it.mode })
        assertEquals(3, r.summary.anchorCount)
        assertEquals(3, r.summary.callCount)
    }

    private fun stats(attempt: Int, share: Double, anchors: Int) = RevecAttemptStats(attempt, 0.0, 0, share, anchors, 0, Duration.ZERO)

    @Test
    fun selectionLowerShareThenFewerAnchorsWithinOnePoint() {
        val a = stats(1, 10.0, 6)
        assertEquals(2, preferredAttempt(a, stats(2, 5.0, 9)).attempt) // part nettement plus faible
        assertEquals(1, preferredAttempt(a, stats(2, 12.0, 2)).attempt) // part nettement plus forte
        assertEquals(2, preferredAttempt(a, stats(2, 10.8, 4)).attempt) // égalité à 1 point : moins de points
        assertEquals(1, preferredAttempt(a, stats(2, 9.0, 8)).attempt) // égalité à 1 point (borne comprise) : moins de points
        assertEquals(2, preferredAttempt(a, stats(2, 9.5, 6)).attempt) // même nombre : la part la plus faible
        assertEquals(1, preferredAttempt(a, stats(2, 10.0, 6)).attempt) // tout égal : l'essai 1
    }

    // --- Appels, annulation, événements ---

    @Test
    fun everyCallAsksTwentySecondsAndCallsAreSequential() {
        val track = line(41)
        val engine = ScriptedEngine(track) { a, b -> bumped(track, a, b) }
        run(engine, track)
        assertEquals(14, engine.delays.size)
        assertTrue(engine.delays.all { it == 20 })
        assertEquals(1, engine.maxInFlight)
    }

    @Test
    fun cancellingBetweenTwoCallsStopsWithoutResult() = runBlocking {
        val track = corner()
        val engine = ScriptedEngine(track) { a, b -> follow(track, a, b) }
        var result: RevecResult? = null
        val job = launch {
            val self = coroutineContext[Job]!!
            result = revectorizer(engine).revectorize(HikeTrack("trace", track)) { e ->
                if (e is RevecEvent.BaseLeg && e.index == 2) self.cancel()
            }
        }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(listOf(0 to 10), engine.calls)
        assertNull(result)
    }

    @Test
    fun nIsKnownBeforeTheFirstCallAndMAfterPhaseOne() {
        val track = corner().toMutableList()
        val log = mutableListOf<Any>()
        // Le premier tronçon diverge (bosse au point 5), le second est accepté.
        val engine = ScriptedEngine(track, log = log) { a, b ->
            if (a == 0 && b == 10) RoutingResult.Success(track.subList(0, 11).toMutableList().also { it[5] = p(0.002, 0.005) }) else follow(track, a, b)
        }
        runBlocking { revectorizer(engine).revectorize(HikeTrack("trace", track)) { log += it } }
        val attempt1 = log.takeWhile { it != RevecEvent.AttemptStarted(2, SECOND_TOLERANCE_METERS) }
        assertEquals(
            listOf(
                RevecEvent.AttemptStarted(1, FIRST_TOLERANCE_METERS),
                RevecEvent.BaseLeg(1, 1, 2),
                "call 0-10",
                RevecEvent.BaseLeg(1, 2, 2),
                "call 10-20",
                // Lot I : la bosse (~222 m) diverge aux deux seuils, M = 6 × 2.
                RevecEvent.Refining(1, 0, 12),
                RevecEvent.Refining(1, 1, 12),
                "call 0-4",
                RevecEvent.Refining(1, 2, 12),
                "call 6-10",
            ),
            attempt1,
        )
    }

    // --- Lot H : recalage, critère des 50 %, fusion ---

    /** [r] accroché 0,0002 degré (environ 22 m) plus au nord, à ses deux bouts seulement. */
    private fun snappedEnds(r: RoutingResult): RoutingResult {
        val pts = (r as RoutingResult.Success).points.toMutableList()
        pts[0] = p(pts[0].latitude + 0.0002, pts[0].longitude)
        pts[pts.lastIndex] = p(pts.last().latitude + 0.0002, pts.last().longitude)
        return RoutingResult.Success(pts)
    }

    @Test
    fun boundariesAreSnappedAndStraightLegsStartFromThem() {
        val track = line(21)
        val engine = ScriptedEngine(track) { a, b ->
            if (a == 0 && b == 20) {
                RoutingResult.Success(track.toMutableList().also { it[10] = p(0.002, 0.010) })
            } else {
                snappedEnds(follow(track, a, b))
            }
        }
        val r = done(run(engine, track))
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT, LegMode.TRAILS), r.legs.map { it.mode })
        val snapped = listOf(0, 9, 11, 20).map { RoutePoint(track[it].latitude + 0.0002, track[it].longitude) }
        assertEquals(snapped, r.points)
        // Chaque borne est le bout de la géométrie routée qui la touche ; la ligne droite part de là.
        assertEquals(straightLegGeometry(snapped[1], snapped[2]), r.legs[1].points)
        assertEquals(r.legs[0].points.last().latitude, r.legs[1].points.first().latitude, 0.0)
        assertEquals(r.legs[2].points.first().latitude, r.legs[1].points.last().latitude, 0.0)
        // Statistiques inchangées par le recalage : longueurs d'origine entre indices.
        assertEquals(10.0, r.summary.straightSharePercent, 1e-9)
        assertEquals(4, r.summary.anchorCount)
        assertEquals(listOf(0 to 20, 0 to 9, 11 to 20, 0 to 20, 0 to 9, 11 to 20), engine.calls)
        assertEquals(1, r.summary.chosenAttempt)
    }

    @Test
    fun aRecalcShorterThanHalfTheOriginIsAFailureWithoutZoom() {
        val track = line(21)
        val events = mutableListOf<Any>()
        // Deux bouts accrochés presque au même endroit : environ 222 m pour 2 224 m d'origine.
        val engine = ScriptedEngine(track) { a, b -> RoutingResult.Success(listOf(track[(a + b) / 2 - 1], track[(a + b) / 2 + 1])) }
        val r = done(run(engine, track, events = events))
        assertEquals(listOf(RevecLeg(LegMode.STRAIGHT, straightLegGeometry(r.points[0], r.points[1]))), r.legs)
        assertEquals("un appel par essai, aucun zoom", listOf(0 to 20, 0 to 20), engine.calls)
        assertTrue(events.filterIsInstance<RevecEvent.Refining>().all { it.done == 0 && it.max == 0 })
    }

    @Test
    fun aRecalcOfExactlyHalfTheOriginIsAccepted() {
        // Aller-retour inventé : 0 -> environ 44 m -> 0. Douglas-Peucker n'en garde que les deux bouts
        // (même endroit) ; le recalcul [aller] fait exactement la moitié de l'origine, écart nul.
        val track = listOf(p(0.0, 0.0), p(0.0, 0.0004), p(0.0, 0.0))
        val engine = ScriptedEngine(track) { _, _ -> RoutingResult.Success(listOf(track[0], track[1])) }
        val r = done(run(engine, track))
        assertEquals(listOf(LegMode.TRAILS), r.legs.map { it.mode })
        assertEquals(1, r.summary.attempts.size)
    }

    @Test
    fun twoConsecutiveStraightLegsMergeOnlyWhenTheTrackStaysUnderTheThreshold() {
        // Rampe culminant à ~40 m : à 25 m, deux tronçons droits ; la trace reste à moins de 60 m de
        // la corde, ils fusionnent.
        val ramp = (0..20).map { p(0.000036 * min(it, 20 - it), it * 0.001) }
        val r1 = done(run(ScriptedEngine(ramp) { _, _ -> RoutingResult.OtherError("x") }, ramp))
        assertEquals(listOf(1, 1), r1.summary.attempts.map { it.straightLegCount })
        assertEquals(listOf(2, 2), r1.summary.attempts.map { it.anchorCount })
        assertEquals(listOf(100.0, 100.0), r1.summary.attempts.map { it.straightSharePercent })

        // Coude : le sommet est à ~786 m de la corde, pas de fusion.
        val corner = corner()
        val r2 = done(run(ScriptedEngine(corner) { _, _ -> RoutingResult.OtherError("x") }, corner))
        assertEquals(listOf(LegMode.STRAIGHT, LegMode.STRAIGHT), r2.legs.map { it.mode })
        assertEquals(3, r2.summary.anchorCount)
    }

    @Test
    fun aZeroLengthStraightPieceIsRemovedOrMerged() {
        // Points 5 et 6 confondus : le morceau droit [5, 6] est de longueur d'origine nulle.
        val track = (0..10).map { p(0.0, minOf(it, if (it >= 6) it - 1 else it) * 0.001) }
        val projection = LocalProjection.centeredOn(track)
        val cumulative = cumulativeLengthsMeters(track)
        val shifted = p(0.0002, 0.005)
        val before = RevecPiece(0, 5, track.subList(0, 5) + shifted)
        val after = RevecPiece(6, 10, listOf(shifted) + track.subList(7, 11))
        val merged = mergeStraightPieces(listOf(before, RevecPiece(5, 6, null), after), track, cumulative, projection)
        assertEquals(listOf(0 to 5, 5 to 10), merged.map { it.start to it.end })
        assertTrue(merged.none { it.straight })
        assertEquals(RoutePoint(0.0002, 0.005), recalibratedPositions(merged, track).getValue(5))

        // Avec un voisin droit : fusionné avec lui.
        val withStraight = mergeStraightPieces(listOf(before, RevecPiece(5, 6, null), RevecPiece(6, 10, null)), track, cumulative, projection)
        assertEquals(listOf(0 to 5, 5 to 10), withStraight.map { it.start to it.end })
        assertEquals(listOf(false, true), withStraight.map { it.straight })
    }

    // --- Lot I : deux niveaux, une série ---

    /** [track] de [a] à [b], son point du milieu décalé vers le nord de [degrees] (0,000405 : environ 45 m). */
    private fun spiked(track: List<TrackPoint>, a: Int, b: Int, degrees: Double): RoutingResult {
        val rec = track.subList(a, b + 1).toMutableList()
        val m = (b - a) / 2
        rec[m] = p(rec[m].latitude + degrees, rec[m].longitude)
        return RoutingResult.Success(rec)
    }

    private fun result(r: RevecResult) = r as RevecResult.Done

    @Test
    fun aLegAcceptedAt60AndRefusedAt30GivesTwoVariantsWithBaseCallsMadeOnce() {
        val track = line(21)
        val events = mutableListOf<Any>()
        // Le recalcul s'écarte d'environ 45 m au milieu : accepté à 60 m, divergent à 30 m.
        val engine = ScriptedEngine(track) { a, b -> if (a == 0 && b == 20) spiked(track, a, b, 0.000405) else follow(track, a, b) }
        val r = result(run(engine, track, events = events))
        assertEquals(listOf(RevecLevel.CLOSE, RevecLevel.TRAILS), r.variants.map { it.level })
        assertEquals(RevecLevel.TRAILS, r.defaultLevel)
        assertEquals(RevecLevel.TRAILS, r.defaultVariant.level)
        assertTrue("écart d'identité ${r.identityGapMeters}", r.identityGapMeters in 40.0..50.0)

        val trails = r.variant(RevecLevel.TRAILS)!!
        assertEquals(listOf(LegMode.TRAILS), trails.legs.map { it.mode })
        assertEquals(1, trails.summary.attempts.size)
        assertEquals("le niveau 60 n'utilise que l'appel de base", 1, trails.summary.attempts[0].callCount)

        val close = r.variant(RevecLevel.CLOSE)!!
        assertEquals(listOf(LegMode.TRAILS, LegMode.STRAIGHT, LegMode.TRAILS), close.legs.map { it.mode })
        assertEquals(listOf(0, 9, 11, 20).map { RoutePoint(track[it].latitude, track[it].longitude) }, close.points)
        // Essai 2 pour le seul niveau 30 (une ligne droite à l'essai 1) ; même découpe, essai 1 gardé.
        assertEquals(listOf(1, 2), close.summary.attempts.map { it.attempt })
        assertEquals(1, close.summary.chosenAttempt)
        assertEquals(listOf(3, 3), close.summary.attempts.map { it.callCount })

        // Appels de base : un par essai, pas un par niveau ; le zoom du niveau 30 seulement.
        assertEquals(listOf(0 to 20, 0 to 9, 11 to 20, 0 to 20, 0 to 9, 11 to 20), engine.calls)
        assertEquals(2, engine.calls.count { it == 0 to 20 })
        assertEquals(6, r.callCount)
        assertEquals(6, trails.summary.callCount)
        assertEquals(6, close.summary.callCount)
        // Maximum de la phase 2 : 6 × (1 divergent à 30 m + 0 à 60 m).
        assertEquals(
            listOf(RevecEvent.Refining(1, 0, 6), RevecEvent.Refining(1, 1, 6), RevecEvent.Refining(1, 2, 6)),
            events.filterIsInstance<RevecEvent.Refining>().filter { it.attempt == 1 },
        )

        // Chaque variante donne un brouillon complet.
        for (v in r.variants) {
            val draft = v.toDraft()
            assertTrue(draft.isComplete)
            assertEquals(v.points, draft.points)
            assertEquals(v.legs.map { it.mode }, draft.legs.map { it.mode })
            assertNotNull(draft.toHikeTrack("x")?.anchors)
        }
    }

    @Test
    fun identicalTracesAtBothLevelsGiveASingleTrailsVariant() {
        // Tout est accepté aux deux seuils : même tracé, écart nul.
        val track = corner()
        val r = result(run(ScriptedEngine(track) { a, b -> follow(track, a, b) }, track))
        assertEquals(listOf(RevecLevel.TRAILS), r.variants.map { it.level })
        assertEquals(0.0, r.identityGapMeters, 1e-9)
        assertNull(r.variant(RevecLevel.CLOSE))
    }

    @Test
    fun differentAnchorsButTheSameTraceUnder15MetersGiveASingleVariant() {
        // Bosse large autour du point 20 (40, 80, 40 m) : à 60 m la partie droite est [19, 21], à 30 m
        // elle est [18, 22]. Les zooms suivent la trace, rectiligne : deux découpes différentes, mais
        // deux tracés confondus, donc une seule variante.
        val track = line(41)
        val engine = ScriptedEngine(track) { a, b ->
            if (a == 0 && b == 40) {
                RoutingResult.Success(
                    track.mapIndexed { i, q ->
                        when (i) {
                            19, 21 -> p(q.latitude + 0.00036, q.longitude)
                            20 -> p(q.latitude + 0.00072, q.longitude)
                            else -> q
                        }
                    },
                )
            } else {
                follow(track, a, b)
            }
        }
        val r = result(run(engine, track))
        assertTrue(engine.calls.containsAll(listOf(0 to 19, 21 to 40, 0 to 18, 22 to 40)))
        assertTrue("écart d'identité ${r.identityGapMeters}", r.identityGapMeters <= IDENTICAL_MAX_METERS)
        assertEquals(listOf(RevecLevel.TRAILS), r.variants.map { it.level })
        assertEquals(listOf(0, 19, 21, 40).map { RoutePoint(track[it].latitude, track[it].longitude) }, r.defaultVariant.points)
    }

    @Test
    fun theSelectionBetweenAttemptsIsMadeLevelByLevel() {
        // Rampe inventée culminant à ~40 m au point 10 : un tronçon à 50 m, deux à 25 m.
        val track = (0..20).map { p(0.000036 * min(it, 20 - it), it * 0.001) }
        // Essai 1 : échec. Essai 2 : chaque moitié s'écarte d'environ 45 m (acceptée à 60 m, divergente
        // à 30 m) ; les zooms du niveau 30 échouent.
        val engine = ScriptedEngine(track) { a, b ->
            when {
                a == 0 && b == 20 -> RoutingResult.OtherError("x")
                (a == 0 && b == 10) || (a == 10 && b == 20) -> spiked(track, a, b, 0.000405)
                else -> RoutingResult.OtherError("x")
            }
        }
        val r = result(run(engine, track))
        // L'essai 2 sert les deux niveaux ; ses appels de base sont faits une fois.
        assertEquals(listOf(0 to 20, 0 to 10, 10 to 20, 0 to 4, 6 to 10, 10 to 14, 16 to 20), engine.calls)
        assertEquals(7, r.callCount)

        val trails = r.variant(RevecLevel.TRAILS)!!
        assertEquals(listOf(100.0, 0.0), trails.summary.attempts.map { it.straightSharePercent })
        assertEquals("niveau 60 : l'essai 2, sans ligne droite", 2, trails.summary.chosenAttempt)
        assertEquals(listOf(LegMode.TRAILS, LegMode.TRAILS), trails.legs.map { it.mode })

        val close = r.variant(RevecLevel.CLOSE)!!
        assertEquals(listOf(100.0, 100.0), close.summary.attempts.map { it.straightSharePercent })
        assertEquals(listOf(2, 3), close.summary.attempts.map { it.anchorCount })
        assertEquals("niveau 30 : à part égale, le moins de points d'appui, l'essai 1", 1, close.summary.chosenAttempt)
        assertEquals(listOf(LegMode.STRAIGHT), close.legs.map { it.mode })
        assertEquals(listOf(1, 2), trails.summary.attempts.map { it.callCount })
        assertEquals(listOf(1, 6), close.summary.attempts.map { it.callCount })
    }

    @Test
    fun theTwoThresholdsAndTheIdentityLimit() {
        assertEquals(30.0, RevecLevel.CLOSE.thresholdMeters, 0.0)
        assertEquals(60.0, RevecLevel.TRAILS.thresholdMeters, 0.0)
        assertEquals(15.0, IDENTICAL_MAX_METERS, 0.0)
    }
}
