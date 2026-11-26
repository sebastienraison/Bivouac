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
 * **Autres itinéraires** (RIC-258, lot R1b) : un tronçon par les sentiers a un itinéraire retenu
 * ([LegState.Computed.variant]) et jusqu'à trois autres ([RouteLeg.others]). Le retenu se calcule
 * comme avant, dès l'action ; les autres ne partent que quand AUCUN retenu n'est en attente, un seul à
 * la fois, un seul appel en vol : un retenu demandé entre-temps passe devant tous ceux qui n'ont pas
 * commencé (il n'attend, au plus, que celui qui est parti : un appel parti ne s'interrompt pas). Même
 * discipline qu'au-dessus : le résultat porte l'id du tronçon et son itinéraire, il n'est écrit que si
 * le tronçon est encore là ([applyOtherResult]) et se propage aux états de la pile qui le contiennent ;
 * les calculs dont le tronçon n'est plus là sont annulés par [syncJobs]. Un autre itinéraire est borné
 * à [OTHER_ROUTE_MAX_SECONDS] ; au-delà ou sur tout refus il est indisponible, et ne se relance pas.
 * Les tronçons relus d'un fichier ou restaurés n'en ont qu'à la demande ([requestOthers], pas une
 * action : rien n'est empilé). [retain] est une action, immédiate et annulable.
 *
 * **Annulation** : une pile d'états complets (géométrie comprise, partagée entre états, donc peu
 * coûteuse), sans limite. Annuler restaure l'état d'avant la dernière action ; seuls les tronçons
 * qui y étaient encore en calcul sont relancés.
 */
