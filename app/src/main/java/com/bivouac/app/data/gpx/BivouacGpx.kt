package com.bivouac.app.data.gpx

import android.util.Xml
import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.RouteAnchor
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
 *     <extensions><bivouac:anchor lat=".." lon=".." next="trail|straight"/></extensions>
 *   </trkpt>
 * ```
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

    /** Lot F2 : marqueur « altitudes du modèle de terrain », sous `<metadata><extensions>`. */
    const val ELEVATION = "elevation"
    const val ELEVATION_SOURCE_ATTRIBUTE = "source"
    const val ELEVATION_SOURCE_COPERNICUS = "copernicus-glo30"

    private const val NEXT_TRAIL = "trail"
    private const val NEXT_STRAIGHT = "straight"

    fun nextValue(next: AnchorNext): String = when (next) {
        AnchorNext.TRAIL -> NEXT_TRAIL
        AnchorNext.STRAIGHT -> NEXT_STRAIGHT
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
    )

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
    fun readAnchorMarks(xml: String): List<AnchorMark> {
        if (!xml.contains(NAMESPACE) || xml.contains("<!DOCTYPE")) return emptyList()
        return try {
            parseMarks(xml) ?: emptyList()
        } catch (e: Exception) {
            // XmlPullParserException, IOException, ou toute erreur du lecteur sur un fichier forgé.
            emptyList()
        }
    }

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
            RouteAnchor(mark.trkptIndex, mark.latitude, mark.longitude, mark.next)
        }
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

    /** Null dès qu'une marque est illisible. */
    private fun parseMarks(xml: String): List<AnchorMark>? {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))
        val marks = ArrayList<AnchorMark>()
        // Noms locaux des éléments ouverts ; seuls les six premiers niveaux comptent.
        val path = ArrayList<String>()
        var trkptCount = 0
        var trkptIndex = -1
        var trkptLatitude: Double? = null
        var trkptLongitude: Double? = null
        var trkptMarked = false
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
                    } else if (isAnchorOfTrackPoint(path) && parser.namespace == NAMESPACE) {
                        if (trkptMarked) return null
                        trkptMarked = true
                        marks += readMark(parser, trkptIndex, trkptLatitude, trkptLongitude) ?: return null
                    }
                }
                XmlPullParser.END_TAG -> path.removeAt(path.lastIndex)
            }
            event = parser.next()
        }
        return marks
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
        return AnchorMark(index, trkptLatitude, trkptLongitude, latitude, longitude, next)
    }

    // gpx > trk > trkseg > trkpt : les seuls points que jpx met dans la liste des points de trace.
    private fun isTrackPoint(path: List<String>): Boolean =
        path.size == 4 && path[0] == "gpx" && path[1] == "trk" && path[2] == "trkseg" && path[3] == "trkpt"

    // gpx > trk > trkseg > trkpt > extensions > anchor ; l'espace de noms est vérifié à part.
    private fun isAnchorOfTrackPoint(path: List<String>): Boolean =
        path.size == 6 && isTrackPoint(path.subList(0, 4)) && path[4] == "extensions" && path[5] == ANCHOR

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
