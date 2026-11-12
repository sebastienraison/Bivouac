package com.bivouac.app.ui.route

import com.bivouac.app.data.prefs.SavedMapPosition

/** RIC-23 (lot O) : la vue de la carte de la banque au tap sur « Créer un parcours », et si elle a bougé. */
data class BankMapView(val position: SavedMapPosition, val moved: Boolean)

/**
 * RIC-23 (lot O) : la position sur laquelle l'écran de création s'ouvre.
 *
 * Depuis la banque de la Planification, carte visible ET déplacée ou zoomée par l'utilisateur
 * ([bankMoved]), la création s'ouvre sur cette vue ([bankView]). Sinon (carte restée sur sa vue par
 * défaut, écran vide sans carte donc [bankView] nul) : la règle Q48, la dernière position de création
 * ([lastCreation]), ou null au tout premier usage (cadrage par défaut de HikeMapView).
 */
internal fun creationOpeningPosition(
    bankView: SavedMapPosition?,
    bankMoved: Boolean,
    lastCreation: SavedMapPosition?,
): SavedMapPosition? = if (bankView != null && bankMoved) bankView else lastCreation
