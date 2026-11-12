package com.bivouac.app.ui.map

import com.bivouac.app.data.prefs.SavedMapPosition
import kotlin.math.abs

/**
 * RIC-23 (lot O) : relève la vue d'une [HikeMapView] pour que l'appelant la lise au moment d'un tap
 * (Planification : « Créer un parcours » ouvre la création sur la zone regardée). Non observable : rien
 * ne se recompose quand la vue change.
 *
 * « Déplacée » = la vue courante diffère de la vue relevée à la première mise en page de la carte (celle
 * que donnent le centre et le zoom par défaut). Comparer à une référence mesurée de la même façon évite
 * de dépendre d'arrondis en pixels, qu'une comparaison avec les constantes par défaut subirait.
 */
class MapViewportReporter {
    var current: SavedMapPosition? = null
        private set
    private var baseline: SavedMapPosition? = null

    /** Première mise en page d'une nouvelle carte : la vue du moment devient la référence. */
    fun onFirstLayout(position: SavedMapPosition) {
        baseline = position
        current = position
    }

    fun onViewChanged(position: SavedMapPosition) {
        current = position
    }

    val moved: Boolean
        get() {
            val c = current ?: return false
            val b = baseline ?: return false
            return abs(c.latitude - b.latitude) > EPSILON_DEGREES ||
                abs(c.longitude - b.longitude) > EPSILON_DEGREES ||
                abs(c.zoom - b.zoom) > EPSILON_ZOOM
        }

    private companion object {
        const val EPSILON_DEGREES = 1e-7
        const val EPSILON_ZOOM = 1e-4
    }
}
