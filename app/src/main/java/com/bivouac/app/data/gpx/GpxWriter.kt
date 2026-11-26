package com.bivouac.app.data.gpx

import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.TrackPoint
import java.math.BigDecimal

object GpxWriter {

    /**
     * Mention de la licence Copernicus WorldDEM-30 (art. 6 b, donnée adaptée), écrite dans la
     * métadonnée `copyright` d'un GPX dont les altitudes viennent du modèle de terrain (RIC-23, lot
     * F2). Une donnée, pas une ressource : le texte est celui de la licence, identique dans toutes
     * les langues.
     */
    const val COPERNICUS_COPYRIGHT_AUTHOR = // i18n-ok : texte de licence, écrit dans le fichier, jamais affiché
        "Copernicus WorldDEM-30 © DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018 " +
            "provided under COPERNICUS by the European Union and ESA; all rights reserved"
    const val COPERNICUS_LICENSE_URL = "https://spacedata.copernicus.eu/"

    /** La trace entière, points d'appui, marqueur d'altitudes Copernicus et passages difficiles compris (RIC-23). */
    fun write(track: HikeTrack, trackName: String): String =
        write(track.points, trackName, track.anchors, track.elevationEstimated, track.difficultPassages)

    /**
     * RIC-23 : [anchors] (points d'appui d'un parcours créé dans Bivouac) sont écrits seulement
     * s'ils sont valides pour [points] ([RouteAnchor.validOrNull]) : l'espace de noms
     * [BivouacGpx.NAMESPACE] est alors déclaré sur `<gpx>`, et chaque `<trkpt>` d'appui reçoit en
     * dernier enfant (ordre imposé par GPX 1.1) `<extensions><bivouac:anchor lat lon next/></extensions>`.
     * Sans point d'appui, le fichier est exactement celui d'avant RIC-23.
     *
     * Lot F2 : [elevationEstimated] ajoute `<metadata>` avant `<trk>` (GPX 1.1), avec `<copyright>`
     * (licence Copernicus) puis, dernier enfant, `<extensions><bivouac:elevation source="copernicus-glo30"/></extensions>` ;
     * l'espace de noms est alors déclaré. Faux : rien ne change.
     *
     * RIC-258 (lot R1a) : l'itinéraire d'un tronçon non Classique s'écrit sur son point d'appui
     * (`variant`), et chaque passage de [difficultPassages] valide pour [points] sur le point où il
     * commence (`<bivouac:difficult sac length span/>`, après l'éventuel point d'appui, dans le même
     * `<extensions>`). Sans passage ni itinéraire, le fichier est exactement celui d'avant ce lot.
     */
    fun write(
        points: List<TrackPoint>,
        trackName: String,
        anchors: List<RouteAnchor>? = null,
        elevationEstimated: Boolean = false,
        difficultPassages: List<DifficultPassage> = emptyList(),
    ): String {
        val valid = RouteAnchor.validOrNull(anchors, points.size)
        val anchorAt = valid?.associateBy { it.pointIndex }.orEmpty()
        val difficultAt = DifficultPassage.validated(difficultPassages, points.size).associateBy { it.startIndex }
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"Bivouac\" xmlns=\"http://www.topografix.com/GPX/1/1\"")
        if (valid != null || elevationEstimated || difficultAt.isNotEmpty()) {
            sb.append(" xmlns:").append(BivouacGpx.PREFIX).append("=\"").append(BivouacGpx.NAMESPACE).append('"')
        }
        sb.append(">\n")
        if (elevationEstimated) appendElevationMetadata(sb)
        sb.append("  <trk>\n")
        sb.append("    <name>").append(escapeXml(trackName)).append("</name>\n")
        sb.append("    <trkseg>\n")
        for ((index, point) in points.withIndex()) {
            sb.append("      <trkpt lat=\"").append(point.latitude).append("\" lon=\"").append(point.longitude).append("\">\n")
            point.elevationMeters?.let { sb.append("        <ele>").append(it).append("</ele>\n") }
            point.time?.let { sb.append("        <time>").append(it).append("</time>\n") }
            appendExtensions(sb, anchorAt[index], difficultAt[index])
            sb.append("      </trkpt>\n")
        }
        sb.append("    </trkseg>\n")
        sb.append("  </trk>\n")
        sb.append("</gpx>\n")
        return sb.toString()
    }

    private fun appendElevationMetadata(sb: StringBuilder) {
        sb.append("  <metadata>\n")
        sb.append("    <copyright author=\"").append(escapeXml(COPERNICUS_COPYRIGHT_AUTHOR)).append("\">\n")
        sb.append("      <license>").append(escapeXml(COPERNICUS_LICENSE_URL)).append("</license>\n")
        sb.append("    </copyright>\n")
        sb.append("    <extensions><").append(BivouacGpx.PREFIX).append(':').append(BivouacGpx.ELEVATION)
        sb.append(' ').append(BivouacGpx.ELEVATION_SOURCE_ATTRIBUTE).append("=\"")
        sb.append(BivouacGpx.ELEVATION_SOURCE_COPERNICUS).append("\"/></extensions>\n")
        sb.append("  </metadata>\n")
    }

    private fun appendExtensions(sb: StringBuilder, anchor: RouteAnchor?, passage: DifficultPassage?) {
        if (anchor == null && passage == null) return
        sb.append("        <extensions>")
        anchor?.let { appendAnchor(sb, it) }
        passage?.let { appendDifficult(sb, it) }
        sb.append("</extensions>\n")
    }

    private fun appendAnchor(sb: StringBuilder, anchor: RouteAnchor) {
        sb.append('<').append(BivouacGpx.PREFIX).append(':').append(BivouacGpx.ANCHOR)
        sb.append(" lat=\"").append(decimal(anchor.latitude)).append('"')
        sb.append(" lon=\"").append(decimal(anchor.longitude)).append('"')
        anchor.next?.let { sb.append(" next=\"").append(BivouacGpx.nextValue(it)).append('"') }
        // Rien pour Classique, ni pour un tronçon droit (ni pour le dernier point, qui n'a pas de suite).
        if (anchor.next == AnchorNext.TRAIL) {
            BivouacGpx.variantValue(anchor.variant)?.let { sb.append(" variant=\"").append(it).append('"') }
        }
        sb.append("/>")
    }

    private fun appendDifficult(sb: StringBuilder, passage: DifficultPassage) {
        sb.append('<').append(BivouacGpx.PREFIX).append(':').append(BivouacGpx.DIFFICULT)
        sb.append(" sac=\"").append(passage.sac).append('"')
        sb.append(" length=\"").append(Math.round(passage.lengthMeters)).append('"')
        sb.append(" span=\"").append(passage.endIndex - passage.startIndex).append("\"/>")
    }

    // Notation décimale, jamais scientifique (Double.toString écrit 4.0E-4 sous 10^-3), et sans
    // perte : relue par toDouble, elle redonne exactement le même double.
    private fun decimal(value: Double): String {
        val text = value.toString()
        return if ('E' in text) BigDecimal(text).stripTrailingZeros().toPlainString() else text
    }

    fun suggestedFileName(name: String): String {
        val sanitized = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return "$sanitized.gpx"
    }

    private fun escapeXml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
