package com.bivouac.app.gpximport

import androidx.annotation.StringRes
import com.bivouac.app.R
import com.bivouac.app.route.revec.RevecEvent

/** RIC-23 (lot G2) : la phase en cours d'un essai de revectorisation, vue du dialogue de progression. */
internal enum class RevecPhase {
    /** Phase 1 : les tronçons de base, i / N. */
    BASE,

    /** Phase 2 : l'affinage (zoom), j / M ; seulement quand M > 0. */
    REFINE,
}

/**
 * RIC-23 (lot G2) : ce que montre le dialogue de progression, réduit des événements du moteur
 * ([next]). [attempt] : l'essai en cours ; [done] / [total] : i / N en phase 1, j / M en phase 2.
 * Pur, pour être testé sans écran.
 */
internal data class RevecProgress(val attempt: Int, val phase: RevecPhase, val done: Int, val total: Int) {

    /** Remplissage de la barre déterminée : la fraction affichée de la phase en cours. */
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f

    /** La seconde ligne n'apparaît qu'une fois le total connu (premier tronçon de base annoncé). */
    val showsStepLine: Boolean get() = total > 0

    /** Le texte de la seconde ligne : `revec_progress_leg` en phase 1, `revec_progress_refine` en phase 2. */
    @get:StringRes
    val stepLineRes: Int get() = if (phase == RevecPhase.REFINE) R.string.revec_progress_refine else R.string.revec_progress_leg

    /**
     * L'état après [event]. Un nouvel essai repart de zéro en phase 1. `Refining` à M = 0 (aucun
     * tronçon divergent) ne fait pas apparaître la phase 2 : la phase 1 reste affichée, complète.
     */
    fun next(event: RevecEvent): RevecProgress = when (event) {
        is RevecEvent.AttemptStarted -> RevecProgress(event.attempt, RevecPhase.BASE, 0, 0)
        is RevecEvent.BaseLeg -> RevecProgress(event.attempt, RevecPhase.BASE, event.index, event.total)
        is RevecEvent.Refining ->
            if (event.max == 0) copy(attempt = event.attempt) else RevecProgress(event.attempt, RevecPhase.REFINE, event.done, event.max)
    }

    companion object {
        /** Avant le premier événement : essai 1, rien de connu. */
        val START = RevecProgress(1, RevecPhase.BASE, 0, 0)
    }
}
