package com.bivouac.app.ui.gpximport

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * RIC-23 (lot P1) : le curseur du profil d'altitude en Planification, un index de point du parcours
 * ouvert ou rien. Posé et déplacé par le profil, retiré par la croix de la bulle sur la carte.
 * Jamais enregistré ; l'écran le recrée (donc le remet à zéro) à chaque autre parcours.
 */
internal class PlanificationCursor {
    var index: Int? by mutableStateOf(null)
        private set

    fun place(trackPointIndex: Int) {
        index = trackPointIndex
    }

    fun clear() {
        index = null
    }
}