class RouteDraftController(
    private val engine: RoutingEngine,
    private val scope: CoroutineScope,
    private val straightLegs: StraightLegBuilder = StraightLegBuilder.WITHOUT_MODEL,
    // Lot R2b : « Itinéraire par défaut », relu quand un brouillon COMMENCE (premier point d'un brouillon
    // vide, [load]) : il devient le mode en cours. Jamais pour un brouillon ouvert, jamais pour [restore].
    private val defaultVariant: () -> RouteVariant = { RouteVariantDefaults.DEFAULT_VARIANT },
    // Lot R2 : relu au départ de CHAQUE appel au service (pas figé à la construction) : un changement du
    // réglage vaut pour tout calcul qui commence après lui, jamais pour ceux déjà partis ni déjà rendus.
    private val markedLevel: () -> MarkedLevel = { RouteVariantDefaults.MARKED_LEVEL },
) {
    private val _draft = MutableStateFlow(RouteDraft.EMPTY)
    val draft: StateFlow<RouteDraft> = _draft.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val history = ArrayList<RouteDraft>()
    private val jobs = HashMap<Long, Job>()
    private var nextLegId = 1L

    /** Lot R1b : l'unique appel d'autre itinéraire en vol, et ce qu'il calcule (tronçon, itinéraire). */
    private var othersJob: Job? = null
    private var othersKey: Pair<Long, RouteVariant>? = null

    /** Lot R1b : les tronçons dont le propre itinéraire est à recalculer pour en obtenir les mesures (à la demande). */
    private val ownRequests = LinkedHashSet<Long>()

    /** Lot R1b : ceux dont le recalcul a eu lieu (réussi ou non) : il ne se redemande pas, les ids ne sont jamais réutilisés. */
    private val ownDone = HashSet<Long>()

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
                d.copy(points = listOf(point), legs = emptyList(), currentVariant = defaultVariant())
            } else {
                d.copy(points = d.points + point, legs = d.legs + newLeg(LegMode.TRAILS, d.currentVariant))
            },
        )
        return true
    }

    /**
     * Insère [point] dans le tronçon [legIndex], qui devient deux tronçons recalculés.
     * Les deux moitiés gardent le mode du tronçon coupé (Q44, décision de Seb du 07/11 : un point inséré dans un tronçon droit donne deux tronçons droits)
     * et, lot R1b, son itinéraire.
     */
    fun insertPoint(legIndex: Int, point: RoutePoint): Boolean {
        val d = _draft.value
        val leg = d.legs.getOrNull(legIndex) ?: return false
        val points = d.points.toMutableList().apply { add(legIndex + 1, point) }
        val legs = d.legs.toMutableList().apply {
            set(legIndex, newLeg(leg.mode, leg.variant))
            add(legIndex + 1, newLeg(leg.mode, leg.variant))
        }
        commit(d.copy(points = points, legs = legs))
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
            if (p - 1 >= 0) legs[p - 1] = newLeg(legs[p - 1].mode, legs[p - 1].variant)
            if (p < legs.size) legs[p] = newLeg(legs[p].mode, legs[p].variant)
        }
        commit(d.copy(points = points, legs = legs))
        return true
    }

    /**
     * Supprime le point [index]. Point intérieur : ses deux tronçons voisins deviennent un seul,
     * recalculé, par les sentiers, dans le mode en cours. Extrémité : son tronçon disparaît avec lui.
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
            else -> d.legs.subList(0, index - 1) + newLeg(LegMode.TRAILS, d.currentVariant) + d.legs.subList(index + 1, d.legs.size)
        }
        commit(d.copy(points = points, legs = legs))
        return true
    }

    /** Ligne droite ([LegMode.STRAIGHT]) ou sentiers ([LegMode.TRAILS]) sur le tronçon [legIndex]. */
    fun setLegMode(legIndex: Int, mode: LegMode): Boolean {
        val d = _draft.value
        val leg = d.legs.getOrNull(legIndex) ?: return false
        if (leg.mode == mode) return false
        commit(d.copy(legs = d.legs.toMutableList().apply { set(legIndex, newLeg(mode, d.currentVariant)) }))
        return true
    }

    /**
     * RIC-258 (lot R1b) : retient, pour le tronçon [legIndex], l'autre itinéraire [variant], prêt.
     * Immédiat (aucun appel au service) et annulable ; l'ancien tracé devient l'un des autres
     * itinéraires, prêt, avec ses mesures ; le mode en cours prend [variant] ; les tronçons proposés ne
     * changent pas ; les points d'appui du tronçon se recalent sur les bouts du nouveau tracé (lot H).
     * Refusé (false, rien ne change) pour un tronçon non calculé ou droit, pour l'itinéraire déjà
     * retenu, ou s'il n'est pas prêt.
     */
    fun retain(legIndex: Int, variant: RouteVariant): Boolean {
        val d = _draft.value
        val leg = d.legs.getOrNull(legIndex) ?: return false
        val state = leg.state as? LegState.Computed ?: return false
        if (leg.mode != LegMode.TRAILS || variant == state.variant) return false
        val other = leg.others[variant] as? OtherRoute.Ready ?: return false
        val retained = LegState.Computed(other.points, variant, other.measures, other.difficult)
        val previous = OtherRoute.Ready(state.points, state.measures, state.difficult)
        val swapped = leg.copy(state = retained, wanted = variant, others = leg.others - variant + (state.variant to previous))
        var next = d.copy(legs = d.legs.toMutableList().apply { set(legIndex, swapped) }, currentVariant = variant)
        if (retained.points.isNotEmpty()) next = next.snappedOn(leg.id, retained.points, HashMap())
        push(next)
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
     * RIC-258 (lot R1b) : demande les autres itinéraires du tronçon [legIndex] qu'il n'a pas encore
     * (ceux d'un tronçon relu d'un fichier, restauré ou sorti de « Rendre modifiable »), et, s'il n'a pas
     * de mesures, le recalcul de son propre itinéraire pour les obtenir (une seule fois). Pas une action :
     * rien n'est empilé. Les indisponibles ne se redemandent pas. False : tronçon non calculé ou droit, ou rien
     * à demander.
     */
    fun requestOthers(legIndex: Int): Boolean {
        val d = _draft.value
        val leg = d.legs.getOrNull(legIndex) ?: return false
        val state = leg.state as? LegState.Computed ?: return false
        if (leg.mode != LegMode.TRAILS) return false
        val missing = RouteVariant.entries.filter { it != state.variant && it !in leg.others }
        val ownNeeded = state.measures == null && leg.id !in ownRequests && leg.id !in ownDone
        if (missing.isEmpty() && !ownNeeded) return false
        if (missing.isNotEmpty()) {
            val asked = leg.copy(others = leg.others + missing.associateWith { OtherRoute.Computing })
            _draft.value = d.copy(legs = d.legs.toMutableList().apply { set(legIndex, asked) })
        }
        if (ownNeeded) ownRequests += leg.id
        syncJobs()
        return true
    }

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
        ownRequests.clear()
        // Lot R1b : chaque tronçon par les sentiers repart dans son itinéraire, sans autres itinéraires ni tronçons proposés.
        _draft.value = RouteDraft(
            skeleton.points,
            skeleton.modes.mapIndexed { i, mode -> newLeg(mode, skeleton.variants[i], computesOthers = false) },
            skeleton.currentVariant,
        )
        syncJobs()
    }

    /**
     * RIC-23 (lot C) : remplace tout par [draft], le brouillon d'un parcours enregistré
     * ([RouteDraft.fromHikeTrack]) : tronçons gardés calculés sous des ids neufs, pile d'annulation
     * vide, aucun calcul lancé (ceux en vol sont annulés), aucun autre itinéraire (lot R1b : à la
     * demande), mode en cours [startVariant] (lot R2b : le réglage « Itinéraire par défaut »), aucun
     * tronçon proposé. Refusé (false, rien ne change) si un tronçon de [draft] n'est pas calculé.
     */
    fun load(draft: RouteDraft, startVariant: RouteVariant = defaultVariant()): Boolean {
        if (!draft.isComplete) return false
        history.clear()
        _canUndo.value = false
        ownRequests.clear()
        _draft.value = RouteDraft(
            draft.points,
            draft.legs.map { RouteLeg(nextLegId++, it.mode, it.state, wanted = it.variant) },
            startVariant,
        )
        syncJobs()
        return true
    }

    // --- Mécanique ---

    /**
     * Un tronçon neuf, en calcul, dans l'itinéraire [variant] (Classique s'il est droit).
     * [computesOthers] : ses autres itinéraires se calculent d'eux-mêmes (tronçon créé par une action).
     */
    private fun newLeg(mode: LegMode, variant: RouteVariant = RouteVariant.CLASSIC, computesOthers: Boolean = true): RouteLeg {
        val trails = mode == LegMode.TRAILS
        return RouteLeg(nextLegId++, mode, LegState.Computing, if (trails) variant else RouteVariant.CLASSIC, computesOthers = trails && computesOthers)
    }

    /** Une action : les tronçons par les sentiers qu'elle crée sont les « tronçons proposés » du brouillon. */
    private fun commit(next: RouteDraft) {
        val known = _draft.value.legs.mapTo(HashSet()) { it.id }
        val created = next.legs.filter { it.mode == LegMode.TRAILS && it.id !in known }.mapTo(LinkedHashSet()) { it.id }
        push(next.copy(proposedLegIds = created))
    }

    private fun push(next: RouteDraft) {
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
     * ne soit connue. Lot R1b : l'appel d'autre itinéraire en vol est annulé s'il n'a plus d'objet,
     * puis [pumpOthers] lance le suivant s'il n'y a plus de retenu en attente.
     */
    private fun syncJobs() {
        val d = _draft.value
        val wantedLegs = LinkedHashMap<Long, Int>() // ordre du parcours : les calculs partent dans cet ordre
        d.legs.forEachIndexed { i, leg -> if (leg.state is LegState.Computing) wantedLegs[leg.id] = i }
        val stale = jobs.keys.filter { it !in wantedLegs }
        for (id in stale) jobs.remove(id)?.cancel()
        val toStart = ArrayList<Job>()
        for ((id, i) in wantedLegs) {
            if (id in jobs) continue
            val from = d.points[i]
            val to = d.points[i + 1]
            val straight = d.legs[i].mode == LegMode.STRAIGHT
            val variant = d.legs[i].wanted
            val job = scope.launch(start = CoroutineStart.LAZY) {
                val result = try {
                    // Lot F1 : un tronçon droit n'appelle pas BRouter, il se construit ici (modèle de
                    // terrain compris) ; il reste en calcul pendant la lecture du modèle.
                    if (straight) {
                        RoutingResult.Success(straightLegs.build(from, to))
                    } else {
                        engine.route(from, to, null, variant, markedLevel())
                    }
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

        othersKey?.let { (legId, variant) ->
            if (!otherTaskIsWanted(d, legId, variant)) {
                othersJob?.cancel()
                othersJob = null
                othersKey = null
            }
        }
        ownRequests.retainAll { id -> d.legs.any { it.id == id && (it.state as? LegState.Computed)?.measures == null && it.state is LegState.Computed } }
        pumpOthers()
    }

    /** Lot R1b : le tronçon [legId] est calculé par les sentiers et attend encore l'itinéraire [variant] (ou, si c'est le sien, ses mesures). */
    private fun otherTaskIsWanted(d: RouteDraft, legId: Long, variant: RouteVariant): Boolean {
        val leg = d.legs.firstOrNull { it.id == legId } ?: return false
        val state = leg.state as? LegState.Computed ?: return false
        if (leg.mode != LegMode.TRAILS) return false
        return if (variant == state.variant) {
            leg.id in ownRequests && state.measures == null
        } else {
            leg.others[variant] == OtherRoute.Computing
        }
    }

    /**
     * Lot R1b : lance le prochain calcul d'autre itinéraire, s'il n'y en a pas en vol et si aucun
     * tronçon par les sentiers n'attend son itinéraire retenu : c'est ce qui donne la priorité au
     * retenu (le service ne traite qu'un appel à la fois, dans l'ordre d'arrivée). Ordre : les
     * tronçons dans l'ordre du parcours ; pour chacun, ses mesures puis Classique, balisé, éviter les
     * routes, plus court. Borné à [OTHER_ROUTE_MAX_SECONDS].
     */
    private fun pumpOthers() {
        if (othersJob != null) return
        val d = _draft.value
        if (d.legs.any { it.mode == LegMode.TRAILS && it.state is LegState.Computing }) return
        var task: Triple<Long, RouteVariant, Int>? = null
        search@ for ((i, leg) in d.legs.withIndex()) {
            val state = leg.state as? LegState.Computed ?: continue
            if (leg.mode != LegMode.TRAILS) continue
            if (otherTaskIsWanted(d, leg.id, state.variant)) {
                task = Triple(leg.id, state.variant, i)
                break
            }
            for (v in RouteVariant.entries) {
                if (v != state.variant && otherTaskIsWanted(d, leg.id, v)) {
                    task = Triple(leg.id, v, i)
                    break@search
                }
            }
        }
        val (legId, variant, i) = task ?: return
        val from = d.points[i]
        val to = d.points[i + 1]
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val result = try {
                engine.route(from, to, OTHER_ROUTE_MAX_SECONDS, variant, markedLevel())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RoutingResult.OtherError(e.toString())
            }
            if (othersJob === coroutineContext[Job]) {
                othersJob = null
                othersKey = null
            }
            applyOtherResult(legId, variant, result)
            pumpOthers()
        }
        othersJob = job
        othersKey = legId to variant
        job.start()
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
        // Lot H : un tronçon routé rendu recale ses deux points d'appui sur ses points d'accroche,
        // dans l'état courant et dans les états de la pile qui le contiennent. Un même tronçon droit
        // voisin, présent dans plusieurs de ces états, y reçoit le même id neuf.
        val computed = withResult(d.legs[index], result).state
        val snap = computed is LegState.Computed && d.legs[index].mode == LegMode.TRAILS && computed.points.isNotEmpty()
        val renewed = HashMap<Long, Long>()
        val next = d.withLegResult(legId, result, onlyIfComputing = true)
        _draft.value = if (snap) next.snappedOn(legId, (computed as LegState.Computed).points, renewed) else next
        if (computed is LegState.Computed) {
            for (h in history.indices) {
                val updated = history[h].withLegResult(legId, result, onlyIfComputing = false)
                history[h] = if (snap) updated.snappedOn(legId, computed.points, renewed) else updated
            }
        }
        // Les tronçons droits renouvelés repartent en calcul depuis la position recalée ; les autres
        // itinéraires du tronçon rendu partent quand plus aucun retenu n'attend (lot R1b).
        syncJobs()
    }

    /**
     * Lot R1b : le tronçon [leg] en calcul rendu par [result]. Succès : calculé dans l'itinéraire
     * demandé ; ses autres itinéraires, s'il les calcule d'office, sont tous en calcul. Refus : en
     * échec, sans autre itinéraire.
     */
    private fun withResult(leg: RouteLeg, result: RoutingResult): RouteLeg =
        if (result is RoutingResult.Success) {
            val others = if (leg.mode == LegMode.TRAILS && leg.computesOthers) {
                RouteVariant.entries.filter { it != leg.wanted }.associateWith { OtherRoute.Computing }
            } else {
                emptyMap()
            }
            leg.copy(
                state = LegState.Computed(result.points, leg.wanted, result.ways?.measures, result.ways?.difficult.orEmpty()),
                others = others,
            )
        } else {
            leg.copy(state = LegState.Failed(result), others = emptyMap())
        }

    /**
     * Lot R1b : écrit le résultat [result] du calcul de [variant] pour le tronçon [legId] si et seulement
     * si l'état courant le contient encore, calculé, et attendant cet itinéraire ; les états de la pile
     * qui contiennent ce tronçon, calculé dans un autre itinéraire, le reçoivent aussi (même id, mêmes
     * extrémités, même itinéraire : valide par construction, sans recalcul si l'on annule jusqu'à eux).
     * Quand [variant] est celui du tronçon, le calcul n'était que pour ses mesures : voir [applyOwnMeasures].
     */
    internal fun applyOtherResult(legId: Long, variant: RouteVariant, result: RoutingResult) {
        val d = _draft.value
        val leg = d.legs.firstOrNull { it.id == legId }
        val state = leg?.state as? LegState.Computed
        if (leg == null || state == null) {
            ownRequests.remove(legId)
            return
        }
        if (variant == state.variant) {
            applyOwnMeasures(legId, variant, result)
            return
        }
        if (leg.others[variant] != OtherRoute.Computing) return
        val outcome = if (result is RoutingResult.Success && result.points.isNotEmpty()) {
            OtherRoute.Ready(result.points, result.ways?.measures, result.ways?.difficult.orEmpty())
        } else {
            OtherRoute.Unavailable
        }
        _draft.value = d.withOther(legId, variant, outcome, onlyIfComputing = true)
        for (h in history.indices) history[h] = history[h].withOther(legId, variant, outcome, onlyIfComputing = false)
    }

    /**
     * Lot R1b : le recalcul du propre itinéraire d'un tronçon qui n'a pas de mesures (relu d'un
     * fichier). Rendu à 10 m ou moins du tracé retenu ([SAME_TRACK_METERS]), ses mesures
     * lui sont données ; plus loin, elles décriraient un autre tracé : jetées, le tracé retenu reste tel
     * quel, sans mesures. Les passages difficiles restent ceux du tronçon.
     */
    private fun applyOwnMeasures(legId: Long, variant: RouteVariant, result: RoutingResult) {
        ownRequests.remove(legId)
        ownDone += legId
        val measures = (result as? RoutingResult.Success)?.ways?.measures ?: return
        val points = (result as RoutingResult.Success).points
        fun RouteDraft.withMeasures(): RouteDraft {
            val i = legs.indexOfFirst { it.id == legId }
            val leg = legs.getOrNull(i) ?: return this
            val state = leg.state as? LegState.Computed ?: return this
            if (state.variant != variant || state.measures != null || !sameTrack(state.points, points)) return this
            return copy(legs = legs.toMutableList().apply { set(i, leg.copy(state = state.copy(measures = measures))) })
        }
        _draft.value = _draft.value.withMeasures()
        for (h in history.indices) history[h] = history[h].withMeasures()
    }

    private fun RouteDraft.withOther(legId: Long, variant: RouteVariant, outcome: OtherRoute, onlyIfComputing: Boolean): RouteDraft {
        val i = legs.indexOfFirst { it.id == legId }
        val leg = legs.getOrNull(i) ?: return this
        val state = leg.state as? LegState.Computed ?: return this
        if (leg.mode != LegMode.TRAILS || state.variant == variant) return this
        val existing = leg.others[variant]
        if (if (onlyIfComputing) existing != OtherRoute.Computing else existing is OtherRoute.Ready) return this
        return copy(legs = legs.toMutableList().apply { set(i, leg.copy(others = leg.others + (variant to outcome))) })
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
        return copy(points = newPoints, legs = newLegs)
    }

    private fun RouteDraft.withLegResult(legId: Long, result: RoutingResult, onlyIfComputing: Boolean): RouteDraft {
        val i = legs.indexOfFirst { it.id == legId }
        if (i < 0) return this
        val leg = legs[i]
        if (leg.state is LegState.Computed) return this
        if (onlyIfComputing && leg.state !is LegState.Computing) return this
        return copy(legs = legs.toMutableList().apply { set(i, withResult(leg, result)) })
    }
}

/** Lot H : en deçà, un point d'appui n'est pas recalé sur le point d'accroche (bruit numérique). */
internal const val SNAP_MIN_METERS = 1.0

/** Lot R1b : borne, en secondes, du calcul d'un autre itinéraire (`maxRunningSeconds`) ; au-delà, il est indisponible. */
internal const val OTHER_ROUTE_MAX_SECONDS = 5
