package com.bivouac.app.route

import com.bivouac.app.data.model.HikeTrack

/**
 * RIC-23 : un parcours terminé à l'écran de création, remis à la Planification : la trace assemblée
 * et le nom saisi au dialogue. Même rôle que `DuplicatePlanRequest` pour la duplication : une boîte
 * aux lettres tenue par MainActivity, consommée une seule fois par GpxImportScreen, qui appelle
 * `GpxImportViewModel.openCreatedRoute`.
 */
data class CreatedRouteRequest(val track: HikeTrack, val name: String)
