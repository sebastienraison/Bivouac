package com.bivouac.app.data.gpx

import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.LegMode
import com.bivouac.app.route.LegState
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RouteLeg
import com.bivouac.app.route.RoutePoint
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-23 (lot C) : écriture et lecture des points d'appui dans le GPX (marques Bivouac). Robolectric
 * parce que GpxParser.parse passe par android.text.Html et le lecteur des marques par
 * android.util.Xml. Coordonnées génériques, inventées.
 */
@RunWith(RobolectricTestRunner::class)
class RouteAnchorGpxTest {

    private val ns = BivouacGpx.NAMESPACE

    private fun tp(lat: Double, lon: Double, ele: Double? = 1000.0) = TrackPoint(lat, lon, ele, null)

    private fun parse(xml: String): HikeTrack = GpxParser.parse(xml.byteInputStream(Charsets.UTF_8))

    private fun roundTrip(track: HikeTrack): HikeTrack = parse(GpxWriter.write(track, track.name ?: "Trace"))

    // Boucle de cinq points : appui de départ (sentiers), appui au milieu (ligne droite), arrivée
    // posée exactement sur le départ. Positions posées distinctes des points accrochés.
    private val loopPoints = listOf(
        tp(45.0001, 6.0001), tp(45.005, 6.0), tp(45.0101, 6.0002), tp(45.0101, 6.0102), tp(45.0002, 6.0001),
    )
    private val loopAnchors = listOf(
        RouteAnchor(0, 45.0, 6.0, AnchorNext.TRAIL),
        RouteAnchor(2, 45.0123456789012, 6.0000004, AnchorNext.STRAIGHT),
        RouteAnchor(4, 45.0, 6.0, null),
    )
    private val loopTrack = HikeTrack("Boucle test", loopPoints, loopAnchors)

    // --- Écriture puis lecture ---

    @Test
    fun writeThenReadKeepsTheAnchorsOfALoopWithAStraightLeg() {
        assertEquals(loopAnchors, loopTrack.anchors)
        val back = roundTrip(loopTrack)
        assertEquals(loopPoints, back.points)
        assertEquals(loopAnchors, back.anchors)
        assertEquals("la boucle reste fermée", back.anchors!!.first().latitude, back.anchors!!.last().latitude, 0.0)
        assertEquals(AnchorNext.STRAIGHT, back.anchors!![1].next)
        assertEquals(loopTrack, back)
    }

    @Test
    fun anchorsAreTheLastChildOfTheirTrkptAndTheNamespaceIsDeclaredOnce() {
        val timed = HikeTrack(
            "T",
            listOf(TrackPoint(45.0, 6.0, 1000.0, Instant.parse("2026-01-01T08:00:00Z")), tp(45.01, 6.0)),
            listOf(RouteAnchor(0, 45.0, 6.0004, AnchorNext.TRAIL), RouteAnchor(1, 45.01, 0.0004, null)),
        )
        val xml = GpxWriter.write(timed, "T")
        assertTrue(xml.contains("<gpx version=\"1.1\" creator=\"Bivouac\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:bivouac=\"$ns\">\n"))
        assertEquals(1, Regex("xmlns:bivouac").findAll(xml).count())
        assertTrue(
            xml.contains(
                "        <time>2026-01-01T08:00:00Z</time>\n" +
                    "        <extensions><bivouac:anchor lat=\"45.0\" lon=\"6.0004\" next=\"trail\"/></extensions>\n" +
                    "      </trkpt>\n",
            ),
        )
        assertTrue("pas de next sur le dernier, notation décimale", xml.contains("<bivouac:anchor lat=\"45.01\" lon=\"0.0004\"/>"))
        assertEquals(timed.anchors, parse(xml).anchors)
    }

