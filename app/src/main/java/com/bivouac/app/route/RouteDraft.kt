package com.bivouac.app.route

import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.gpximport.planificationTotalStats
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** RIC-23 : comment un tronçon relie ses deux points. */
enum class LegMode { TRAILS, STRAIGHT }

internal fun LegMode.toAnchorNext(): AnchorNext = when (this) {
    LegMode.TRAILS -> AnchorNext.TRAIL
    LegMode.STRAIGHT -> AnchorNext.STRAIGHT
}

internal fun AnchorNext.toLegMode(): LegMode = when (this) {
    AnchorNext.TRAIL -> LegMode.TRAILS
    AnchorNext.STRAIGHT -> LegMode.STRAIGHT
}

/** RIC-23 : où en est le calcul d'un tronçon. */
sealed interface LegState {
    data object Computing : LegState

    /**
     * Géométrie rendue par le service, extrémités comprises.
     *
     * RIC-258 (lot R1a) : [variant] est l'itinéraire dont elle est le calcul ([RouteVariant.CLASSIC]
     * tant que rien d'autre n'est demandé, et pour un tronçon droit, où il ne veut rien dire) ;
     * [measures] ce que disent les voies du service (null : rien, tronçon droit, réponse sans
     * `messages`, ou tronçon relu d'un fichier, qui ne les garde pas) ; [difficult] ses passages de
     * cote 4 ou plus, indices dans [points].
     */
    data class Computed(
        val points: List<TrackPoint>,
        val variant: RouteVariant = RouteVariant.CLASSIC,
        val measures: LegMeasures? = null,
        val difficult: List<DifficultPassage> = emptyList(),
    ) : LegState

    /** Refus du service ; jamais [RoutingResult.Success]. */
    data class Failed(val result: RoutingResult) : LegState
}

/**
 * RIC-258 (lot R1b) : un autre itinéraire d'un tronçon par les sentiers (un de ceux que le tronçon
 * ne retient pas). « Pas demandé » n'est pas un état : l'itinéraire est alors absent de
 * [RouteLeg.others].
 */
sealed interface OtherRoute {
    /** Demandé : en file d'attente ou en cours de calcul. */
    data object Computing : OtherRoute

    /** Refus, délai dépassé ou réponse vide : jamais de message, jamais de relance automatique. */
    data object Unavailable : OtherRoute

    /** Calculé : de quoi le retenir sans rappeler le service ([measures] null : réponse sans voies). */
    data class Ready(
        val points: List<TrackPoint>,
        val measures: LegMeasures?,
        val difficult: List<DifficultPassage>,
    ) : OtherRoute
}

/**
 * RIC-23 : un tronçon entre deux points consécutifs du brouillon.
 *
 * [id] est l'identité du tronçon et le cœur de l'anti-obsolescence (voir [RouteDraftController]) :
 * attribué une seule fois, jamais réutilisé, et pour un même [id] les deux extrémités et le [mode]
 * ne changent jamais. Toute action qui touche l'un des trois crée un tronçon neuf, d'[id] neuf.
 * Seule exception, lot R1b : retenir un autre itinéraire change la géométrie d'un tronçon DÉJÀ
 * calculé (jamais celle d'un tronçon en calcul, seule à recevoir un résultat) : aucune écriture
 * d'un résultat en vol n'en est faussée, car un résultat porte son itinéraire.
 *
 * RIC-258 (lot R1b) : [wanted] est l'itinéraire demandé au service tant que le tronçon n'est pas
 * calculé ([variant] donne celui du tronçon, quel que soit son état) ; [others] ses autres
 * itinéraires, jamais le retenu ; [computesOthers] : les autres itinéraires se calculent d'eux-mêmes
 * dès que le retenu est rendu (tronçon créé par une action, pas relu ni restauré).
 */
data class RouteLeg(
    val id: Long,
    val mode: LegMode,
    val state: LegState,
    val wanted: RouteVariant = RouteVariant.CLASSIC,
    val others: Map<RouteVariant, OtherRoute> = emptyMap(),
    val computesOthers: Boolean = false,
) {
    /** L'itinéraire du tronçon : celui de son tracé s'il est calculé, celui demandé sinon ; Classique pour un tronçon droit. */
    val variant: RouteVariant
        get() = when {
            mode != LegMode.TRAILS -> RouteVariant.CLASSIC
            else -> (state as? LegState.Computed)?.variant ?: wanted
        }
}

/**
 * RIC-23 : le brouillon d'un parcours, immuable. Le tronçon `i` relie `points[i]` à
 * `points[i + 1]`.
 */
