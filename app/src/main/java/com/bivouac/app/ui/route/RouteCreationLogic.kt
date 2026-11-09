package com.bivouac.app.ui.route

import androidx.compose.runtime.saveable.listSaver
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.route.EngineAvailability
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RoutingResult
import com.bivouac.app.route.revec.RevecLevel
import com.bivouac.app.route.revec.RevecSummaryLine

/** RIC-23 : le mode d'édition en cours : l'appui court suivant donne une position. */
internal sealed interface RouteEditMode {
    data object None : RouteEditMode

    /** Insertion d'un point de passage dans le tronçon [legIndex]. */
    data class Insert(val legIndex: Int) : RouteEditMode

    /** Déplacement du point [pointIndex]. */
    data class Move(val pointIndex: Int) : RouteEditMode

    companion object {
        val Saver = listSaver<RouteEditMode, Int>(
            save = {
                when (it) {
                    None -> listOf(0, 0)
                    is Insert -> listOf(1, it.legIndex)
                    is Move -> listOf(2, it.pointIndex)
                }
            },
            restore = {
                when (it[0]) {
                    1 -> Insert(it[1])
                    2 -> Move(it[1])
                    else -> None
                }
            },
        )
    }
}

/** RIC-23 : la fenêtre de choix ouverte par un appui long. */
internal sealed interface RouteMenu {
    data object None : RouteMenu

    data class Leg(val legIndex: Int) : RouteMenu

    data class Point(val pointIndex: Int) : RouteMenu

    companion object {
        val Saver = listSaver<RouteMenu, Int>(
            save = {
                when (it) {
                    None -> listOf(0, 0)
                    is Leg -> listOf(1, it.legIndex)
                    is Point -> listOf(2, it.pointIndex)
                }
            },
            restore = {
                when (it[0]) {
                    1 -> Leg(it[1])
                    2 -> Point(it[1])
                    else -> None
                }
            },
        )
    }
}

/** RIC-23 : les dialogues BRouter, d'après le refus ou l'état de la liaison. */
internal sealed interface BRouterDialogKind {
    data object NotInstalled : BRouterDialogKind

    data object NotReady : BRouterDialogKind

    data class MissingData(val tile: String) : BRouterDialogKind

    data class Error(val message: String) : BRouterDialogKind
}

/** Le dialogue d'un refus ; null pour un succès, qui n'en a pas. */
internal fun brouterDialogKind(result: RoutingResult): BRouterDialogKind? = when (result) {
    is RoutingResult.Success -> null
    RoutingResult.NotInstalled -> BRouterDialogKind.NotInstalled
    RoutingResult.NotReady -> BRouterDialogKind.NotReady
    is RoutingResult.MissingTile -> BRouterDialogKind.MissingData(result.tile)
    is RoutingResult.OtherError -> BRouterDialogKind.Error(result.message)
}

/**
 * Le dialogue de l'entrée : « pas installé » si BRouter est absent, « pas prêt » s'il est présent
 * mais ne se lie pas (choix du pilotage : l'ouvrir est le remède plausible).
 */
internal fun brouterEntryDialogKind(availability: EngineAvailability): BRouterDialogKind? = when (availability) {
    EngineAvailability.NOT_INSTALLED -> BRouterDialogKind.NotInstalled
    EngineAvailability.NOT_BINDABLE -> BRouterDialogKind.NotReady
    EngineAvailability.BOUND -> null
}

/**
 * Q47 : les chiffres du bandeau. Un total connu les remplace ; sans tronçon il n'y en a plus (avant
 * le premier total, la ligne est absente) ; sinon, pendant un calcul ou après un échec, les
 * derniers chiffres restent affichés ([previous]).
 */
internal fun nextShownStats(previous: TrackStats?, total: TrackStats?, draft: RouteDraft): TrackStats? = when {
    total != null -> total
    draft.legs.isEmpty() -> null
    else -> previous
}

/**
 * Lot F1 : le nombre de tronçons « sans altitude » affiché sous le D+, à la même règle que
 * [nextShownStats] : celui du total connu, 0 sans tronçon, sinon le dernier affiché.
 */
internal fun nextShownMissingElevationLegs(previous: Int, total: TrackStats?, missing: Int, draft: RouteDraft): Int = when {
    total != null -> missing
    draft.legs.isEmpty() -> 0
    else -> previous
}

/**
 * Le départ-arrivée d'une boucle et les extrémités n'ont pas de « deux tronçons voisins » : le
 * détail de « Supprimer » n'est vrai que pour un point intérieur.
 */
internal fun deleteDetailApplies(draft: RouteDraft, pointIndex: Int): Boolean = pointIndex in 1 until draft.points.lastIndex

/** Lot G2 : ce que dit le bilan du mode résultat. */
internal sealed interface RevecSummaryMessage {
    /** Aucun tronçon droit : `revec_result_none`. */
    data object None : RevecSummaryMessage

    /** `revec_result_summary`, au pluriel de [count] ; [sharePercent] est la part arrondie à l'entier. */
    data class Straight(val count: Int, val sharePercent: Int) : RevecSummaryMessage
}

internal fun revecSummaryMessage(summary: RevecSummaryLine): RevecSummaryMessage =
    if (summary.isNone) RevecSummaryMessage.None else RevecSummaryMessage.Straight(summary.straightLegCount, summary.roundedSharePercent)

/** Lot J : l'autre niveau à proposer à la bascule de la barre du bas, null s'il n'y en a pas (un seul niveau). */
internal fun otherRevecLevel(levels: List<RevecLevel>, shown: RevecLevel): RevecLevel? = levels.firstOrNull { it != shown }
