package com.bivouac.app.route

import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/**
 * RIC-23 : répartiteur à la main, mono-fil, pour les tests du brouillon. Rien ne s'exécute tant que
 * le test n'appelle pas [runAll] : l'ordre des événements (action, réponse du service, annulation)
 * est entièrement dans la main du test, sans horloge ni attente réelle.
 */
class ManualDispatcher : CoroutineDispatcher() {
    private val queue = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        queue.addLast(block)
    }

    fun runAll() {
        while (queue.isNotEmpty()) queue.removeFirst().run()
    }
}

/**
 * RIC-23 : faux service de routage. Chaque appel reste en suspens jusqu'à ce que le test y réponde
 * ([Call.succeed], [Call.fail]) : c'est le « délai contrôlé ». [Call.cancelled] dit si l'appelant a
 * abandonné l'appel pendant l'attente.
 */
class FakeRoutingEngine : RoutingEngine {

    /**
     * RIC-258 (lot R1b) : [variant], [maxRunningSeconds] (null : un tronçon retenu, 5 : un autre
     * itinéraire) et [markedLevel] sont ceux de l'appel.
     */
    class Call(
        val from: RoutePoint,
        val to: RoutePoint,
        val variant: RouteVariant = RouteVariant.CLASSIC,
        val maxRunningSeconds: Int? = null,
        val markedLevel: MarkedLevel = MarkedLevel.DEFAULT,
    ) {
        internal val reply = CompletableDeferred<RoutingResult>()
        var cancelled = false
            internal set

        /**
         * Géométrie : départ, un point intermédiaire, arrivée ; l'intermédiaire dépend de l'itinéraire
         * (deux itinéraires ont des tracés distincts, de plus de 10 m). [ways] : ce que disent les voies.
         */
        fun succeed(elevationFrom: Double = 1000.0, elevationTo: Double = 1100.0, ways: LegWays? = null) {
            reply.complete(RoutingResult.Success(geometry(from, to, elevationFrom, elevationTo, variant), ways))
        }

        /** Le tracé de l'itinéraire [shape] (par exemple celui du Classique : même tracé), avec [ways]. */
        fun succeedShaped(shape: RouteVariant, ways: LegWays? = null) {
            reply.complete(RoutingResult.Success(geometry(from, to, 1000.0, 1100.0, shape), ways))
        }

        /**
         * Lot H : géométrie accrochée ailleurs que les points demandés, comme BRouter : elle commence
         * en [start] et finit en [end].
         */
        fun succeedSnapped(start: RoutePoint, end: RoutePoint) {
            reply.complete(RoutingResult.Success(geometry(start, end, 1000.0, 1100.0)))
        }

        fun fail(result: RoutingResult) {
            reply.complete(result)
        }
    }

    val calls = mutableListOf<Call>()
    var bindCount = 0
    var unbindCount = 0

    override fun bind(): EngineAvailability {
        bindCount++
        return EngineAvailability.BOUND
    }

    override fun unbind() {
        unbindCount++
    }

    override suspend fun route(
        from: RoutePoint,
        to: RoutePoint,
        maxRunningSeconds: Int?,
        variant: RouteVariant,
        markedLevel: MarkedLevel,
    ): RoutingResult {
        val call = Call(from, to, variant, maxRunningSeconds, markedLevel)
        calls += call
        try {
            return call.reply.await()
        } catch (e: CancellationException) {
            call.cancelled = true
            throw e
        }
    }

    fun pending(): List<Call> = calls.filter { !it.reply.isCompleted && !it.cancelled }

    /** Les appels d'un tronçon retenu (sans borne de durée). */
    val retainedCalls: List<Call> get() = calls.filter { it.maxRunningSeconds == null }

    companion object {
        fun geometry(from: RoutePoint, to: RoutePoint, eFrom: Double, eTo: Double, variant: RouteVariant = RouteVariant.CLASSIC): List<TrackPoint> {
            val start = TrackPoint(from.latitude, from.longitude, eFrom, null)
            val end = TrackPoint(to.latitude, to.longitude, eTo, null)
            val mid = TrackPoint(
                (from.latitude + to.latitude) / 2 + 0.001,
                (from.longitude + to.longitude) / 2 + 0.0005 * variant.ordinal,
                (eFrom + eTo) / 2 + 50.0,
                null,
            )
            return listOf(start, mid, end)
        }
    }
}

/** Faux service qui répond aussitôt, sans suspendre : pour les tests de ViewModel. */
class ImmediateRoutingEngine : RoutingEngine {
    var calls = 0
    var unbindCount = 0

    override fun bind() = EngineAvailability.BOUND

    override fun unbind() {
        unbindCount++
    }

    override suspend fun route(
        from: RoutePoint,
        to: RoutePoint,
        maxRunningSeconds: Int?,
        variant: RouteVariant,
        markedLevel: MarkedLevel,
    ): RoutingResult {
        calls++
        return RoutingResult.Success(FakeRoutingEngine.geometry(from, to, 1000.0, 1100.0))
    }
}

/** Points génériques, sans rapport avec une rando réelle. */
object Pts {
    val A = RoutePoint(45.00, 6.00)
    val B = RoutePoint(45.01, 6.00)
    val C = RoutePoint(45.01, 6.01)
    val D = RoutePoint(45.00, 6.01)
    val E = RoutePoint(45.005, 6.005)
}

class ControllerHarness(straightLegs: StraightLegBuilder = StraightLegBuilder.WITHOUT_MODEL) {
    val dispatcher = ManualDispatcher()
    val engine = FakeRoutingEngine()
    val scope = CoroutineScope(SupervisorJob() + dispatcher)
    val controller = RouteDraftController(engine, scope, straightLegs)
    val draft: RouteDraft get() = controller.draft.value

    fun run() = dispatcher.runAll()

    /** Répond à tous les appels en suspens, puis laisse tout s'appliquer. */
    fun succeedAll() {
        run()
        engine.pending().forEach { it.succeed() }
        run()
    }
}

/** Des mesures de voies pour les tests : longueur, route et balisé en mètres, cote la plus haute. */
fun measures(length: Double, road: Double = 0.0, marked: Double = 0.0, sac: Int = 0) =
    LegMeasures(length, trailMeters = length - road, trackMeters = 0.0, roadMeters = road, markedMeters = marked, maxSac = sac)

fun ways(length: Double, road: Double = 0.0, marked: Double = 0.0, sac: Int = 0, difficult: List<DifficultPassage> = emptyList()) =
    LegWays(measures(length, road, marked, sac), difficult)
