package com.bivouac.app.route

import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.gpximport.planificationTotalStats
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** RIC-23 : comment un tronçon relie ses deux points. */
enum class LegMode { TRAILS, STRAIGHT }

/** RIC-23 : où en est le calcul d'un tronçon. */
sealed interface LegState {
    data object Computing : LegState

    /** Géométrie rendue par le service, extrémités comprises. */
    data class Computed(val points: List<TrackPoint>) : LegState

    /** Refus du service ; jamais [RoutingResult.Success]. */
    data class Failed(val result: RoutingResult) : LegState
}

/**
 * RIC-23 : un tronçon entre deux points consécutifs du brouillon.
 *
 * [id] est l'identité du tronçon et le cœur de l'anti-obsolescence (voir [RouteDraftController]) :
 * attribué une seule fois, jamais réutilisé, et pour un même [id] les deux extrémités et le [mode]
 * ne changent jamais. Toute action qui touche l'un des trois crée un tronçon neuf, d'[id] neuf.
 */
data class RouteLeg(val id: Long, val mode: LegMode, val state: LegState)

/**
 * RIC-23 : le brouillon d'un parcours, immuable. Le tronçon `i` relie `points[i]` à
 * `points[i + 1]`.
 */
data class RouteDraft(val points: List<RoutePoint>, val legs: List<RouteLeg>) {

    init {
        require(legs.size == maxOf(0, points.size - 1)) { "${legs.size} legs for ${points.size} points" }
    }

    /** Boucle fermée : au moins trois points et le dernier exactement sur le départ. */
    val isLoop: Boolean get() = points.size >= 3 && points.first() == points.last()

    /** « Fermer la boucle » est permis quand le point qui la ferme serait le 3e ou au-delà. */
    val canCloseLoop: Boolean get() = points.size >= 2 && !isLoop

    val isComputing: Boolean get() = legs.any { it.state is LegState.Computing }

    /** Tous les tronçons calculés, et au moins un : condition de l'assemblage et du total. */
    val isComplete: Boolean get() = legs.isNotEmpty() && legs.all { it.state is LegState.Computed }

    /**
     * Points des tronçons mis bout à bout ; le premier point d'un tronçon est omis quand il est à
     * la même position (latitude et longitude identiques) que le dernier du tronçon précédent.
     * Null tant qu'un tronçon est en calcul ou en échec.
     */
    fun assembledPoints(): List<TrackPoint>? {
        if (!isComplete) return null
        val out = ArrayList<TrackPoint>()
        for (leg in legs) {
            val pts = (leg.state as LegState.Computed).points
            val skipFirst = out.isNotEmpty() && pts.isNotEmpty() && samePosition(out.last(), pts.first())
            out.addAll(if (skipFirst) pts.subList(1, pts.size) else pts)
        }
        return out
    }

    /** La trace finale, remise à la Planification ; null si l'assemblage est refusé. */
    fun toHikeTrack(name: String): HikeTrack? = assembledPoints()?.let { HikeTrack(name = name, points = it) }

    /**
     * Distance, D+ et D- du parcours entier, par le calcul de la Planification sur les points
     * assemblés : le bandeau affiche ce que la trace montrera une fois enregistrée. Null tant que
     * l'assemblage est refusé.
     */
    fun totalStats(calibration: SpeedCalibration): TrackStats? =
        assembledPoints()?.let { planificationTotalStats(it, emptyList(), calibration) }

    /** Même calcul sur les seuls points du tronçon [legIndex] ; null s'il n'est pas calculé. */
    fun legStats(legIndex: Int, calibration: SpeedCalibration): TrackStats? {
        val state = legs.getOrNull(legIndex)?.state as? LegState.Computed ?: return null
        return planificationTotalStats(state.points, emptyList(), calibration)
    }

    /**
     * Altitude du point [index], lue sur l'extrémité d'un tronçon calculé qui le touche (celui qui
     * y arrive, sinon celui qui en part) ; null si aucun ne l'est ou s'il n'y a pas d'altitude.
     */
    fun pointElevation(index: Int): Double? {
        (legs.getOrNull(index - 1)?.state as? LegState.Computed)?.points?.lastOrNull()?.elevationMeters?.let { return it }
        return (legs.getOrNull(index)?.state as? LegState.Computed)?.points?.firstOrNull()?.elevationMeters
    }

    /** L'état minimal : points et modes, sans géométrie. */
    fun skeleton(): RouteSkeleton = RouteSkeleton(points, legs.map { it.mode })

    companion object {
        val EMPTY = RouteDraft(emptyList(), emptyList())

        private fun samePosition(a: TrackPoint, b: TrackPoint) = a.latitude == b.latitude && a.longitude == b.longitude
    }
}

/**
 * RIC-23 : ce qui doit survivre à la mort du processus (l'utilisateur part dans BRouter télécharger
 * un carré, Android peut tuer Bivouac) : les points et le mode de chaque tronçon. La géométrie se
 * recalcule au retour.
 *
 * Encodage binaire versionné : 1 octet de version, 4 octets de nombre de points, 16 octets par
 * point (latitude puis longitude en double, sans perte : une boucle fermée le reste après
 * restauration), 1 octet par tronçon. Dix points : 174 octets.
 */
data class RouteSkeleton(val points: List<RoutePoint>, val modes: List<LegMode>) {

    init {
        require(modes.size == maxOf(0, points.size - 1)) { "${modes.size} modes for ${points.size} points" }
    }

    fun encode(): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeByte(VERSION)
            out.writeInt(points.size)
            for (p in points) {
                out.writeDouble(p.latitude)
                out.writeDouble(p.longitude)
            }
            for (m in modes) out.writeByte(m.ordinal)
        }
        return bytes.toByteArray()
    }

    companion object {
        private const val VERSION = 1
        private val MODES = LegMode.entries

        /** Null si [bytes] n'est pas un squelette lisible de cette version. */
        fun decode(bytes: ByteArray): RouteSkeleton? = try {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                if (input.readUnsignedByte() != VERSION) return null
                val n = input.readInt()
                if (n < 0 || bytes.size != 5 + 16 * n + maxOf(0, n - 1)) return null
                val points = List(n) { RoutePoint(input.readDouble(), input.readDouble()) }
                val modes = List(maxOf(0, n - 1)) { MODES.getOrNull(input.readUnsignedByte()) ?: return null }
                RouteSkeleton(points, modes)
            }
        } catch (e: IOException) {
            null
        }
    }
}
