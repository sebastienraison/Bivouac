package com.bivouac.app.ui.route

import com.bivouac.app.route.LegState
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RoutingResult

/** RIC-23 : un tronçon en échec, tel que le dialogue le présente. */
data class LegFailure(val legId: Long, val legIndex: Int, val result: RoutingResult)

/**
 * RIC-23 : la règle « un dialogue par cause », en logique pure et immuable.
 *
 * La cause d'un échec est le type de [RoutingResult] ; pour `MissingTile`, le type et le nom du
 * carré. Deux tronçons en échec pour la même cause ne donnent qu'une annonce.
 *
 * - [update] appelé à chaque nouveau brouillon : toute cause en échec qui n'est ni déjà dans la file
 *   ni déjà fermée entre dans la file, une fois. Une cause qui n'a plus aucun tronçon en échec
 *   (relancés, défaits, supprimés) est oubliée : si elle revient, c'est une nouvelle annonce.
 * - [head] le dialogue à montrer maintenant : la première cause de la file dont un tronçon est
 *   toujours en échec dans le brouillon courant (un échec défait par « Annuler » ne s'affiche pas).
 * - [dismiss] ferme le dialogue montré, quel que soit le bouton : tous les tronçons en échec pour
 *   cette cause sont considérés comme annoncés.
 * - [forget] oublie tout ce qui a été annoncé : au retour de BRouter, juste avant de relancer les
 *   tronçons en échec, pour que ceux qui échouent encore soient annoncés de nouveau, une fois par
 *   cause, même si aucun état intermédiaire « en calcul » n'a été observé.
 */
data class FailureQueue(
    private val dismissed: Set<String> = emptySet(),
    private val queue: List<QueuedFailure> = emptyList(),
) {
    /** Une annonce en attente : la cause et le tronçon qui la représente. */
    data class QueuedFailure(val legId: Long, val cause: String)

    fun update(draft: RouteDraft): FailureQueue {
        val failed = draft.legs.mapNotNull { leg ->
            (leg.state as? LegState.Failed)?.let { leg.id to causeOf(it.result) }
        }
        val liveCauses = failed.map { it.second }.toSet()
        val kept = dismissed.filter { it in liveCauses }.toSet()
        val stillQueued = queue.filter { q -> failed.any { it.first == q.legId && it.second == q.cause } }
        val queuedCauses = stillQueued.map { it.cause }.toMutableSet()
        val added = mutableListOf<QueuedFailure>()
        for ((id, cause) in failed) {
            if (cause in kept || !queuedCauses.add(cause)) continue
            added += QueuedFailure(id, cause)
        }
        return FailureQueue(kept, stillQueued + added)
    }

    fun head(draft: RouteDraft): LegFailure? {
        for (entry in queue) {
            val index = draft.legs.indexOfFirst { it.id == entry.legId }
            val state = draft.legs.getOrNull(index)?.state as? LegState.Failed ?: continue
            return LegFailure(entry.legId, index, state.result)
        }
        return null
    }

    fun dismiss(legId: Long): FailureQueue {
        val cause = queue.firstOrNull { it.legId == legId }?.cause ?: return this
        return FailureQueue(dismissed + cause, queue.filter { it.cause != cause })
    }

    fun forget(): FailureQueue = FailureQueue()

    companion object {
        /** La cause d'un échec : le type du résultat, plus le nom du carré pour `MissingTile`. */
        internal fun causeOf(result: RoutingResult): String = when (result) {
            is RoutingResult.MissingTile -> "MissingTile:" + result.tile
            else -> result::class.java.simpleName
        }

        /** Le premier tronçon en échec du brouillon : ce que « Parcours terminé » rouvre. */
        fun firstFailure(draft: RouteDraft): LegFailure? {
            val index = draft.legs.indexOfFirst { it.state is LegState.Failed }
            if (index < 0) return null
            val leg = draft.legs[index]
            return LegFailure(leg.id, index, (leg.state as LegState.Failed).result)
        }
    }
}
