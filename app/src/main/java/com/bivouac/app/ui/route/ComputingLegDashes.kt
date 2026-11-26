package com.bivouac.app.ui.route

import com.bivouac.app.route.LegState
import com.bivouac.app.route.RouteDraft

/**
 * RIC-23 (lot D3) : la logique pure de l'indicateur de calcul. Un tronçon en calcul se dessine en
 * pointillés gris, droits entre ses deux points, dont le motif défile de son départ vers son
 * arrivée tant que le calcul dure ; la carte (RouteCreationMap) n'en retient que le décalage du
 * motif, recalculé à chaque image sans reconstruire un seul calque.
 */
internal object ComputingLegDashes {

    /** Motif : trait puis blanc, en dp (comme les pointillés d'une ligne droite calculée). */
    const val DASH_ON_DP = 6f
    const val DASH_OFF_DP = 6f
    const val PERIOD_DP = DASH_ON_DP + DASH_OFF_DP

    /** Épaisseur du trait en dp : entre le trait fin du tronçon en échec (2) et la trace (4). */
    const val WIDTH_DP = 3f

    /**
     * Vitesse du défilement : deux motifs par seconde. Assez lent pour se lire comme « ça travaille »,
     * assez vif pour ne jamais passer pour un tronçon figé.
     */
    const val SPEED_DP_PER_SECOND = 2f * PERIOD_DP

    /**
     * Cadence du redessin : 20 images par seconde. Chaque image redessine toute la carte (tuiles
     * comprises) : à ce rythme le défilement avance de 1,2 dp par image, fluide, et le calcul, qui
     * prend déjà le processeur du téléphone, n'est pas concurrencé par un redessin à 60 Hz.
     */
    const val FRAME_INTERVAL_MS = 50L

    /** Au moins un tronçon est en calcul. */
    fun hasComputingLeg(draft: RouteDraft): Boolean = draft.legs.any { it.state == LegState.Computing }

    /**
     * Android coupe les animations avec une échelle de durée à 0 (Options pour les développeurs,
     * ou « Supprimer les animations » dans l'accessibilité) : les pointillés restent alors fixes.
     */
    fun animationsEnabled(durationScale: Float): Boolean = durationScale > 0f

    /** L'animation tourne seulement pendant un calcul, et seulement si Android autorise les animations. */
    fun shouldAnimate(hasComputingLeg: Boolean, durationScale: Float): Boolean =
        hasComputingLeg && animationsEnabled(durationScale)

    /**
     * Le décalage du motif, en pixels, à l'instant [elapsedMs] (horloge monotone : le motif ne
     * repart pas de zéro quand la carte est redessinée). Il décroît avec le temps, ce qui fait
     * avancer les traits vers l'arrivée du tronçon, et boucle sur une période ; il reste dans
     * ]0, période]. Fixe à [STILL_PHASE_PX] sans animation.
     */
    fun phasePx(elapsedMs: Long, density: Float, animating: Boolean): Float {
        if (!animating) return STILL_PHASE_PX
        val period = PERIOD_DP * density
        val travelled = elapsedMs.coerceAtLeast(0L) / 1000f * SPEED_DP_PER_SECOND * density
        return period - (travelled % period)
    }

    /** Décalage du motif d'un tronçon qui ne défile pas : le motif commence par un trait. */
    const val STILL_PHASE_PX = 0f
}
