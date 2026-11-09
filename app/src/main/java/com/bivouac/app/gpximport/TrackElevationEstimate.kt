package com.bivouac.app.gpximport

import com.bivouac.app.data.elevation.ElevationModel
import com.bivouac.app.data.elevation.GeoPosition
import com.bivouac.app.data.model.HikeTrack

/** RIC-23 (lot F2) : comment la trace actuellement ouverte en Planification y est arrivée. */
internal enum class TrackLoadOrigin { IMPORTED_FILE, CREATED_ROUTE, BANK_ENTRY, RESTORED_SESSION }

/**
 * RIC-23 (lot F2, décision 1 du 09/11) : faut-il PROPOSER l'estimation d'altitude à l'utilisateur
 * quand une trace vient d'être chargée ? Oui pour un fichier importé seulement ([TrackLoadOrigin.IMPORTED_FILE]),
 * sans altitude exploitable ([elevationUsable] faux : critère de `ElevationAvailability`) et
 * l'interrupteur des fonctions non libres actif. Pas pour un parcours créé dans l'app, une entrée
 * de la banque ou une session restaurée : le chemin du « plus tard » est l'entrée du menu ⋮.
 */
internal fun shouldOfferElevationEstimate(
    elevationUsable: Boolean,
    nonFreeFeaturesDisabled: Boolean,
    origin: TrackLoadOrigin,
): Boolean = origin == TrackLoadOrigin.IMPORTED_FILE && !elevationUsable && !nonFreeFeaturesDisabled

/** RIC-23 (lot F2) : issue d'une estimation d'altitude. */
internal sealed interface ElevationEstimate {
    /** La trace recopiée, tous ses points à l'altitude du modèle, marqueur posé. */
    class Done(val track: HikeTrack) : ElevationEstimate

    /** Le modèle n'a pas pu répondre pour tous les points : la trace reste telle quelle. */
    data object Unavailable : ElevationEstimate

    /** L'interrupteur des fonctions non libres est coupé : le modèle n'a pas été consulté. */
    data object Disabled : ElevationEstimate
}

/**
 * RIC-23 (lot F2) : demande au modèle de terrain l'altitude de TOUS les points de [track], en un
 * appel par lot. Un seul point sans réponse (`null`), ou un résultat de mauvaise taille, et rien
 * n'est appliqué : [ElevationEstimate.Unavailable]. [modelEnabled] est lu à l'instant de l'appel
 * (jamais mis en cache) ; faux, le modèle n'est pas consulté.
 */
internal suspend fun estimateTrackElevation(
    track: HikeTrack,
    model: ElevationModel,
    modelEnabled: suspend () -> Boolean,
): ElevationEstimate {
    if (!modelEnabled()) return ElevationEstimate.Disabled
    val elevations = model.elevationsAt(track.points.map { GeoPosition(it.latitude, it.longitude) })
    if (elevations.size != track.points.size || elevations.any { it == null }) return ElevationEstimate.Unavailable
    val points = track.points.mapIndexed { i, p -> p.copy(elevationMeters = elevations[i]) }
    return ElevationEstimate.Done(track.copy(points = points, elevationEstimated = true))
}
