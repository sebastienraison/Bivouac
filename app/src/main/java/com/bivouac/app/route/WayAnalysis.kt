package com.bivouac.app.route

import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.TrackPoint
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * RIC-258 (lot R1a) : ce que disent les `messages` d'un tronçon calculé, mesuré voie par voie.
 *
 * Longueurs en mètres, somme des `Distance` des lignes de `messages` (pas la longueur du tracé : leur
 * rapport médian est de 1,001, établi sur 3 398 réponses réelles). [roadMeters] : tout ce qui n'est
 * ni sentier ni piste, clé `highway` absente comprise. [markedMeters] : voies portant une étiquette
 * `route_hiking_*` ou `route_foot_*`. [maxSac] : la cote la plus haute (0 à 6).
 */
data class LegMeasures(
    val lengthMeters: Double,
    val trailMeters: Double,
    val trackMeters: Double,
    val roadMeters: Double,
    val markedMeters: Double,
    val maxSac: Int,
)

/** RIC-258 (lot R1a) : les mesures d'un tronçon et ses passages difficiles (indices dans ses points). */
data class LegWays(val measures: LegMeasures, val difficult: List<DifficultPassage>)

/**
 * RIC-258 (lot R1a) : lit les `messages` de BRouter. Définitions reprises du banc d'essai de la
 * revectorisation, telles quelles :
 * - sentier : `highway` parmi `path`, `footway`, `steps`, `bridleway` ; piste : `track` ; route : tout
 *   le reste ;
 * - balisé : une clé commençant par `route_hiking_` ou `route_foot_` ;
 * - cote : rang de `sac_scale` (`hiking` 1, `mountain_hiking` 2, `demanding_mountain_hiking` 3,
 *   `alpine_hiking` 4, `demanding_alpine_hiking` 5, `difficult_alpine_hiking` 6 ; autre valeur ou
 *   absence : 0).
 */
internal object WayAnalysis {

    private val SAC_NAMES = listOf(
        "hiking", "mountain_hiking", "demanding_mountain_hiking",
        "alpine_hiking", "demanding_alpine_hiking", "difficult_alpine_hiking",
    )
    private val TRAIL_HIGHWAYS = setOf("path", "footway", "steps", "bridleway")
    private val WHITESPACE = Regex("\\s+")

    /** `clé=valeur` séparés par des espaces ; un mot sans `=` devient une clé de valeur vide. */
    fun parseTags(text: String): Map<String, String> {
        val tags = LinkedHashMap<String, String>()
        for (token in text.trim().split(WHITESPACE)) {
            if (token.isEmpty()) continue
            val eq = token.indexOf('=')
            if (eq < 0) tags[token] = "" else if (eq > 0) tags[token.substring(0, eq)] = token.substring(eq + 1)
        }
        return tags
    }

    fun sacRank(value: String?): Int = if (value == null) 0 else SAC_NAMES.indexOf(value) + 1

    private fun isMarked(tags: Map<String, String>) = tags.keys.any { it.startsWith("route_hiking_") || it.startsWith("route_foot_") }

    /** Un passage en cours de lecture : début connu ou non, fin de la dernière ligne vue. */
    private class Run(val start: Int?, var end: Int?, var maxSac: Int, var length: Double)

    /**
     * Les mesures et les passages de [rows] (en-tête en première ligne, colonnes repérées par leur
     * nom) pour le tronçon de géométrie [points] ; null si l'en-tête n'a pas `Distance` et `WayTags`
     * (ou s'il n'y a pas de ligne) : le tronçon est alors rendu sans information de voies.
     *
     * **Passages** : toute suite de lignes consécutives de cote 4 ou plus forme UN passage, de cote la
     * plus haute de la suite, de longueur la somme des `Distance`. Chaque ligne décrit une suite de
     * voies dont `Longitude` et `Latitude` (micro-degrés entiers) sont la position de la FIN : le début
     * d'un passage est la fin de la ligne qui précède (le premier point du tronçon pour la première
     * ligne), sa fin est la fin de sa dernière ligne. Ces positions sont des nœuds du tracé : on les
     * retrouve dans [points] par égalité à 6 décimales, en avançant dans l'ordre (un tracé qui repasse
     * par un nœud n'est jamais confondu avec son premier passage). Quand une position ne se retrouve
     * pas (colonnes de position absentes, texte non entier, nœud absent des points), la ligne n'a pas
     * d'indice : le passage dont le début ou la fin en dépend est écarté, les autres sont gardés, et
     * rien ne fait échouer le tronçon. Un passage de début et de fin sur le même point n'est pas gardé.
     */
    fun analyse(rows: List<List<String>>, points: List<TrackPoint>): LegWays? {
        if (rows.size < 2) return null
        val header = rows[0].map { it.trim() }
        val iDistance = header.indexOf("Distance")
        val iTags = header.indexOf("WayTags")
        if (iDistance < 0 || iTags < 0) return null
        val iLon = header.indexOf("Longitude")
        val iLat = header.indexOf("Latitude")
        val width = max(iDistance, iTags)

        var length = 0.0
        var trail = 0.0
        var track = 0.0
        var road = 0.0
        var marked = 0.0
        var maxSac = 0
        val passages = ArrayList<DifficultPassage>()
        var run: Run? = null
        var cursor = 0
        var previousEnd: Int? = 0 // le début de la première ligne est le premier point du tronçon

        fun close() {
            val r = run ?: return
            run = null
            val start = r.start
            val end = r.end
            if (start != null && end != null && end > start && r.maxSac >= DifficultPassage.MIN_SAC) {
                passages += DifficultPassage(start, end, r.maxSac, r.length)
            }
        }

        for (r in rows.subList(1, rows.size)) {
            if (r.size <= width) continue
            val d = r[iDistance].trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
            val tags = parseTags(r[iTags])
            val rank = sacRank(tags["sac_scale"])
            val highway = tags["highway"]
            length += d
            when {
                highway != null && highway in TRAIL_HIGHWAYS -> trail += d
                highway == "track" -> track += d
                else -> road += d
            }
            if (isMarked(tags)) marked += d
            if (d > 0 && rank > maxSac) maxSac = rank

            val end = if (iLon >= 0 && iLat >= 0 && r.size > max(iLon, iLat)) findNode(points, cursor, r[iLon], r[iLat]) else null
            if (end != null) cursor = end

            if (rank >= DifficultPassage.MIN_SAC) {
                val open = run ?: Run(previousEnd, null, 0, 0.0).also { run = it }
                open.end = end
                open.length += d
                if (d > 0 && rank > open.maxSac) open.maxSac = rank
            } else {
                close()
            }
            previousEnd = end
        }
        close()
        return LegWays(LegMeasures(length, trail, track, road, marked, maxSac), passages)
    }

    /** Premier indice de [points], à partir de [from], dont la position à 6 décimales est celle de la ligne ; null sinon. */
    private fun findNode(points: List<TrackPoint>, from: Int, lonText: String, latText: String): Int? {
        val lon = lonText.trim().toLongOrNull() ?: return null
        val lat = latText.trim().toLongOrNull() ?: return null
        for (i in from until points.size) {
            val p = points[i]
            if ((p.longitude * MICRO).roundToLong() == lon && (p.latitude * MICRO).roundToLong() == lat) return i
        }
        return null
    }

    private const val MICRO = 1_000_000.0
}
