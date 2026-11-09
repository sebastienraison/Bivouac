package com.bivouac.app.route

import com.bivouac.app.data.model.HikeTrack

/**
 * RIC-23 : un parcours terminé à l'écran de création, remis à la Planification : la trace assemblée
 * et le nom saisi au dialogue. Même rôle que `DuplicatePlanRequest` pour la duplication : une boîte
 * aux lettres tenue par MainActivity, consommée une seule fois par GpxImportScreen, qui appelle
 * `GpxImportViewModel.openCreatedRoute`.
 *
 * Lot G2 : [bivouacTrackPointIndices], les bivouacs de la trace d'origine replacés sur le résultat
 * d'une revectorisation (indices dans [track]) ; vide pour un parcours créé.
 */
data class CreatedRouteRequest(val track: HikeTrack, val name: String, val bivouacTrackPointIndices: List<Int> = emptyList())