    @Test
    fun aTrackWithoutAnchorsIsWrittenExactlyAsBefore() {
        val points = listOf(
            TrackPoint(45.0, 6.0, 1000.0, Instant.parse("2026-01-01T08:00:00Z")),
            TrackPoint(45.001, 6.002, null, null),
        )
        // Sortie de GpxWriter avant RIC-23 lot C, recopiée telle quelle.
        val expected = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<gpx version=\"1.1\" creator=\"Bivouac\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n" +
            "  <trk>\n" +
            "    <name>Essai &amp; test</name>\n" +
            "    <trkseg>\n" +
            "      <trkpt lat=\"45.0\" lon=\"6.0\">\n" +
            "        <ele>1000.0</ele>\n" +
            "        <time>2026-01-01T08:00:00Z</time>\n" +
            "      </trkpt>\n" +
            "      <trkpt lat=\"45.001\" lon=\"6.002\">\n" +
            "      </trkpt>\n" +
            "    </trkseg>\n" +
            "  </trk>\n" +
            "</gpx>\n"
        assertEquals(expected, GpxWriter.write(points, "Essai & test"))
        assertEquals(expected, GpxWriter.write(HikeTrack("x", points), "Essai & test"))
        // Points d'appui invalides : ni écrits, ni déclarés.
        assertEquals(expected, GpxWriter.write(points, "Essai & test", listOf(RouteAnchor(0, 45.0, 6.0, null))))
        assertNull(parse(expected).anchors)
    }

    @Test
    fun draftToTrackToGpxToDraftReassemblesTheSamePoints() {
        val a = RoutePoint(45.0, 6.0)
        val b = RoutePoint(45.01, 6.0)
        val c = RoutePoint(45.01, 6.01)
        val leg0 = listOf(tp(45.0001, 6.0001), tp(45.005, 6.001), tp(45.0099, 6.0001))
        val leg1 = listOf(tp(45.01, 6.0), tp(45.01, 6.01)) // ligne droite : non fusionnée avec leg0
        val leg2 = listOf(tp(45.01, 6.01), tp(45.005, 6.008), tp(45.0001, 6.0001))
        val draft = RouteDraft(
            listOf(a, b, c, a),
            listOf(
                RouteLeg(1, LegMode.TRAILS, LegState.Computed(leg0)),
                RouteLeg(2, LegMode.STRAIGHT, LegState.Computed(leg1)),
                RouteLeg(3, LegMode.TRAILS, LegState.Computed(leg2)),
            ),
        )
        val track = draft.toHikeTrack("Parcours")!!
        assertNotNull(track.anchors)
        val back = RouteDraft.fromHikeTrack(roundTrip(track))!!
        assertEquals(draft.assembledPoints(), back.assembledPoints())
        assertEquals(draft.points, back.points)
        assertTrue(back.isLoop)
        assertEquals(draft.legs.map { it.mode }, back.legs.map { it.mode })
    }

    // --- Cohabitation avec les extensions des autres ---

    private fun gpx(vararg trkpts: String, namespaces: String = " xmlns:bivouac=\"$ns\"") =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<gpx version=\"1.1\" creator=\"test\" xmlns=\"http://www.topografix.com/GPX/1/1\"" +
            " xmlns:gpxtpx=\"http://www.garmin.com/xmlschemas/TrackPointExtension/v1\"$namespaces>" +
            "<trk><name>T</name><trkseg>${trkpts.joinToString("\n")}</trkseg></trk></gpx>"

    private fun pt(lat: String, lon: String, extensions: String? = null) =
        "<trkpt lat=\"$lat\" lon=\"$lon\"><ele>1000</ele>${extensions?.let { "<extensions>$it</extensions>" } ?: ""}</trkpt>"

