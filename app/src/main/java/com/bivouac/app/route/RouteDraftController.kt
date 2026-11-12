package com.bivouac.app.route

import com.bivouac.app.data.gpx.GeoMath
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * RIC-23 : construit le brouillon d'un parcours, action par action, et fait calculer ses tronçons :
 * par [engine] (BRouter) sur les sentiers, par [straightLegs] en ligne droite (lot F1).
 *
 * **Confinement** : toutes les méthodes s'appellent depuis un seul fil, celui de [scope] (le fil
 * principal, via viewModelScope). L'état n'est lu et écrit que là ; c'est ce qui rend atomiques le
 * contrôle et l'écriture d'un résultat ci-dessous.
 *
 * **Anti-obsolescence** : chaque tronçon porte un [RouteLeg.id] unique, jamais réutilisé, et ses
 * extrémités comme son mode sont fixés pour la vie de cet id (toute action qui les change crée un
 * tronçon d'id neuf). Un calcul est lancé POUR un id, et son résultat n'est écrit que si l'état
 * courant contient encore un tronçon de cet id, en calcul ; sinon il est jeté. Un résultat écrit
 * est donc toujours la géométrie exacte des deux points et du mode affichés. Deux protections
 * indépendantes :
 * 1. après chaque action, les calculs des tronçons qui ne sont plus dans l'état sont annulés
 *    ([syncJobs]) ; une coroutine annulée ne reprend jamais après son point de suspension, même si
 *    l'appel au service, lui, va au bout ;
 * 2. même si un résultat arrivait quand même, le contrôle par id dans [applyResult] le rejette.
 *
 * **Recalage** (lot H) : un tronçon routé rendu déplace ses deux points d'appui sur ses points
 * d'accroche (le premier et le dernier point de sa géométrie), seule exception à la règle ci-dessus,
 * et sans danger : la géométrie écrite reste celle de ce tronçon, et un tronçon routé voisin rend la
 * même accroche pour la même coordonnée. Les tronçons droits qui touchent un point recalé, eux,
 * repartent sous un id neuf. La position posée sert à l'appel ; la position recalée est celle qui
 * reste (affichage, squelette sauvegardé, points d'appui de la trace).
 *
 * **Annulation** : une pile d'états complets (géométrie comprise, partagée entre états, donc peu
 * coûteuse), sans limite. Annuler restaure l'état d'avant la dernière action ; seuls les tronçons
 * qui y étaient encore en calcul sont relancés.
 */
class RouteDraftController(
    private val engine: RoutingEngine,
    private val scope: CoroutineScope,
    private val straightLegs: StraightLegBuilder = StraightLegBuilder.WITHOUT_MODEL,
) {
    private val _draft = MutableStateFlow(RouteDraft.EMPTY)
    val draft: StateFlow<RouteDraft> = _draft.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val history = ArrayList<RouteDraft>()
    private val jobs = HashMap<Long, Job>()
    private var nextLegId = 1L

    // --- Actions (chacune annulable ; false = refusée, rien n'a changé, rien n'est empilé) ---

    /**
     * Pose un point à la fin ; à partir du 2e, un tronçon par les sentiers le relie au précédent.
     * Refusé quand la boucle est fermée (Q46) : pour prolonger, on annule la fermeture.
     */
    fun addPoint(point: RoutePoint): Boolean {
        val d = _draft.value
        if (d.isLoop) return false
        commit(
            if (d.points.isEmpty()) {
                RouteDraft(listOf(point), emptyList())
            } else {
                RouteDraft(d.points + point, d.legs + newLeg(LegMode.TRAILS))
            },
        )
        return true
    }

    /**
     * Insère [point] dans le tronçon [legIndex], qui devient deux tronçons recalculés.
     * Les deux moitiés gardent le mode du tronçon coupé (Q44, décision de Seb du 07/11 : un point inséré dans un tronçon droit donne deux tronçons droits).
     */
    fun insertPoint(legIndex: Int, point: RoutePoint): Boolean {
        val d = _draft.value
        val leg = d.legs.getOrNull(legIndex) ?: return false
        val points = d.points.toMutableList().apply { add(legIndex + 1, point) }
        val legs = d.legs.toMutableList().apply {
            set(legIndex, newLeg(leg.mode))
            add(legIndex + 1, newLeg(leg.mode))
        }
        commit(RouteDraft(points, legs))
        return true
    }

    /**
     * Déplace le point [index] ; ses tronçons voisins (un ou deux) sont recalculés, mode gardé.
     * Boucle fermée (Q45) : le départ et l'arrivée ne font qu'un seul point pour l'utilisateur,
     * déplacer l'un déplace les deux, le premier et le dernier tronçon sont recalculés, la boucle
     * reste fermée, et l'action s'annule en une fois.
     */
    fun movePoint(index: Int, point: RoutePoint): Boolean {
        val d = _draft.value
        if (index !in d.points.indices || d.points[index] == point) return false
        val last = d.points.lastIndex
        val moved = d.isLoop && (index == 0 || index == last)
        val points = d.points.toMutableList().apply {
            set(index, point)
            if (moved) {
                set(0, point)
                set(last, point)
            }
        }
        val legs = d.legs.toMutableList()
        val touched = if (moved) listOf(0, last) else listOf(index)
        for (p in touched) {
            if (p - 1 >= 0) legs[p - 1] = newLeg(legs[p - 1].mode)
            if (p < legs.size) legs[p] = newLeg(legs[p].mode)
        }
        commit(RouteDraft(points, legs))
        return true
    }

    /**
     * Supprime le point [index]. Point intérieur : ses deux tronçons voisins deviennent un seul,
     * recalculé, par les sentiers. Extrémité : son tronçon disparaît avec lui.
     * Boucle fermée (Q45) : supprimer le départ ou l'arrivée, qui ne font qu'un pour l'utilisateur,
     * retire le point de fermeture (le dernier) avec son tronçon ; la boucle est rouverte.
     */
    fun deletePoint(rawIndex: Int): Boolean {
        val d = _draft.value
        if (rawIndex !in d.points.indices) return false
        val index = if (d.isLoop && rawIndex == 0) d.points.lastIndex else rawIndex
        val points = d.points.toMutableList().apply { removeAt(index) }
        val legs = when {
            d.legs.isEmpty() -> emptyList()
            index == 0 -> d.legs.drop(1)
            index == d.points.lastIndex -> d.legs.dropLast(1)
            else -> d.legs.subList(0, index - 1) + newLeg(LegMode.TRAILS) + d.legs.subList(index + 1, d.legs.size)
        }
        commit(RouteDraft(points, legs))
        return true
    }

    /** Ligne droite ([LegMode.STRAIGHT]) ou sentiers ([LegMode.TRAILS]) sur le tronçon [legIndex]. */
    fun setLegMode(legIndex: Int, mode: LegMode): Boolean {
        val d = _draft.value
        val leg = d.legs.getOrNull(legIndex) ?: return false
        if (leg.mode == mode) return false
        commit(RouteDraft(d.points, d.legs.toMutableList().apply { set(legIndex, newLeg(mode)) }))
        return true
    }

    /**
     * Ferme la boucle : pose un dernier point exactement sur le départ. Permis quand ce point est
     * le 3e ou au-delà ([RouteDraft.canCloseLoop]). Décider qu'un appui « tombe sur le départ »
     * appartient à l'écran (seuil en pixels).
     */
    fun closeLoop(): Boolean {
        val d = _draft.value
        if (!d.canCloseLoop) return false
        return addPoint(d.points.first())
    }

    /** Défait la dernière action, quelle qu'elle soit. */
    fun undo(): Boolean {
        if (history.isEmpty()) return false
        _draft.value = history.removeAt(history.lastIndex)
        _canUndo.value = history.isNotEmpty()
        syncJobs()
        return true
    }

    // --- Hors pile d'annulation ---

    /**
     * Relance les tronçons en échec (au retour de BRouter, profils extraits ou carré téléchargé).
     * Pas une action : rien n'est empilé. Même id : extrémités et mode n'ont pas changé.
     */
    fun retryFailedLegs(): Boolean {
        val d = _draft.value
        if (d.legs.none { it.state is LegState.Failed }) return false
        _draft.value = d.copy(legs = d.legs.map { if (it.state is LegState.Failed) it.copy(state = LegState.Computing) else it })
        syncJobs()
        return true
    }

    /**
     * Remplace tout par [skeleton] (restauration après la mort du processus) : tronçons neufs, tous
     * en calcul, pile d'annulation vide.
     */
    fun restore(skeleton: RouteSkeleton) {
        history.clear()
        _canUndo.value = false
        _draft.value = RouteDraft(skeleton.points, skeleton.modes.map { newLeg(it) })
        syncJobs()
    }

    /**
     * RIC-23 (lot C) : remplace tout par [draft], le brouillon d'un parcours enregistré
     * ([RouteDraft.fromHikeTrack]) : tronçons gardés calculés sous des ids neufs, pile d'annulation
     * vide, aucun calcul lancé (ceux en vol sont annulés). Refusé (false, rien ne change) si un
     * tronçon de [draft] n'est pas calculé.
     */
    fun load(draft: RouteDraft): Boolean {
        if (!draft.isComplete) return false
        history.clear()
        _canUndo.value = false
        _draft.value = RouteDraft(draft.points, draft.legs.map { RouteLeg(nextLegId++, it.mode, it.state) })
        syncJobs()
        return true
    }

    // --- Mécanique ---

    private fun newLeg(mode: LegMode) = RouteLeg(nextLegId++, mode, LegState.Computing)

    private fun commit(next: RouteDraft) {
        history.add(_draft.value)
        _canUndo.value = true
        _draft.value = next
        syncJobs()
    }

    /**
     * Aligne les calculs en vol sur l'état courant : annule ceux dont le tronçon n'est plus là (ou
     * plus en calcul), lance ceux des tronçons en calcul qui n'en ont pas. Les tâches sont toutes
     * enregistrées AVANT d'être démarrées : avec un répartiteur immédiat (Main.immediate), un
     * résultat rendu sans suspension s'appliquerait sinon pendant cette boucle, avant que sa tâche
     * ne soit connue.
     */
    private fun syncJobs() {
        val d = _draft.value
        val wanted = LinkedHashMap<Long, Int>() // ordre du parcours : les calculs partent dans cet ordre
        d.legs.forEachIndexed { i, leg -> if (leg.state is LegState.Computing) wanted[leg.id] = i }
        val stale = jobs.keys.filter { it !in wanted }
        for (id in stale) jobs.remove(id)?.cancel()
        val toStart = ArrayList<Job>()
        for ((id, i) in wanted) {
            if (id in jobs) continue
            val from = d.points[i]
            val to = d.points[i + 1]
            val straight = d.legs[i].mode == LegMode.STRAIGHT
            val job = scope.launch(start = CoroutineStart.LAZY) {
                val result = try {
                    // Lot F1 : un tronçon droit n'appelle pas BRouter, il se construit ici (modèle de
                    // terrain compris) ; il reste en calcul pendant la lecture du modèle.
                    if (straight) RoutingResult.Success(straightLegs.build(from, to)) else engine.route(from, to)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    RoutingResult.OtherError(e.toString())
                }
                if (jobs[id] === coroutineContext[Job]) jobs.remove(id)
                applyResult(id, result)
            }
            jobs[id] = job
            toStart.add(job)
        }
        toStart.forEach { it.start() }
    }

    /**
     * Écrit [result] dans le tronçon [legId] si et seulement si l'état courant le contient encore
     * en calcul. Les états de la pile qui contiennent ce même tronçon non calculé reçoivent aussi
     * la géométrie : valide par construction (même id, mêmes extrémités, même mode), elle évite un
     * recalcul si l'on annule jusqu'à eux.
     */
    internal fun applyResult(legId: Long, result: RoutingResult) {
        val d = _draft.value
        val index = d.legs.indexOfFirst { it.id == legId }
        if (index < 0 || d.legs[index].state !is LegState.Computing) return
        // Lot R1a : tous les tronçons restent calculés en Classique (le choix de l'itinéraire arrive aux lots suivants).
        val state = if (result is RoutingResult.Success) {
            LegState.Computed(result.points, RouteVariant.CLASSIC, result.ways?.measures, result.ways?.difficult.orEmpty())
        } else {
            LegState.Failed(result)
        }
        // Lot H : un tronçon routé rendu recale ses deux points d'appui sur ses points d'accroche,
        // dans l'état courant et dans les états de la pile qui le contiennent. Un même tronçon droit
        // voisin, présent dans plusieurs de ces états, y reçoit le même id neuf.
        val snap = state is LegState.Computed && d.legs[index].mode == LegMode.TRAILS && state.points.isNotEmpty()
        val renewed = HashMap<Long, Long>()
        val next = d.withLegState(legId, state, onlyIfComputing = true)
        _draft.value = if (snap) next.snappedOn(legId, (state as LegState.Computed).points, renewed) else next
        if (state is LegState.Computed) {
            for (h in history.indices) {
                val updated = history[h].withLegState(legId, state, onlyIfComputing = false)
                history[h] = if (snap) updated.snappedOn(legId, state.points, renewed) else updated
            }
        }
        // Les tronçons droits renouvelés repartent en calcul depuis la position recalée.
        if (renewed.isNotEmpty()) syncJobs()
    }

    /**
     * Lot H : recale les deux points du tronçon [legId] (s'il est dans cet état) sur le premier et le
     * dernier point de [geometry], chacun seulement s'il en est à plus de [SNAP_MIN_METERS]. Boucle
     * fermée : le départ et l'arrivée bougent ensemble. Tout tronçon DROIT qui touche un point recalé
     * (autre que [legId]) repart en calcul sous un id neuf, partagé par tous les états via
     * [renewed] : ses extrémités ont changé. Un tronçon routé voisin garde son id et sa géométrie :
     * calculé, son bout est déjà le même point d'accroche ; en calcul, son résultat arrivera avec ;
     * s'ils diffèrent quand même, le dernier arrivé gagne.
     */
    private fun RouteDraft.snappedOn(legId: Long, geometry: List<TrackPoint>, renewed: HashMap<Long, Long>): RouteDraft {
        val i = legs.indexOfFirst { it.id == legId }
        if (i < 0) return this
        val loop = isLoop
        val last = points.lastIndex
        val newPoints = points.toMutableList()
        val moved = HashSet<Int>()
        for ((p, target) in listOf(i to geometry.first(), i + 1 to geometry.last())) {
            val current = newPoints[p]
            if (GeoMath.haversineMeters(current.latitude, current.longitude, target.latitude, target.longitude) <= SNAP_MIN_METERS) continue
            val snapped = RoutePoint(target.latitude, target.longitude)
            val same = if (loop && (p == 0 || p == last)) listOf(0, last) else listOf(p)
            for (q in same) {
                newPoints[q] = snapped
                moved += q
            }
        }
        if (moved.isEmpty()) return this
        val newLegs = legs.toMutableList()
        for (p in moved) {
            for (k in listOf(p - 1, p)) {
                val leg = newLegs.getOrNull(k) ?: continue
                if (leg.id == legId || leg.mode != LegMode.STRAIGHT) continue
                newLegs[k] = RouteLeg(renewed.getOrPut(leg.id) { nextLegId++ }, leg.mode, LegState.Computing)
            }
        }
        return RouteDraft(newPoints, newLegs)
    }

    private fun RouteDraft.withLegState(legId: Long, state: LegState, onlyIfComputing: Boolean): RouteDraft {
        val i = legs.indexOfFirst { it.id == legId }
        if (i < 0) return this
        val leg = legs[i]
        if (leg.state is LegState.Computed) return this
        if (onlyIfComputing && leg.state !is LegState.Computing) return this
        return copy(legs = legs.toMutableList().apply { set(i, leg.copy(state = state)) })
    }
}

/** Lot H : en deçà, un point d'appui n'est pas recalé sur le point d'accroche (bruit numérique). */
internal const val SNAP_MIN_METERS = 1.0
