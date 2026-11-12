package com.bivouac.app.data.gpx

import android.util.Xml
import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import java.io.StringReader
import org.xmlpull.v1.XmlPullParser

/**
 * RIC-23 : les marques Bivouac d'un fichier GPX, c'est-à-dire les points d'appui d'un parcours créé
 * dans l'app (spike du 07/11, forme A) :
 *
 * ```
 * <gpx ... xmlns:bivouac="https://bivouac.rseb.net/gpx/1">
 *   ...
 *   <trkpt lat=".." lon="..">
 *     <ele>..</ele>
 *     <extensions><bivouac:anchor lat=".." lon=".." next="trail|straight" variant="marked"/></extensions>
 *   </trkpt>
 * ```
 *
 * RIC-258 (lot R1a) : `variant` (`marked`, `avoid-roads`, `shortest`) est l'itinéraire du tronçon qui
 * suit le point d'appui ; absent, ou de valeur inconnue, c'est Classique, et rien n'est écrit pour un
 * tronçon Classique ou droit. Un passage difficile (cote SAC 4 à 6) se pose sur le point où il commence,
 * à côté de l'éventuel point d'appui :
 *
 * ```
 * <extensions>
 *   <bivouac:anchor .../>
 *   <bivouac:difficult sac="4" length="350" span="12"/>
 * </extensions>
 * ```
 *
 * `length` en mètres entiers, `span` : nombre de points entre le début et la fin du passage (au moins 1).
 *
 * `lat` et `lon` de l'ancre : la position du point d'appui, recalée sur le point d'accroche quand un
 * tronçon routé la touche, posée sinon (lot H, voir [RouteAnchor]) ; le format ne change pas.
 *
 * Écrites par [GpxWriter]. Lues ici avec le lecteur XML natif d'Android, AVANT que
 * [stripExtensionsBlocks] ne retire tous les `<extensions>` pour jpx (qui plante sur Android en les
 * lisant) : jpx ne voit toujours aucune extension.
 */
internal object BivouacGpx {

    /** Identifie les marques ; le préfixe, lui, n'est qu'une convention d'écriture. */
    const val NAMESPACE = "https://bivouac.rseb.net/gpx/1"
    const val PREFIX = "bivouac"
    const val ANCHOR = "anchor"

    /** RIC-258 (lot R1a) : un passage difficile, sur le point où il commence. */
    const val DIFFICULT = "difficult"

    /** Lot F2 : marqueur « altitudes du modèle de terrain », sous `<metadata><extensions>`. */
    const val ELEVATION = "elevation"
    const val ELEVATION_SOURCE_ATTRIBUTE = "source"
    const val ELEVATION_SOURCE_COPERNICUS = "copernicus-glo30"

    private const val NEXT_TRAIL = "trail"
    private const val NEXT_STRAIGHT = "straight"
    private const val VARIANT_MARKED = "marked"
    private const val VARIANT_AVOID_ROADS = "avoid-roads"
    private const val VARIANT_SHORTEST = "shortest"

    fun nextValue(next: AnchorNext): String = when (next) {
        AnchorNext.TRAIL -> NEXT_TRAIL
        AnchorNext.STRAIGHT -> NEXT_STRAIGHT
    }

    /** Valeur de l'attribut `variant`, null pour Classique (rien n'est écrit). */
    fun variantValue(variant: RouteVariant): String? = when (variant) {
        RouteVariant.CLASSIC -> null
        RouteVariant.MARKED -> VARIANT_MARKED
        RouteVariant.AVOID_ROADS -> VARIANT_AVOID_ROADS
        RouteVariant.SHORTEST -> VARIANT_SHORTEST
    }

    // Absent ou inconnu : Classique. Une valeur inconnue ne rend jamais les points d'appui illisibles.
    private fun variantOf(value: String?): RouteVariant = when (value?.trim()) {
        VARIANT_MARKED -> RouteVariant.MARKED
        VARIANT_AVOID_ROADS -> RouteVariant.AVOID_ROADS
        VARIANT_SHORTEST -> RouteVariant.SHORTEST
        else -> RouteVariant.CLASSIC
    }

    /**
     * Une marque lue : [trkptIndex] est le rang du `<trkpt>` qui la porte parmi tous ceux du
     * document (toutes les traces, tous les segments, dans l'ordre), [trkptLatitude] et
     * [trkptLongitude] ses coordonnées, pour vérifier que jpx a rendu le même point à ce rang.
     */
    data class AnchorMark(
        val trkptIndex: Int,
        val trkptLatitude: Double,
        val trkptLongitude: Double,
        val latitude: Double,
        val longitude: Double,
        val next: AnchorNext?,
        val variant: RouteVariant = RouteVariant.CLASSIC,
    )

    /**
     * RIC-258 (lot R1a) : un passage difficile lu. [trkptIndex], [trkptLatitude], [trkptLongitude] :
     * le `<trkpt>` qui le porte, comme [AnchorMark] ; [span] : indice de fin moins indice de début.
     */
    data class DifficultMark(
        val trkptIndex: Int,
        val trkptLatitude: Double,
        val trkptLongitude: Double,
        val sac: Int,
        val length: Int,
        val span: Int,
    )

