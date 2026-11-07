package com.bivouac.app.data.gpx

import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.TrackPoint
import java.math.BigDecimal

object GpxWriter {

    /** La trace entière, points d'appui compris (RIC-23). */
    fun write(track: HikeTrack, trackName: String): String = write(track.points, trackName, track.anchors)

    /**
     * RIC-23 : [anchors] (points d'appui d'un parcours créé dans Bivouac) sont écrits seulement
     * s'ils sont valides pour [points] ([RouteAnchor.validOrNull]) : l'espace de noms
     * [BivouacGpx.NAMESPACE] est alors déclaré sur `<gpx>`, et chaque `<trkpt>` d'appui reçoit en
     * dernier enfant (ordre imposé par GPX 1.1) `<extensions><bivouac:anchor lat lon next/></extensions>`.
     * Sans point d'appui, le fichier est exactement celui d'avant RIC-23.
     */
    fun write(points: List<TrackPoint>, trackName: String, anchors: List<RouteAnchor>? = null): String {
        val valid = RouteAnchor.validOrNull(anchors, points.size)
        val anchorAt = valid?.associateBy { it.pointIndex }.orEmpty()
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"Bivouac\" xmlns=\"http://www.topografix.com/GPX/1/1\"")
        if (valid != null) {
            sb.append(" xmlns:").append(BivouacGpx.PREFIX).append("=\"").append(BivouacGpx.NAMESPACE).append('"')
        }
        sb.append(">\n")
        sb.append("  <trk>\n")
        sb.append("    <name>").append(escapeXml(trackName)).append("</name>\n")
        sb.append("    <trkseg>\n")
        for ((index, point) in points.withIndex()) {
            sb.append("      <trkpt lat=\"").append(point.latitude).append("\" lon=\"").append(point.longitude).append("\">\n")
            point.elevationMeters?.let { sb.append("        <ele>").append(it).append("</ele>\n") }
            point.time?.let { sb.append("        <time>").append(it).append("</time>\n") }
            anchorAt[index]?.let { appendAnchor(sb, it) }
            sb.append("      </trkpt>\n")
        }
        sb.append("    </trkseg>\n")
        sb.append("  </trk>\n")
        sb.append("</gpx>\n")
        return sb.toString()
    }

    private fun appendAnchor(sb: StringBuilder, anchor: RouteAnchor) {
        sb.append("        <extensions><").append(BivouacGpx.PREFIX).append(':').append(BivouacGpx.ANCHOR)
        sb.append(" lat=\"").append(decimal(anchor.latitude)).append('"')
        sb.append(" lon=\"").append(decimal(anchor.longitude)).append('"')
        anchor.next?.let { sb.append(" next=\"").append(BivouacGpx.nextValue(it)).append('"') }
        sb.append("/></extensions>\n")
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
