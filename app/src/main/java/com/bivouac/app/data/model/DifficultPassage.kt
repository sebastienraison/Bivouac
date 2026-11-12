package com.bivouac.app.data.model

/**
 * RIC-258 (RIC-23, lot R1a) : un passage difficile, une suite de voies de cote SAC 4 ou plus
 * (`alpine_hiking` et au-delà) sur un tronçon calculé par BRouter.
 *
 * - [startIndex], [endIndex] : indices, dans la liste de points qui le porte (le tronçon, ou la
 *   trace entière dans [HikeTrack.difficultPassages]), du point où il commence et de celui où il
 *   finit ;
 * - [sac] : la cote la plus haute de la suite, de 4 à 6 ;
 * - [lengthMeters] : sa longueur, somme des distances des voies qui le composent.
 */
data class DifficultPassage(
    val startIndex: Int,
    val endIndex: Int,
    val sac: Int,
    val lengthMeters: Double,
) {
    /** Valide pour une liste de [pointCount] points : fin après le début, dans la liste, cote de 4 à 6, longueur finie et positive ou nulle. */
    fun isValidFor(pointCount: Int): Boolean =
        startIndex >= 0 && endIndex > startIndex && endIndex < pointCount &&
            sac in MIN_SAC..MAX_SAC && lengthMeters.isFinite() && lengthMeters >= 0.0

    /** Le même passage décalé de [delta] points. */
    fun shifted(delta: Int): DifficultPassage = copy(startIndex = startIndex + delta, endIndex = endIndex + delta)

    companion object {
        const val MIN_SAC = 4
        const val MAX_SAC = 6

        /**
         * [passages] triés par début, ceux qui sont invalides pour [pointCount] points écartés un à un,
         * et, quand deux commencent au même point, le second (le fichier ne porte qu'un passage par
         * point). Jamais d'exception.
         */
        fun validated(passages: List<DifficultPassage>, pointCount: Int): List<DifficultPassage> {
            val seen = HashSet<Int>()
            return passages
                .filter { it.isValidFor(pointCount) }
                .filter { seen.add(it.startIndex) }
                .sortedBy { it.startIndex }
        }
    }
}