    /** Ce qu'un seul passage sur le document a rendu : les marques de points d'appui et de passages. */
    data class Marks(val anchors: List<AnchorMark>, val difficult: List<DifficultMark>)

    /**
     * Les marques de [xml], dans l'ordre du document ; liste vide s'il n'y en a pas ou si une seule
     * est illisible (attribut absent ou invalide, deux marques sur un même point, XML malformé) :
     * une marque illisible rend une trace ordinaire, jamais un échec d'import. Jamais d'exception.
     *
     * Temps linéaire, un seul passage. Le fichier n'est même pas parcouru s'il ne contient pas
     * l'URI de l'espace de noms (cas de tout GPX qui ne vient pas de Bivouac), ni s'il déclare un
     * DOCTYPE (jamais écrit par Bivouac ; refusé pour ne pas dépendre de la gestion des entités du
     * lecteur sur un fichier forgé).
     */
    fun readAnchorMarks(xml: String): List<AnchorMark> = readMarks(xml).anchors

    /**
     * RIC-258 (lot R1a) : les points d'appui ET les passages difficiles de [xml], en un seul passage. Les
     * points d'appui gardent leurs règles (une marque illisible, ou deux sur un même point : aucun point
     * d'appui) ; un passage illisible, ou un second passage sur un même point, est ignoré seul, sans
     * toucher aux points d'appui ni aux autres passages. XML malformé : rien du tout. Mêmes gardes
     * (espace de noms présent, pas de DOCTYPE), jamais d'exception.
     */
    fun readMarks(xml: String): Marks {
        if (!xml.contains(NAMESPACE) || xml.contains("<!DOCTYPE")) return EMPTY_MARKS
        return try {
            parseMarks(xml)
        } catch (e: Exception) {
            // XmlPullParserException, IOException, ou toute erreur du lecteur sur un fichier forgé.
            EMPTY_MARKS
        }
    }

    private val EMPTY_MARKS = Marks(emptyList(), emptyList())

    /**
     * Les points d'appui que portent [marks] sur [points] (la liste rendue par jpx), ou null s'il
     * n'y en a pas ou si une seule marque ne tombe pas sur le point attendu : rang hors de la liste,
     * ou latitude/longitude différentes (jpx en mode LENIENT peut écarter un point invalide, ce qui
     * décale tous les rangs suivants). Les invariants sont contrôlés ensuite par [HikeTrack].
     */
    fun anchorsOn(marks: List<AnchorMark>, points: List<TrackPoint>): List<RouteAnchor>? {
        if (marks.isEmpty()) return null
        return marks.map { mark ->
            val point = points.getOrNull(mark.trkptIndex) ?: return null
            if (point.latitude != mark.trkptLatitude || point.longitude != mark.trkptLongitude) return null
            RouteAnchor(mark.trkptIndex, mark.latitude, mark.longitude, mark.next, mark.variant)
        }
    }

    /**
     * RIC-258 (lot R1a) : les passages difficiles que portent [marks] sur [points], dans l'ordre. Une
     * marque dont le `<trkpt>` n'est pas, au rang et aux coordonnées attendus, un point de [points]
     * (jpx en mode LENIENT peut écarter un point invalide, ce qui décale tous les rangs suivants) rend
     * AUCUN passage : les indices ne sont plus sûrs. Les invariants (fin dans la trace) sont contrôlés
     * ensuite par [com.bivouac.app.data.model.HikeTrack].
     */
    fun difficultOn(marks: List<DifficultMark>, points: List<TrackPoint>): List<DifficultPassage> =
        marks.map { mark ->
            val point = points.getOrNull(mark.trkptIndex) ?: return emptyList()
            if (point.latitude != mark.trkptLatitude || point.longitude != mark.trkptLongitude) return emptyList()
            DifficultPassage(mark.trkptIndex, mark.trkptIndex + mark.span, mark.sac, mark.length.toDouble())
        }

    /**
     * Lot F2 : [xml] porte-t-il `<gpx><metadata><extensions><bivouac:elevation source="copernicus-glo30"/>` ?
     * À lire sur le texte brut, avant [stripExtensionsBlocks], comme les points d'appui ; mêmes
     * gardes (espace de noms présent, pas de DOCTYPE), et jamais d'exception : faux au moindre doute.
     */
    fun readElevationEstimated(xml: String): Boolean {
        if (!xml.contains(NAMESPACE) || xml.contains("<!DOCTYPE")) return false
        return try {
            parseElevationMarker(xml)
        } catch (e: Exception) {
            false
        }
    }