    private fun anchor(lat: String, lon: String, next: String?, prefix: String = "bivouac") =
        "<$prefix:anchor lat=\"$lat\" lon=\"$lon\"${next?.let { " next=\"$it\"" } ?: ""}/>"

    private val garmin = "<gpxtpx:TrackPointExtension><gpxtpx:hr>120</gpxtpx:hr></gpxtpx:TrackPointExtension>"

    private val expectedThree = listOf(
        RouteAnchor(0, 45.0, 6.0, AnchorNext.TRAIL),
        RouteAnchor(2, 45.02, 6.0, null),
    )

    @Test
    fun bivouacMarksAndGarminExtensionsInTheSameFile() {
        val track = parse(
            gpx(
                pt("45.0", "6.0", anchor("45.0", "6.0", "trail")),
                pt("45.01", "6.0", garmin),
                pt("45.02", "6.0", anchor("45.02", "6.0", null)),
            ),
        )
        assertEquals(3, track.points.size)
        assertEquals(expectedThree, track.anchors)
    }

    @Test
    fun bivouacMarksAndGarminExtensionsInTheSameBlock() {
        val before = parse(
            gpx(
                pt("45.0", "6.0", garmin + anchor("45.0", "6.0", "trail")),
                pt("45.01", "6.0", garmin),
                pt("45.02", "6.0", anchor("45.02", "6.0", null) + garmin),
            ),
        )
        assertEquals(3, before.points.size)
        assertEquals(expectedThree, before.anchors)
    }

    @Test
    fun marksAreIdentifiedByTheNamespaceUriNotByThePrefix() {
        val otherPrefix = parse(
            gpx(
                pt("45.0", "6.0", anchor("45.0", "6.0", "trail", prefix = "b")),
                pt("45.01", "6.0"),
                pt("45.02", "6.0", anchor("45.02", "6.0", null, prefix = "b")),
                namespaces = " xmlns:b=\"$ns\"",
            ),
        )
        assertEquals(expectedThree, otherPrefix.anchors)
    }

    // --- Tout ce qui rend une trace ordinaire, jamais un échec ---

    private fun assertOrdinary(message: String, xml: String, pointCount: Int = 3) {
        val track = parse(xml)
        assertEquals("$message : la trace s'ouvre", pointCount, track.points.size)
        assertNull("$message : sans point d'appui", track.anchors)
    }

    @Test
    fun violatedInvariantsGiveAnOrdinaryTrack() {
        val first = anchor("45.0", "6.0", "trail")
        val middle = anchor("45.01", "6.0", "straight")
        val last = anchor("45.02", "6.0", null)
        assertOrdinary("un seul appui", gpx(pt("45.0", "6.0", first), pt("45.01", "6.0"), pt("45.02", "6.0")))
        assertOrdinary("premier hors de l'indice 0", gpx(pt("45.0", "6.0"), pt("45.01", "6.0", middle), pt("45.02", "6.0", last)))
        assertOrdinary("dernier hors du dernier indice", gpx(pt("45.0", "6.0", first), pt("45.01", "6.0", anchor("45.01", "6.0", null)), pt("45.02", "6.0")))
        assertOrdinary("mode manquant", gpx(pt("45.0", "6.0", anchor("45.0", "6.0", null)), pt("45.01", "6.0"), pt("45.02", "6.0", last)))
        assertOrdinary("mode sur le dernier", gpx(pt("45.0", "6.0", first), pt("45.01", "6.0"), pt("45.02", "6.0", anchor("45.02", "6.0", "trail"))))
        assertOrdinary("deux marques sur un point", gpx(pt("45.0", "6.0", first + first), pt("45.01", "6.0"), pt("45.02", "6.0", last)))
    }

    @Test
    fun indicesOutOfBoundsAreRejected() {
        val marks = listOf(
            BivouacGpx.AnchorMark(0, 45.0, 6.0, 45.0, 6.0, AnchorNext.TRAIL),
            BivouacGpx.AnchorMark(3, 45.02, 6.0, 45.02, 6.0, null),
        )
        val points = listOf(tp(45.0, 6.0), tp(45.01, 6.0), tp(45.02, 6.0))
        assertNull(BivouacGpx.anchorsOn(marks, points))
        val beyond = listOf(RouteAnchor(0, 45.0, 6.0, AnchorNext.TRAIL), RouteAnchor(5, 45.02, 6.0, null))
        assertNull(HikeTrack("x", points, beyond).anchors)
        assertNull(RouteAnchor.validOrNull(listOf(RouteAnchor(-1, 45.0, 6.0, AnchorNext.TRAIL), RouteAnchor(2, 45.0, 6.0, null)), 3))
        val decreasing = listOf(
            RouteAnchor(0, 45.0, 6.0, AnchorNext.TRAIL),
            RouteAnchor(2, 45.0, 6.0, AnchorNext.TRAIL),
            RouteAnchor(1, 45.0, 6.0, AnchorNext.TRAIL),
            RouteAnchor(2, 45.0, 6.0, null),
        )
        assertNull(RouteAnchor.validOrNull(decreasing, 3))
    }

    @Test
    fun aMarkWhosePointDoesNotMatchIsRejected() {
        val points = listOf(tp(45.0, 6.0), tp(45.01, 6.0), tp(45.02, 6.0))
        val shifted = listOf(
            BivouacGpx.AnchorMark(0, 45.0, 6.0, 45.0, 6.0, AnchorNext.TRAIL),
            BivouacGpx.AnchorMark(2, 45.03, 6.0, 45.02, 6.0, null),
        )
        assertNull(BivouacGpx.anchorsOn(shifted, points))
        // Un point que jpx écarte (latitude hors bornes) décale les rangs : la marque du dernier
        // <trkpt> (rang 3) ne tombe plus sur un point rendu, ou pas sur le bon.
        val xml = gpx(
            pt("45.0", "6.0", anchor("45.0", "6.0", "trail")),
            pt("95.0", "6.0"),
            pt("45.01", "6.0"),
            pt("45.02", "6.0", anchor("45.02", "6.0", null)),
        )
        val track = parse(xml)
        assertNull(track.anchors)
        assertEquals("jpx a écarté le point invalide", 3, track.points.size)
    }

    @Test
    fun malformedMarksGiveAnOrdinaryTrack() {
        val first = anchor("45.0", "6.0", "trail")
        fun with(lastMark: String) = gpx(pt("45.0", "6.0", first), pt("45.01", "6.0"), pt("45.02", "6.0", lastMark))
        assertOrdinary("latitude absente", with("<bivouac:anchor lon=\"6.0\"/>"))
        assertOrdinary("latitude illisible", with(anchor("abc", "6.0", null)))
        assertOrdinary("latitude NaN", with(anchor("NaN", "6.0", null)))
        assertOrdinary("latitude hors bornes", with(anchor("95.0", "6.0", null)))
        assertOrdinary("mode inconnu", gpx(pt("45.0", "6.0", anchor("45.0", "6.0", "bike")), pt("45.01", "6.0"), pt("45.02", "6.0", anchor("45.02", "6.0", null))))
        // Préfixe non déclaré dans un bloc d'extensions : le lecteur des marques refuse le document,
        // jpx ne voit pas le bloc (purgé) et lit la trace.
        assertOrdinary("XML refusé par le lecteur des marques", with(anchor("45.02", "6.0", null) + "<foo:bar/>"))
        // DOCTYPE : jpx refuse déjà le fichier entier (comportement d'avant RIC-23) ; le lecteur des
        // marques ne le parcourt même pas.
        assertTrue(BivouacGpx.readAnchorMarks(with(anchor("45.02", "6.0", null)).replace("<gpx ", "<!DOCTYPE gpx>\n<gpx ")).isEmpty())
        assertEquals(2, BivouacGpx.readAnchorMarks(with(anchor("45.02", "6.0", null))).size)
    }

    @Test
    fun aDifferentNamespaceWithTheSamePrefixIsIgnored() {
        val marks = arrayOf(
            pt("45.0", "6.0", anchor("45.0", "6.0", "trail")),
            pt("45.01", "6.0"),
            pt("45.02", "6.0", anchor("45.02", "6.0", null)),
        )
        assertOrdinary("autre espace de noms", gpx(*marks, namespaces = " xmlns:bivouac=\"https://example.org/gpx/1\""))
        assertOrdinary(
            "notre URI déclarée sous un autre préfixe",
            gpx(*marks, namespaces = " xmlns:bivouac=\"https://example.org/gpx/1\" xmlns:b=\"$ns\""),
        )
        assertFalse(BivouacGpx.readAnchorMarks(gpx(*marks, namespaces = " xmlns:b=\"$ns\" xmlns:bivouac=\"https://example.org/gpx/1\"")).any())
    }
}
