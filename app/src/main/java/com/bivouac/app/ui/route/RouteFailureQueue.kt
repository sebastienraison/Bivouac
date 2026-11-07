package com.bivouac.app.ui.route

import com.bivouac.app.route.LegState
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RoutingResult

/** RIC-23 : un tronçon en échec, tel que le dialogue le présente. */
data class LegFailure(val legId: Long, val legIndex: Int, val result: RoutingResult)

/**
 * RIC-23 : la règle « un dialogue par tronçon et par échec, jamais répété pour le même tronçon »,
 * en logique pure et immuable.
 *
 * - [update] appelé à chaque nouveau brouillon : tout tronçon en échec qui n'a pas encore été
 *   annoncé entre dans la file, une fois. Un tronçon qui cesse d'être en échec (relancé, défait,
 *   supprimé) est oublié : s'il échoue de nouveau, c'est un nouvel échec, donc un nouveau dialogue.
 * - [head] le dialogue à montrer maintenant : le premier de la file dont le tronçon est toujours en
 *   échec dans le brouillon courant (un échec défait par « Annuler » ne s'affiche pas).
 * - [dismiss] ferme le dialogue montré ; il ne revient pas pour ce même échec.
 * - [forget] oublie ce qui a été annoncé : au retour de BRouter, juste avant de relancer les
 *   tronçons en échec, pour que ceux qui échouent encore soient annoncés de nouveau même si aucun
 *   état intermédiaire « en calcul » n'a été observé.
 */
data class FailureQueue(
    private val announced: Set<Long> = emptySet(),
    private val queue: List<Long> = emptyList(),
) {
    fun update(draft: RouteDraft): FailureQueue {
        val failed = draft.legs.filter { it.state is LegState.Failed }.map { it.id }
        val kept = announced.filter { it in failed }.toSet()
        val fresh = failed.filter { it !in kept }
        return FailureQueue(kept + fresh, queue.filter { it in failed } + fresh)
    }

    fun head(draft: RouteDraft): LegFailure? {
        for (id in queue) {
            val index = draft.legs.indexOfFirst { it.id == id }
            val state = draft.legs.getOrNull(index)?.state as? LegState.Failed ?: continue
            return LegFailure(id, index, state.result)
        }
        return null
    }

    fun dismiss(legId: Long): FailureQueue = copy(queue = queue.filter { it != legId })

    fun forget(): FailureQueue = FailureQueue()

    companion object {
        /** Le premier tronçon en échec du brouillon : ce que « Parcours terminé » rouvre. */
        fun firstFailure(draft: RouteDraft): LegFailure? {
            val index = draft.legs.indexOfFirst { it.state is LegState.Failed }
            if (index < 0) return null
            val leg = draft.legs[index]
            return LegFailure(leg.id, index, (leg.state as LegState.Failed).result)
        }
    }
}
