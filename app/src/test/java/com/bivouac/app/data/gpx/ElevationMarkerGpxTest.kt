package com.bivouac.app.data.gpx

import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.TrackPoint
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-23 (lot F2) : le marqueur « altitudes Copernicus » du GPX (`<metadata><extensions>`) et la
 * mention de licence (`<copyright>`). Robolectric : GpxParser.parse passe par android.text.Html et
 * le lecteur du marqueur par android.util.Xml. Coordonnées génériques, inventées.
 */
@RunWith(RobolectricTestRunner::class)
class ElevationMarkerGpxTest {

    private val points = listOf(
        TrackPoint(45.0, 6.0, 1000.0, null),
        TrackPoint(45.001, 6.001, 1010.5, null),
        TrackPoint(45.002, 6.002, 1020.0, null),
    )

    private fun parse(xml: String): HikeTrack = GpxParser.parse(xml.byteInputStream(Charsets.UTF_8))

    private fun marked(vararg anchors: RouteAnchor) =
        HikeTrack("Trace test", points, anchors.toList().ifEmpty { null }, elevationEstimated = true)

    @Test
    fun theMarkerIsAbsentByDefault() {
        val track = HikeTrack("Trace test", points)
        assertFalse(track.elevationEstimated)
        val xml = GpxWriter.write(track, "Trace test")
        assertFalse(xml.contains("<metadata>"))
        assertFalse(xml.contains("copyright"))
        assertFalse(xml.contains("bivouac:elevation"))
        assertFalse(parse(xml).elevationEstimated)
    }

    @Test
    fun theMarkerIsWrittenThenReadWithItsElevations() {
        val xml = GpxWriter.write(marked(), "Trace test")
        assertTrue(xml.contains("<bivouac:elevation source=\"copernicus-glo30\"/>"))
        val back = parse(xml)
        assertTrue(back.elevationEstimated)
        assertEquals(points, back.points)
        assertEquals(marked(), back)
    }

    @Test
    fun theMarkerSurvivesACopyAndARewrite() {
        val back = parse(GpxWriter.write(marked(), "Trace test"))
        assertTrue(back.copy(name = "Autre").elevationEstimated)
        assertTrue(parse(GpxWriter.write(back, "Autre")).elevationEstimated)
    }

    @Test
    fun theMarkerAndTheAnchorsLiveTogetherWithOneNamespaceDeclaration() {
        val anchors = arrayOf(RouteAnchor(0, 45.0, 6.0, AnchorNext.STRAIGHT), RouteAnchor(2, 45.002, 6.002, null))
        val xml = GpxWriter.write(marked(*anchors), "Trace test")
        assertEquals(1, Regex("xmlns:bivouac=").findAll(xml).count())
        val back = parse(xml)
        assertTrue(back.elevationEstimated)
        assertEquals(anchors.toList(), back.anchors)
    }

    @Test
    fun theOrderFollowsGpx11() {
        val xml = GpxWriter.write(marked(), "Trace test")
        val metadata = xml.indexOf("<metadata>")
        assertTrue(metadata in 0 until xml.indexOf("<trk>"))
        val copyright = xml.indexOf("<copyright")
        val extensions = xml.indexOf("<extensions>")
        assertTrue("copyright avant extensions, tous deux dans metadata", metadata < copyright && copyright < extensions && extensions < xml.indexOf("</metadata>"))
    }

    @Test
    fun theCopyrightIsWrittenWithTheMarkerAndEscapedForXml() {
        val xml = GpxWriter.write(marked(), "Trace \"A&B\"")
        // Lu par un lecteur XML standard : le fichier est bien formé et la mention revient à l'identique.
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(xml.byteInputStream(Charsets.UTF_8))
        val copyright = doc.getElementsByTagName("copyright").item(0)
        assertNotNull(copyright)
        assertEquals(GpxWriter.COPERNICUS_COPYRIGHT_AUTHOR, copyright.attributes.getNamedItem("author").nodeValue)
        assertEquals("https://spacedata.copernicus.eu/", doc.getElementsByTagName("license").item(0).textContent)
        assertEquals("Trace \"A&B\"", doc.getElementsByTagName("name").item(0).textContent)
        assertTrue(xml.contains("© DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018"))
        assertTrue(xml.contains("provided under COPERNICUS by the European Union and ESA; all rights reserved"))
    }

    @Test
    fun noCopyrightWithoutTheMarker() {
        assertFalse(GpxWriter.write(HikeTrack("Trace test", points), "Trace test").contains("copyright"))
    }

    @Test
    fun theWriteOfPointsAloneCarriesTheMarkerToo() {
        val xml = GpxWriter.write(points.subList(0, 2), "Jour 1", null, elevationEstimated = true)
        assertTrue(xml.contains("<copyright"))
        assertTrue(parse(xml).elevationEstimated)
    }

    @Test
    fun aMarkerWithAnotherSourceOrInAnotherPlaceIsIgnored() {
        val ns = BivouacGpx.NAMESPACE
        val trk = "<trk><trkseg><trkpt lat=\"45.0\" lon=\"6.0\"><ele>1</ele></trkpt><trkpt lat=\"45.1\" lon=\"6.1\"><ele>2</ele></trkpt></trkseg></trk>"
        fun gpx(meta: String) = "<?xml version=\"1.0\"?><gpx version=\"1.1\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:bivouac=\"$ns\">$meta$trk</gpx>"
        assertFalse(parse(gpx("<metadata><extensions><bivouac:elevation source=\"autre\"/></extensions></metadata>")).elevationEstimated)
        assertFalse(parse(gpx("")).elevationEstimated)
        assertTrue(parse(gpx("<metadata><extensions><bivouac:elevation source=\"copernicus-glo30\"/></extensions></metadata>")).elevationEstimated)
        // Hors de <metadata> (ici dans la trace) : pas un marqueur.
        val misplaced = "<?xml version=\"1.0\"?><gpx version=\"1.1\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:bivouac=\"$ns\"><trk><extensions><bivouac:elevation source=\"copernicus-glo30\"/></extensions><trkseg><trkpt lat=\"45.0\" lon=\"6.0\"/></trkseg></trk></gpx>"
        assertFalse(parse(misplaced).elevationEstimated)
    }

    @Test
    fun aMarkerInAFileWithADoctypeIsIgnored() {
        val ns = BivouacGpx.NAMESPACE
        val xml = "<?xml version=\"1.0\"?><!DOCTYPE gpx><gpx version=\"1.1\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:bivouac=\"$ns\">" +
            "<metadata><extensions><bivouac:elevation source=\"copernicus-glo30\"/></extensions></metadata>" +
            "<trk><trkseg><trkpt lat=\"45.0\" lon=\"6.0\"/></trkseg></trk></gpx>"
        assertFalse(BivouacGpx.readElevationEstimated(xml))
    }
}
