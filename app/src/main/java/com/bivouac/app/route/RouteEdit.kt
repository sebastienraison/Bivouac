package com.bivouac.app.route

import android.content.Context
import com.bivouac.app.data.db.BankedTrackRepository
import com.bivouac.app.data.db.SavedTrackRepository
import com.bivouac.app.data.model.HikeTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * RIC-23 (lot D) : une entrée de la banque ouverte pour être rééditée : son nom actuel, sa trace
 * (points d'appui compris) et ses bivouacs, désignés par leur indice dans cette trace.
 */
class EditedEntry(val id: String, val name: String, val track: HikeTrack, val bivouacIndices: List<Int>)

/** D'où vient l'entrée à rééditer ; faux dans les tests. */
fun interface EditedEntrySource {
    /** Null si l'entrée n'existe plus. Lève si son fichier est illisible. */
    suspend fun open(id: String): EditedEntry?
}

internal class BankedEditedEntrySource(context: Context) : EditedEntrySource {
    private val repository = BankedTrackRepository(context)

    override suspend fun open(id: String): EditedEntry? = withContext(Dispatchers.IO) {
        val (track, bivouacs) = repository.open(id) ?: return@withContext null
        val name = repository.name(id) ?: track.name ?: return@withContext null
        EditedEntry(id, name, track, bivouacs.map { it.trackPointIndex })
    }
}

/**
 * RIC-23 (lot D3) : l'entrée de départ est la trace de la SESSION de Planification, telle qu'elle est
 * sur le disque (tracé, points d'appui, bivouacs, modifications non enregistrées comprises), et non
 * le fichier de la banque. Null si la session n'est plus celle de l'entrée [id] (autre trace,
 * session absente), ou si elle n'a pas de nom.
 */
internal fun sessionEditedEntry(id: String, session: SavedTrackRepository.RestoredSession?): EditedEntry? {
    if (session == null || session.bankedId != id) return null
    val name = session.track.name ?: return null
    return EditedEntry(id, name, session.track, session.bivouacPoints.map { it.trackPointIndex })
}

internal class SessionEditedEntrySource(context: Context) : EditedEntrySource {
    private val repository = SavedTrackRepository(context)

    override suspend fun open(id: String): EditedEntry? = withContext(Dispatchers.IO) {
        sessionEditedEntry(id, repository.loadLast())
    }
}

/**
 * RIC-23 (lot D) : ce qu'il faut écrire pour enregistrer une réédition : la nouvelle trace (nom
 * inchangé, points d'appui) et ce que deviennent les bivouacs ([BivouacRelocation]).
 */
class EditSavePlan(val track: HikeTrack, val relocation: BivouacRelocation)

/** RIC-23 (lot D) : la suite d'un appui sur « Enregistrer » en mode modification. */
sealed interface EditSaveDecision {
    /** L'entrée n'est pas encore lue, ou un tronçon n'est pas calculé : rien à faire. */
    data object NotReady : EditSaveDecision

    /** Mêmes points et mêmes modes que l'entrée : rien n'est écrit, l'entrée s'ouvre. */
    data object Unchanged : EditSaveDecision

    /** Des bivouacs seraient retirés : le dialogue d'abord, rien n'est écrit. */
    data class Confirm(val plan: EditSavePlan) : EditSaveDecision

    /** Aucun bivouac retiré : on écrit. */
    data class Write(val plan: EditSavePlan) : EditSaveDecision
}

/**
 * « Modification réelle » : les points posés, le mode et l'itinéraire de chaque tronçon diffèrent de ceux de
 * l'entrée à l'ouverture ([baseline]). Un brouillon rendu tel quel, y compris par Annuler ou en
 * reposant un point à l'endroit exact où il était, n'en est pas une.
 */
fun isRealChange(draft: RouteDraft, baseline: RouteSkeleton): Boolean = !draft.skeleton().sameRoute(baseline)

/** La décision d'enregistrement, fonction pure : voir [EditSaveDecision]. */
fun decideEditSave(draft: RouteDraft, entry: EditedEntry?, baseline: RouteSkeleton?): EditSaveDecision {
    if (entry == null || baseline == null || !draft.isComplete) return EditSaveDecision.NotReady
    if (!isRealChange(draft, baseline)) return EditSaveDecision.Unchanged
    val track = draft.toHikeTrack(entry.name) ?: return EditSaveDecision.NotReady
    val plan = EditSavePlan(track, BivouacRelocator.relocate(entry.track, entry.bivouacIndices, track))
    return if (plan.relocation.removedRanks.isEmpty()) EditSaveDecision.Write(plan) else EditSaveDecision.Confirm(plan)
}

/**
 * Le contenu du dialogue des bivouacs retirés : leurs rangs (1 pour le premier) et le nombre de
 * bivouacs gardés ; null quand aucun n'est retiré (pas de dialogue).
 */
data class BivouacRemovalNotice(val removedRanks: List<Int>, val keptCount: Int)

fun bivouacRemovalNotice(relocation: BivouacRelocation): BivouacRemovalNotice? =
    if (relocation.removedRanks.isEmpty()) null else BivouacRemovalNotice(relocation.removedRanks, relocation.trackPointIndices.size)

/** Fermer la croix ou le retour : confirmer si le travail serait perdu (création : un point posé ; modification : une modification réelle). */
fun needsQuitConfirmation(isEditing: Boolean, pointCount: Int, modified: Boolean): Boolean =
    if (isEditing) modified else pointCount > 0

/**
 * Ce que l'écran de création remet à la Planification en mode modification. [fromSession] (lot D3) :
 * la modification est partie de la trace ouverte et non de la ligne de la banque : sans écriture,
 * la session reste telle quelle et n'est pas relue depuis la banque.
 */
data class EditedRouteRequest(val bankedId: String, val write: EditedRouteWrite?, val fromSession: Boolean = false)

/** L'écriture à faire ; absente ([EditedRouteRequest.write] nul) quand rien n'a changé. */
data class EditedRouteWrite(val name: String, val track: HikeTrack, val bivouacTrackPointIndices: List<Int>)