    private fun parseElevationMarker(xml: String): Boolean {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))
        val path = ArrayList<String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    path.add(parser.name)
                    if (path.size == 4 && path[0] == "gpx" && path[1] == "metadata" && path[2] == "extensions" &&
                        path[3] == ELEVATION && parser.namespace == NAMESPACE &&
                        plainAttribute(parser, ELEVATION_SOURCE_ATTRIBUTE)?.trim() == ELEVATION_SOURCE_COPERNICUS
                    ) {
                        return true
                    }
                    // `<trk>` vient après `<metadata>` (GPX 1.1) : inutile d'aller plus loin.
                    if (path.size == 2 && path[1] == "trk") return false
                }
                XmlPullParser.END_TAG -> path.removeAt(path.lastIndex)
            }
            event = parser.next()
        }
        return false
    }

    /** Les marques d'un document ; les points d'appui sont vidés d'un bloc dès que l'un est illisible. */
    private fun parseMarks(xml: String): Marks {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))
        val anchors = ArrayList<AnchorMark>()
        val difficult = ArrayList<DifficultMark>()
        var anchorsReadable = true
        // Noms locaux des éléments ouverts ; seuls les six premiers niveaux comptent.
        val path = ArrayList<String>()
        var trkptCount = 0
        var trkptIndex = -1
        var trkptLatitude: Double? = null
        var trkptLongitude: Double? = null
        var trkptMarked = false
        var trkptDifficult = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    path.add(parser.name)
                    if (isTrackPoint(path)) {
                        trkptIndex = trkptCount++
                        trkptLatitude = plainAttribute(parser, "lat")?.trim()?.toDoubleOrNull()
                        trkptLongitude = plainAttribute(parser, "lon")?.trim()?.toDoubleOrNull()
                        trkptMarked = false
                        trkptDifficult = false
                    } else if (isExtensionChildOfTrackPoint(path, ANCHOR) && parser.namespace == NAMESPACE) {
                        if (trkptMarked) {
                            anchorsReadable = false
                        } else {
                            trkptMarked = true
                            val mark = readMark(parser, trkptIndex, trkptLatitude, trkptLongitude)
                            if (mark == null) anchorsReadable = false else anchors += mark
                        }
                    } else if (isExtensionChildOfTrackPoint(path, DIFFICULT) && parser.namespace == NAMESPACE && !trkptDifficult) {
                        // Un passage illisible est ignoré seul ; le second d'un même point l'est aussi.
                        readDifficult(parser, trkptIndex, trkptLatitude, trkptLongitude)?.let {
                            trkptDifficult = true
                            difficult += it
                        }
                    }
                }
                XmlPullParser.END_TAG -> path.removeAt(path.lastIndex)
            }
            event = parser.next()
        }
        return Marks(if (anchorsReadable) anchors else emptyList(), difficult)
    }

    /** Un passage lu, ou null s'il est illisible : cote hors de 4 à 6, longueur ou étendue non entière, étendue nulle. */
    private fun readDifficult(parser: XmlPullParser, index: Int, trkptLatitude: Double?, trkptLongitude: Double?): DifficultMark? {
        if (trkptLatitude == null || trkptLongitude == null) return null
        val sac = plainAttribute(parser, "sac")?.trim()?.toIntOrNull() ?: return null
        val length = plainAttribute(parser, "length")?.trim()?.toIntOrNull() ?: return null
        val span = plainAttribute(parser, "span")?.trim()?.toIntOrNull() ?: return null
        if (sac !in DifficultPassage.MIN_SAC..DifficultPassage.MAX_SAC || length < 0 || span < 1) return null
        return DifficultMark(index, trkptLatitude, trkptLongitude, sac, length, span)
    }

    private fun readMark(parser: XmlPullParser, index: Int, trkptLatitude: Double?, trkptLongitude: Double?): AnchorMark? {
        if (trkptLatitude == null || trkptLongitude == null) return null
        val latitude = plainAttribute(parser, "lat")?.trim()?.toDoubleOrNull() ?: return null
        val longitude = plainAttribute(parser, "lon")?.trim()?.toDoubleOrNull() ?: return null
        val next = when (plainAttribute(parser, "next")?.trim()) {
            null -> null
            NEXT_TRAIL -> AnchorNext.TRAIL
            NEXT_STRAIGHT -> AnchorNext.STRAIGHT
            else -> return null
        }
        // L'itinéraire ne dit rien sur le dernier point d'appui ni sur un tronçon droit.
        val variant = if (next == AnchorNext.TRAIL) variantOf(plainAttribute(parser, "variant")) else RouteVariant.CLASSIC
        return AnchorMark(index, trkptLatitude, trkptLongitude, latitude, longitude, next, variant)
    }

    // gpx > trk > trkseg > trkpt : les seuls points que jpx met dans la liste des points de trace.
    private fun isTrackPoint(path: List<String>): Boolean =
        path.size == 4 && path[0] == "gpx" && path[1] == "trk" && path[2] == "trkseg" && path[3] == "trkpt"

    // gpx > trk > trkseg > trkpt > extensions > [name] ; l'espace de noms est vérifié à part.
    private fun isExtensionChildOfTrackPoint(path: List<String>, name: String): Boolean =
        path.size == 6 && isTrackPoint(path.subList(0, 4)) && path[4] == "extensions" && path[5] == name

    /** Attribut sans espace de noms (sans préfixe) nommé [name], ou null. */
    private fun plainAttribute(parser: XmlPullParser, name: String): String? {
        for (i in 0 until parser.attributeCount) {
            if (parser.getAttributeNamespace(i).isNullOrEmpty() && parser.getAttributeName(i) == name) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }
}
