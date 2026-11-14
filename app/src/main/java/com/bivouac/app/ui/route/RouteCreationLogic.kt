package com.bivouac.app.ui.route

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.EngineAvailability
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RoutingResult
import com.bivouac.app.route.revec.RevecLevel
import com.bivouac.app.R
import com.bivouac.app.route.RevecLevelChoice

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

/** Lot L : le mode de l'écran, pour la disquette et le dialogue de fermeture. */
internal enum class RouteScreenKind { CREATE, EDIT, RESULT }

/**
 * Lot L : l'état de la disquette du panneau. [active] : au moins deux points, aucun tronçon en calcul,
 * aucun mode en cours (les conditions de l'ancien « Parcours terminé »). [highlighted] (orange) : active
 * et quelque chose à enregistrer, soit toujours en création et en mode résultat, et en modification
 * seulement après une modification réelle ([modified]).
 */
internal data class SaveIconState(val active: Boolean, val highlighted: Boolean)

internal fun saveIconState(kind: RouteScreenKind, pointCount: Int, isComputing: Boolean, modeActive: Boolean, modified: Boolean): SaveIconState {
    val active = pointCount >= 2 && !isComputing && !modeActive
    val somethingToSave = kind != RouteScreenKind.EDIT || modified
    return SaveIconState(active, active && somethingToSave)
}

/**
 * Lot L : la forme du dialogue de fermeture : titre et corps (ceux de la Planification : modification
 * `messages_dirty_*`, création et résultat `messages_never_saved_*`) et présence d'« Enregistrer »
 * (seulement si la disquette est active).
 */
internal data class QuitDialogShape(@StringRes val title: Int, @StringRes val body: Int, val showSave: Boolean)

internal fun quitDialogShape(kind: RouteScreenKind, saveActive: Boolean): QuitDialogShape =
    if (kind == RouteScreenKind.EDIT) {
        QuitDialogShape(R.string.messages_dirty_title, R.string.messages_dirty_body, saveActive)
    } else {
        QuitDialogShape(R.string.messages_never_saved_title, R.string.messages_never_saved_body, saveActive)
    }

/** Lot L : l'unique ligne de contexte du panneau, sous le séparateur. */
internal sealed interface ContextLine {
    /** Un mode (insérer, déplacer) : son texte et « Annuler ». */
    data class Mode(val mode: RouteEditMode) : ContextLine

    /** Le choix du suivi : libellé et sélecteur à deux segments. */
    data class Choice(val choice: RevecLevelChoice) : ContextLine

    /** Boucle non fermée : l'aide. */
    data object Hint : ContextLine

    /** RIC-258 (lots R2 et R2b) : l'aide tant que des étiquettes d'autres itinéraires sont affichées (à la place de [Hint], et aussi boucle fermée). */
    data object VariantsHint : ContextLine

    /** Boucle fermée, sans choix : ni ligne ni séparateur. */
    data object None : ContextLine
}

internal fun contextLine(mode: RouteEditMode, choice: RevecLevelChoice?, isLoop: Boolean, labelsShown: Boolean = false): ContextLine = when {
    mode != RouteEditMode.None -> ContextLine.Mode(mode)
    choice != null -> ContextLine.Choice(choice)
    // Lot R2b : tant qu'au moins une étiquette est affichée, son aide s'affiche, boucle fermée comprise.
    labelsShown -> ContextLine.VariantsHint
    !isLoop -> ContextLine.Hint
    else -> ContextLine.None
}

/** Lot J : l'autre niveau à proposer à la bascule de la barre du bas, null s'il n'y en a pas (un seul niveau). */
internal fun otherRevecLevel(levels: List<RevecLevel>, shown: RevecLevel): RevecLevel? = levels.firstOrNull { it != shown }

/**
 * RIC-23 (lots P2 et R3) : la liste de points que le profil d'altitude dessine (et les passages difficiles qu'il marque), à la règle de
 * [nextShownStats] pour que son axe finisse sur la distance affichée dans les statistiques : ce sont
 * les mêmes points. Brouillon complet : ses points assemblés (tronçons calculés bout à bout, jonction
 * fusionnée ; un tronçon droit garde ses altitudes du modèle, ou aucune). Sans tronçon : null (rien à
 * montrer avant le deuxième point). Sinon, pendant un calcul ou après un échec : la dernière liste
 * affichée ([previous]).
 */
internal fun nextShownProfile(previous: ShownProfile?, draft: RouteDraft): ShownProfile? {
    draft.assembledProfile()?.let { return ShownProfile(it.points, it.difficultPassages) }
    return if (draft.legs.isEmpty()) null else previous
}

/**
 * RIC-23 (lot R3) : ce que le profil de la création dessine : ses [points] et les [passages] difficiles à y marquer,
 * en indices de CES points. Les deux viennent du même assemblage et se gardent ensemble ([nextShownProfile]) : pendant
 * un calcul ou après un échec, les passages marqués restent ceux des points gardés, jamais des indices d'un autre jeu.
 */
internal class ShownProfile(val points: List<TrackPoint>, val passages: List<DifficultPassage>)

/**
 * RIC-23 (lot P2) : le curseur du profil de l'écran de création, un index dans la liste de
 * [nextShownProfilePoints] ou rien. Posé et déplacé par le profil, retiré par la croix de la bulle de
 * la carte, et effacé dès que le brouillon change ([draftChanged]) : l'index ne désignerait plus le
 * même endroit. Jamais enregistré.
 */
internal class RouteProfileCursor {
    var index: Int? by mutableStateOf(null)
        private set

    private var seenDraft: RouteDraft? = null

    fun place(pointIndex: Int) {
        index = pointIndex
    }

    fun clear() {
        index = null
    }

    /** Appelé avec chaque brouillon affiché : un autre brouillon que le précédent efface le curseur. */
    fun draftChanged(draft: RouteDraft) {
        if (seenDraft !== draft) {
            seenDraft = draft
            index = null
        }
    }
}
