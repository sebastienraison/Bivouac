package com.bivouac.app.route.revec

import android.content.Context
import com.bivouac.app.data.db.SavedTrackRepository
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.route.BivouacRelocation
import com.bivouac.app.route.BivouacRelocator
import com.bivouac.app.route.EditSaveDecision
import com.bivouac.app.route.EditSavePlan
import com.bivouac.app.route.RouteDraft
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * RIC-23 (lot G2) : le troisième mode d'entrée de l'écran de création, « résultat » d'une
 * revectorisation. Le brouillon vient du moteur (RevecResult.Done.toDraft), la trace d'origine et
 * ses bivouacs viennent de la SESSION de Planification sur le disque, écrite avant l'ouverture de
 * l'écran : c'est ce qui les fait survivre à la mort du processus.
 */

/**
 * La trace ouverte en Planification au moment de la revectorisation : son nom (null si elle n'en a
 * pas), son tracé (dessiné en gris sous les tronçons) et ses bivouacs, par indice dans ce tracé.
 */
class RevecOrigin(val name: String?, val track: HikeTrack, val bivouacIndices: List<Int>)

/** D'où vient la trace d'origine ; faux dans les tests. */
fun interface RevecOriginSource {
    /** Null s'il n'y a pas de session. Lève si son fichier est illisible. */
    suspend fun open(): RevecOrigin?
}

/** La session de Planification telle qu'elle est sur le disque, quelle que soit son entrée de la banque. */
internal fun revecOriginOf(session: SavedTrackRepository.RestoredSession?): RevecOrigin? =
    session?.let { RevecOrigin(it.track.name, it.track, it.bivouacPoints.map { b -> b.trackPointIndex }) }

internal class SessionRevecOriginSource(context: Context) : RevecOriginSource {
    private val repository = SavedTrackRepository(context)

    override suspend fun open(): RevecOrigin? = withContext(Dispatchers.IO) { revecOriginOf(repository.loadLast()) }
}

/**
 * Ce que le bilan affiche une fois à l'ouverture du résultat : le nombre de tronçons droits et leur
 * part de la longueur d'origine, en %. Assez petit pour tenir dans le SavedStateHandle.
 */
data class RevecSummaryLine(val straightLegCount: Int, val straightSharePercent: Double) {
    /** Aucun tronçon droit : le texte « toute la trace suit des sentiers connus ». */
    val isNone: Boolean get() = straightLegCount == 0

    /** La part arrondie à l'entier, telle qu'affichée (sans décimale). */
    val roundedSharePercent: Int get() = straightSharePercent.roundToInt()

    companion object {
        fun of(summary: RevecSummary) = RevecSummaryLine(summary.straightLegCount, summary.straightSharePercent)
    }
}

/**
 * « Enregistrer » en mode résultat, fonction pure. Aucune base de comparaison : tout enregistrement
 * est réel, il n'y a jamais d'[EditSaveDecision.Unchanged]. La trace porte [name] tel que saisi (la
 * Planification le normalise, comme pour un parcours créé) ; les bivouacs de [origin] sont replacés
 * sur elle par [BivouacRelocator]. Sans trace d'origine lisible, aucun bivouac à replacer.
 */
fun decideRevecSave(draft: RouteDraft, origin: RevecOrigin?, name: String): EditSaveDecision {
    if (!draft.isComplete) return EditSaveDecision.NotReady
    val track = draft.toHikeTrack(name) ?: return EditSaveDecision.NotReady
    val relocation = if (origin == null) {
        BivouacRelocation(emptyList(), emptyList())
    } else {
        BivouacRelocator.relocate(origin.track, origin.bivouacIndices, track)
    }
    val plan = EditSavePlan(track, relocation)
    return if (relocation.removedRanks.isEmpty()) EditSaveDecision.Write(plan) else EditSaveDecision.Confirm(plan)
}