data class RouteDraft(
    val points: List<RoutePoint>,
    val legs: List<RouteLeg>,
    /** RIC-258 (lot R1b) : l'itinéraire du prochain tronçon ; Classique au départ, puis celui du dernier itinéraire retenu. */
    val currentVariant: RouteVariant = RouteVariant.CLASSIC,
    /** RIC-258 (lot R1b) : les tronçons par les sentiers créés par la dernière action (identifiants) ; vide après load et restore. */
    val proposedLegIds: Set<Long> = emptySet(),
) {

    init {
        require(legs.size == maxOf(0, points.size - 1)) { "${legs.size} legs for ${points.size} points" }
    }

    /** Boucle fermée : au moins trois points et le dernier exactement sur le départ. */
    val isLoop: Boolean get() = points.size >= 3 && points.first() == points.last()

    /** « Fermer la boucle » est permis quand le point qui la ferme serait le 3e ou au-delà. */
    val canCloseLoop: Boolean get() = points.size >= 2 && !isLoop

    /** Lot R1b : les indices des tronçons proposés ([proposedLegIds]). */
    val proposedLegIndices: List<Int> get() = legs.indices.filter { legs[it].id in proposedLegIds }

    val isComputing: Boolean get() = legs.any { it.state is LegState.Computing }

    /**
     * RIC-23, lot N : ce que le cadrage de la carte doit faire entrer, les points posés puis les points
     * de chaque tronçon calculé (un tronçon qui suit un sentier sort de la boîte des points posés). Un
     * tronçon en calcul ou en échec est tracé en ligne droite entre deux points posés : déjà couvert.
     */
    fun fitPoints(): List<RoutePoint> {
        val computed = legs.flatMap { leg ->
            (leg.state as? LegState.Computed)?.points.orEmpty().map { RoutePoint(it.latitude, it.longitude) }
        }
        return points + computed
    }

    /** Tous les tronçons calculés, et au moins un : condition de l'assemblage et du total. */
    val isComplete: Boolean get() = legs.isNotEmpty() && legs.all { it.state is LegState.Computed }

    /**
     * Points des tronçons mis bout à bout ; le premier point d'un tronçon est omis quand il est à
     * la même position (latitude et longitude identiques) que le dernier du tronçon précédent.
     * Null tant qu'un tronçon est en calcul ou en échec.
     */
    fun assembledPoints(): List<TrackPoint>? = assemble()?.points

    /**
     * RIC-23 (lot R3) : les points assemblés ET les passages difficiles des tronçons, en indices de CES points,
     * tirés d'un seul assemblage : ce que le profil dessine et ce qu'il marque ne peuvent venir de deux
     * assemblages différents. Null tant qu'un tronçon est en calcul ou en échec.
     */
    fun assembledProfile(): AssembledProfile? = assemble()?.let { AssembledProfile(it.points, assembledDifficult(it)) }

    /**
     * La trace finale, remise à la Planification ; null si l'assemblage est refusé.
     *
     * RIC-23 (lot C) : elle porte ses points d'appui, un par point du brouillon : sa position
     * (recalée sur le point d'accroche quand un tronçon routé la touche, posée sinon : lot H), mode du tronçon qui suit, et indice dans les points assemblés. Le premier est sur l'indice 0 ;
     * le point `i` suivant est sur le DERNIER point du tronçon qui y arrive, que la jonction ait été
     * fusionnée (c'est alors aussi le premier du tronçon suivant) ou non (le tronçon suivant
     * commence juste après). Voir [fromHikeTrack] pour le retour. Si ces indices ne respectent pas
     * les invariants (tronçon d'un seul point, par exemple), la trace est ordinaire, sans point
     * d'appui ([HikeTrack]).
     */
    fun toHikeTrack(name: String): HikeTrack? {
        val assembly = assemble() ?: return null
        val anchors = points.mapIndexed { i, p ->
            RouteAnchor(
                pointIndex = if (i == 0) 0 else assembly.legEnds[i - 1],
                latitude = p.latitude,
                longitude = p.longitude,
                next = legs.getOrNull(i)?.mode?.toAnchorNext(),
                variant = legVariant(i),
            )
        }
        val difficult = assembledDifficult(assembly)
        // Lot F2 : le marqueur « altitudes Copernicus » se pose ici, l'unique endroit où le brouillon
        // devient une trace (création, modification, enregistrement en banque) : au moins un tronçon
        // droit dont l'altitude vient du modèle de terrain.
        val modelElevation = legs.indices.any { straightLegElevation(it) == StraightLegElevation.MODEL }
        return HikeTrack(
            name = name,
            points = assembly.points,
            anchors = anchors,
            elevationEstimated = modelElevation,
            difficultPassages = difficult,
        )
    }

    /** Lot R1a : les passages difficiles de chaque tronçon, décalés à leur place dans les points assemblés. */
    private fun assembledDifficult(assembly: Assembly): List<DifficultPassage> = legs.flatMapIndexed { k, leg ->
        val state = leg.state as LegState.Computed
        state.difficult.filter { it.isValidFor(state.points.size) }.map { it.shifted(assembly.legStarts[k]) }
    }

    /**
     * Les points assemblés et, pour chaque tronçon, l'indice de son dernier point parmi eux ; lot R1a :
     * [legStarts] est l'indice, parmi les points assemblés, de son premier point (le dernier du tronçon
     * précédent quand la jonction a été fusionnée, ou un indice qui précède le premier point ajouté).
     */
    private class Assembly(val points: List<TrackPoint>, val legEnds: List<Int>, val legStarts: List<Int>)

    /** Lot R1a : l'itinéraire du tronçon [i], qui n'a de sens que pour un tronçon calculé par les sentiers. */
    private fun legVariant(i: Int): RouteVariant {
        val leg = legs.getOrNull(i) ?: return RouteVariant.CLASSIC
        if (leg.mode != LegMode.TRAILS) return RouteVariant.CLASSIC
        return (leg.state as? LegState.Computed)?.variant ?: RouteVariant.CLASSIC
    }

    private fun assemble(): Assembly? {
        if (!isComplete) return null
        val out = ArrayList<TrackPoint>()
        val legEnds = ArrayList<Int>(legs.size)
        val legStarts = ArrayList<Int>(legs.size)
        for (leg in legs) {
            val pts = (leg.state as LegState.Computed).points
            val skipFirst = out.isNotEmpty() && pts.isNotEmpty() && samePosition(out.last(), pts.first())
            // Le point `k` du tronçon est, une fois assemblé, à l'indice legStart + k : le premier
            // s'il est fusionné est celui qui finit le tronçon précédent.
            legStarts.add(if (skipFirst) out.lastIndex else out.size)
            out.addAll(if (skipFirst) pts.subList(1, pts.size) else pts)
            legEnds.add(out.lastIndex)
        }
        return Assembly(out, legEnds, legStarts)
    }

    /**
     * Distance, D+ et D- du parcours entier, par le calcul de la Planification sur les points
     * assemblés : le bandeau affiche ce que la trace montrera une fois enregistrée. Null tant que
     * l'assemblage est refusé.
     */
    fun totalStats(calibration: SpeedCalibration): TrackStats? =
        assembledPoints()?.let { planificationTotalStats(it, calibration) }

    /** Même calcul sur les seuls points du tronçon [legIndex] ; null s'il n'est pas calculé. */
    fun legStats(legIndex: Int, calibration: SpeedCalibration): TrackStats? {
        val state = legs.getOrNull(legIndex)?.state as? LegState.Computed ?: return null
        return planificationTotalStats(state.points, calibration)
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
    fun skeleton(): RouteSkeleton = RouteSkeleton(points, legs.map { it.mode }, legs.map { it.variant }, currentVariant)

    companion object {
        val EMPTY = RouteDraft(emptyList(), emptyList())

        /**
         * RIC-23 (lot C) : le brouillon d'un parcours enregistré, à rééditer ; null si [track] ne
         * porte pas de points d'appui. Chaque tronçon reçoit sa géométrie existante (état calculé,
         * aucun appel au service) : de son point d'appui de départ à celui d'arrivée, les deux
         * inclus. Le point de jonction appartient donc aux deux tronçons, et l'assemblage le
         * fusionne : réassembler redonne exactement [HikeTrack.points], quelle que soit la façon dont
         * la jonction avait été assemblée à la création (voir [toHikeTrack]). Les ids des tronçons
         * sont provisoires (1, 2, ...) : [RouteDraftController.load] les renumérote.
         */
        fun fromHikeTrack(track: HikeTrack): RouteDraft? {
            val anchors = track.anchors ?: return null
            val points = anchors.map { RoutePoint(it.latitude, it.longitude) }
            val legs = anchors.zipWithNext().mapIndexed { i, (from, to) ->
                val mode = from.next?.toLegMode() ?: return null
                val trails = mode == LegMode.TRAILS
                // Lot R1a : l'itinéraire du tronçon est celui de son point d'appui de départ ; un passage
                // difficile appartient au tronçon dont les points d'appui l'encadrent (celui qui n'est
                // encadré par aucun, à cheval sur un point d'appui, n'est rendu à aucun).
                val difficult = if (!trails) {
                    emptyList()
                } else {
                    track.difficultPassages
                        .filter { it.startIndex >= from.pointIndex && it.endIndex <= to.pointIndex }
                        .map { it.shifted(-from.pointIndex) }
                }
                val state = LegState.Computed(
                    points = track.points.subList(from.pointIndex, to.pointIndex + 1).toList(),
                    variant = if (trails) from.variant else RouteVariant.CLASSIC,
                    difficult = difficult,
                )
                RouteLeg(i + 1L, mode, state)
            }
            return RouteDraft(points, legs)
        }

        private fun samePosition(a: TrackPoint, b: TrackPoint) = a.latitude == b.latitude && a.longitude == b.longitude
    }
}

/**
 * RIC-23 : ce qui doit survivre à la mort du processus (l'utilisateur part dans BRouter télécharger
 * un carré, Android peut tuer Bivouac) : les points et le mode de chaque tronçon. La géométrie se
 * recalcule au retour.
 *
 * RIC-258 (lot R1b, version 2) : [variants] l'itinéraire de chaque tronçon (Classique pour un
 * tronçon droit) et [currentVariant] le mode en cours du brouillon.
 *
 * Encodage binaire versionné : 1 octet de version, 4 octets de nombre de points, 16 octets par
 * point (latitude puis longitude en double, sans perte : une boucle fermée le reste après
 * restauration), 1 octet de mode par tronçon, puis (version 2) 1 octet d'itinéraire par tronçon et 1
 * octet de mode en cours. Dix points : 184 octets. La version 1 (sans les deux derniers) se relit,
 * tout en Classique.
 */
data class RouteSkeleton(
    val points: List<RoutePoint>,
    val modes: List<LegMode>,
    val variants: List<RouteVariant> = modes.map { RouteVariant.CLASSIC },
    val currentVariant: RouteVariant = RouteVariant.CLASSIC,
) {

    init {
        require(modes.size == maxOf(0, points.size - 1)) { "${modes.size} modes for ${points.size} points" }
        require(variants.size == modes.size) { "${variants.size} variants for ${modes.size} modes" }
    }

    /**
     * Même parcours : mêmes points, mêmes modes, mêmes itinéraires. Le mode en cours n'en fait pas
     * partie (il suit les gestes de l'utilisateur sans changer le parcours) : c'est la comparaison
     * des modes modification et « Rendre modifiable ».
     */
    fun sameRoute(other: RouteSkeleton): Boolean =
        points == other.points && modes == other.modes && variants == other.variants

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
            for (v in variants) out.writeByte(v.ordinal)
            out.writeByte(currentVariant.ordinal)
        }
        return bytes.toByteArray()
    }

    companion object {
        private const val VERSION = 2
        private const val VERSION_1 = 1
        private val MODES = LegMode.entries
        private val VARIANTS = RouteVariant.entries

        /** Null si [bytes] n'est pas un squelette lisible (version 1 ou 2). */
        fun decode(bytes: ByteArray): RouteSkeleton? = try {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                val version = input.readUnsignedByte()
                if (version != VERSION && version != VERSION_1) return null
                val n = input.readInt()
                if (n < 0) return null
                val legCount = maxOf(0, n - 1)
                val expected = 5 + 16 * n.toLong() + legCount + if (version == VERSION) legCount + 1 else 0
                if (bytes.size.toLong() != expected) return null
                val points = List(n) { RoutePoint(input.readDouble(), input.readDouble()) }
                val modes = List(legCount) { MODES.getOrNull(input.readUnsignedByte()) ?: return null }
                if (version == VERSION_1) return RouteSkeleton(points, modes)
                val variants = List(legCount) { VARIANTS.getOrNull(input.readUnsignedByte()) ?: return null }
                val current = VARIANTS.getOrNull(input.readUnsignedByte()) ?: return null
                RouteSkeleton(points, modes, variants, current)
            }
        } catch (e: IOException) {
            null
        }
    }
}

/**
 * RIC-23 (lot R3) : les [points] assemblés d'un brouillon complet et ses passages difficiles
 * ([DifficultPassage.validated] sur ces points : triés, valides, un par point de début), en indices de [points].
 */
class AssembledProfile(val points: List<TrackPoint>, difficult: List<DifficultPassage>) {
    val difficultPassages: List<DifficultPassage> = DifficultPassage.validated(difficult, points.size)
}
