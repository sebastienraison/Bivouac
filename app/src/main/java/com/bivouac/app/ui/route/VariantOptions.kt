package com.bivouac.app.ui.route

import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.route.LegState
import com.bivouac.app.route.LegOthers
import com.bivouac.app.route.OtherAssessment
import com.bivouac.app.route.OtherRouteView
import com.bivouac.app.route.RouteDraft
import kotlin.math.roundToInt

/*
 * RIC-258 (lot R2) : la partie pure de la fenêtre du tronçon (les quatre itinéraires) et de la ligne
 * d'avertissement du panneau. Rien ici ne touche à Android.
 */

/** Où en est un des quatre itinéraires d'un tronçon, tel que la fenêtre l'écrit. */
internal sealed interface VariantOptionState {
    /** L'itinéraire retenu du tronçon : coché. */
    data object Retained : VariantOptionState

    /** Prêt et d'un tracé distinct : sélectionnable, proposé ou non (la règle de proposition ne vaut que pour les étiquettes). */
    data class Ready(val assessment: OtherAssessment) : VariantOptionState

    /** Même tracé que le retenu ou qu'un autre itinéraire prêt placé avant lui : grisé, [sameAs] en est le nom. */
    data class SameTrack(val sameAs: RouteVariant) : VariantOptionState

    /** En calcul, ou pas encore demandé (la demande part à l'ouverture de la fenêtre). */
    data object Computing : VariantOptionState

    data object Unavailable : VariantOptionState
}

internal data class VariantOption(val variant: RouteVariant, val state: VariantOptionState) {
    val selected: Boolean get() = state is VariantOptionState.Retained

    /** Seuls le retenu (qui ferme la fenêtre) et un itinéraire prêt s'activent. */
    val selectable: Boolean get() = state is VariantOptionState.Retained || state is VariantOptionState.Ready
}

/** Les quatre itinéraires du tronçon dans l'ordre Classique, Préférer le balisé, Éviter les routes, Plus court. */
internal fun variantOptions(others: LegOthers): List<VariantOption> {
    val byVariant = others.others.associateBy { it.variant }
    return RouteVariant.entries.map { variant ->
        val state = if (variant == others.retained) {
            VariantOptionState.Retained
        } else {
            when (val view = byVariant[variant]) {
                is OtherRouteView.Ready -> {
                    val a = view.assessment
                    when {
                        a.sameAsRetained -> VariantOptionState.SameTrack(others.retained)
                        a.duplicateOf != null -> VariantOptionState.SameTrack(a.duplicateOf!!)
                        else -> VariantOptionState.Ready(a)
                    }
                }
                is OtherRouteView.Unavailable -> VariantOptionState.Unavailable
                is OtherRouteView.Computing, is OtherRouteView.NotRequested, null -> VariantOptionState.Computing
            }
        }
        VariantOption(variant, state)
    }
}

/**
 * Une ligne d'avertissement du panneau (vue Détails) : le tronçon [legNumber] (à partir de 1), la longueur cumulée
 * de ses passages difficiles, la cote la plus haute et le nombre de passages ([passages], que la ligne de signal
 * de la Synthèse additionne).
 */
internal data class DifficultWarning(val legNumber: Int, val meters: Int, val sac: Int, val passages: Int = 1)

/** Le nombre de passages difficiles des tracés retenus, tous tronçons confondus : de quoi la ligne de signal de la Synthèse. */
internal fun difficultPassageCount(warnings: List<DifficultWarning>): Int = warnings.sumOf { it.passages }

/**
 * Une ligne par tronçon calculé dont le tracé retenu contient au moins un passage difficile, dans
 * l'ordre du parcours : longueur cumulée de ses passages (mètres arrondis) et cote la plus haute.
 */
internal fun difficultWarnings(draft: RouteDraft): List<DifficultWarning> = draft.legs.mapIndexedNotNull { index, leg ->
    val state = leg.state as? LegState.Computed ?: return@mapIndexedNotNull null
    val passages: List<DifficultPassage> = state.difficult.filter { it.isValidFor(state.points.size) }
    if (passages.isEmpty()) {
        null
    } else {
        DifficultWarning(index + 1, passages.sumOf { it.lengthMeters }.roundToInt(), passages.maxOf { it.sac }, passages.size)
    }
}
