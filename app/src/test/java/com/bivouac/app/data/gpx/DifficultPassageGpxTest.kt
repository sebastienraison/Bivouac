package com.bivouac.app.data.gpx

import com.bivouac.app.data.model.AnchorNext
import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-258 (lot R1a) : l'itinéraire d'un tronçon et les passages difficiles dans le GPX (marques
 * Bivouac), et leur contrôle à la construction de [HikeTrack]. Robolectric pour la même raison que
 * RouteAnchorGpxTest. Coordonnées génériques, inventées.
 */
@RunWith(RobolectricTestRunner::class)
class DifficultPassageGpxTest {

    private val ns = BivouacGpx.NAMESPACE

    private fun tp(i: Int) = TrackPoint(45.0 + i * 0.001, 6.0 + i * 0.002, 1000.0 + i, null)

    private val points = List(10) { tp(it) }

    private fun anchor(i: Int, next: AnchorNext?, variant: RouteVariant = RouteVariant.CLASSIC) =
        RouteAnchor(i, 45.0 + i * 0.001, 6.0 + i * 0.002, next, variant)

    private val anchors = listOf(
        anchor(0, AnchorNext.TRAIL, RouteVariant.MARKED),
        anchor(3, AnchorNext.TRAIL),
        anchor(6, AnchorNext.STRAIGHT),
        anchor(9, null),
    )

    // Un itinéraire posé à la main sur un tronçon droit et sur le dernier point : il ne s'écrit pas.
    private val anchorsWithUselessVariants = listOf(
        anchor(0, AnchorNext.TRAIL, RouteVariant.MARKED),
        anchor(3, AnchorNext.TRAIL),
        anchor(6, AnchorNext.STRAIGHT, RouteVariant.SHORTEST),
        anchor(9, null, RouteVariant.AVOID_ROADS),
    )

    private fun parse(xml: String): HikeTrack = GpxParser.parse(xml.byteInputStream(Charsets.UTF_8))

    private fun roundTrip(track: HikeTrack): HikeTrack = parse(GpxWriter.write(track, track.name ?: "Trace"))

    private fun trkpts(extensionsAt: Map<Int, String>): String = buildString {
        for ((i, p) in points.withIndex()) {
            append("<trkpt lat=\"${p.latitude}\" lon=\"${p.longitude}\"><ele>${p.elevationMeters}</ele>")
            extensionsAt[i]?.let { append("<extensions>$it</extensions>") }
            append("</trkpt>\n")
        }
    }

    private fun file(extensionsAt: Map<Int, String>) =
        "<?xml version=\"1.0\"?>\n<gpx version=\"1.1\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:bivouac=\"$ns\">" +
            "<trk><name>T</name><trkseg>\n${trkpts(extensionsAt)}</trkseg></trk></gpx>"

    private val anchorTags = mapOf(
        0 to "<bivouac:anchor lat=\"45.0\" lon=\"6.0\" next=\"trail\"/>",
        9 to "<bivouac:anchor lat=\"45.009\" lon=\"6.018\"/>",
    )

    // --- Écriture et relecture ---

    @Test
    fun writeThenReadKeepsVariantsAndPassages() {
        val passages = listOf(DifficultPassage(1, 4, 4, 350.0), DifficultPassage(6, 8, 6, 90.0))
        val track = HikeTrack("T", points, anchors, difficultPassages = passages)
        val back = roundTrip(track)
        assertEquals(track, back)
        assertEquals(passages, back.difficultPassages)
        assertEquals(
            listOf(RouteVariant.MARKED, RouteVariant.CLASSIC, RouteVariant.CLASSIC, RouteVariant.CLASSIC),
            back.anchors!!.map { it.variant },
        )
    }

    @Test
    fun theFileFollowsTheFormatOfTheSpecification() {
        val track = HikeTrack("T", points, anchorsWithUselessVariants, difficultPassages = listOf(DifficultPassage(0, 8, 5, 350.0)))
        val xml = GpxWriter.write(track, "T")
        assertTrue(
            xml.contains(
                "<extensions><bivouac:anchor lat=\"45.0\" lon=\"6.0\" next=\"trail\" variant=\"marked\"/>" +
                    "<bivouac:difficult sac=\"5\" length=\"350\" span=\"8\"/></extensions>\n",
            ),
        )
        // Rien d'écrit pour Classique, ni pour un tronçon droit, ni pour le dernier point.
        assertEquals(1, Regex("variant=").findAll(xml).count())
        assertTrue(xml.contains("<bivouac:anchor lat=\"45.003\" lon=\"6.006\" next=\"trail\"/>"))
        assertEquals(1, Regex("xmlns:bivouac").findAll(xml).count())
    }

    @Test
    fun everyVariantWordRoundTrips() {
        for (variant in RouteVariant.entries) {
            val back = roundTrip(HikeTrack("T", points, listOf(anchor(0, AnchorNext.TRAIL, variant), anchor(9, null))))
            assertEquals(variant, back.anchors!![0].variant)
        }
        assertEquals("marked", BivouacGpx.variantValue(RouteVariant.MARKED))
        assertEquals("avoid-roads", BivouacGpx.variantValue(RouteVariant.AVOID_ROADS))
        assertEquals("shortest", BivouacGpx.variantValue(RouteVariant.SHORTEST))
        assertNull(BivouacGpx.variantValue(RouteVariant.CLASSIC))
    }

    @Test
    fun aFileWithoutPassageNorVariantIsWrittenByteForByteAsBefore() {
        val plain = listOf(anchor(0, AnchorNext.TRAIL), anchor(5, AnchorNext.STRAIGHT), anchor(9, null))
        val expected = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<gpx version=\"1.1\" creator=\"Bivouac\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:bivouac=\"$ns\">\n")
            append("  <trk>\n    <name>T</name>\n    <trkseg>\n")
            for ((i, p) in points.withIndex()) {
                append("      <trkpt lat=\"${p.latitude}\" lon=\"${p.longitude}\">\n")
                append("        <ele>${p.elevationMeters}</ele>\n")
                val a = plain.firstOrNull { it.pointIndex == i }
                if (a != null) {
                    append("        <extensions><bivouac:anchor lat=\"${a.latitude}\" lon=\"${a.longitude}\"")
                    a.next?.let { append(" next=\"${if (it == AnchorNext.TRAIL) "trail" else "straight"}\"") }
                    append("/></extensions>\n")
                }
                append("      </trkpt>\n")
            }
            append("    </trkseg>\n  </trk>\n</gpx>\n")
        }
        assertEquals(expected, GpxWriter.write(HikeTrack("T", points, plain), "T"))
        // Et sans point d'appui du tout : ni espace de noms, ni extensions.
        val ordinary = GpxWriter.write(HikeTrack("T", points), "T")
        assertTrue(!ordinary.contains("bivouac") && !ordinary.contains("extensions"))
    }

    @Test
    fun aPassageAndAnAnchorShareTheSamePoint() {
        val track = HikeTrack("T", points, anchors, difficultPassages = listOf(DifficultPassage(3, 5, 4, 60.0)))
        val xml = GpxWriter.write(track, "T")
        assertEquals("un seul <extensions> sur le point 3", 1, Regex("<extensions><bivouac:anchor lat=\"45.003\"[^\n]*<bivouac:difficult").findAll(xml).count())
        assertEquals(track, roundTrip(track))
    }

    // --- Relecture d'un fichier d'avant ce lot, ou forgé ---

    @Test
    fun aFileFromBeforeThisLotIsReadAsClassicWithoutPassage() {
        val old = file(
            mapOf(
                0 to "<bivouac:anchor lat=\"45.0\" lon=\"6.0\" next=\"trail\"/>",
                4 to "<bivouac:anchor lat=\"45.004\" lon=\"6.008\" next=\"straight\"/>",
                9 to "<bivouac:anchor lat=\"45.009\" lon=\"6.018\"/>",
            ),
        )
        val track = parse(old)
        assertEquals(3, track.anchors!!.size)
        assertTrue(track.anchors!!.all { it.variant == RouteVariant.CLASSIC })
        assertTrue(track.difficultPassages.isEmpty())
    }

    @Test
    fun anUnknownVariantIsClassicAndNeverMakesTheAnchorsUnreadable() {
        val xml = file(anchorTags + (0 to "<bivouac:anchor lat=\"45.0\" lon=\"6.0\" next=\"trail\" variant=\"scenic\"/>"))
        val track = parse(xml)
        assertNotNull(track.anchors)
        assertEquals(RouteVariant.CLASSIC, track.anchors!![0].variant)
        assertEquals(2, track.anchors!!.size)
    }

    @Test
    fun anUnreadablePassageIsIgnoredAloneAndTheRestIsKept() {
        val bad = listOf(
            "<bivouac:difficult sac=\"3\" length=\"10\" span=\"2\"/>", // cote hors de 4 à 6
            "<bivouac:difficult sac=\"7\" length=\"10\" span=\"2\"/>",
            "<bivouac:difficult sac=\"x\" length=\"10\" span=\"2\"/>",
            "<bivouac:difficult sac=\"4\" length=\"1.5e2\" span=\"2\"/>",
            "<bivouac:difficult sac=\"4\" length=\"10\" span=\"0\"/>",
            "<bivouac:difficult sac=\"4\" length=\"10\"/>",
            "<bivouac:difficult sac=\"4\" length=\"10\" span=\"99\"/>", // fin hors de la trace : écarté par HikeTrack
        )
        val extensions = HashMap<Int, String>()
        bad.forEachIndexed { i, tag -> extensions[i] = tag }
        extensions[7] = "<bivouac:difficult sac=\"5\" length=\"80\" span=\"2\"/>"
        val track = parse(file(anchorTags + extensions.mapValues { (i, v) -> (anchorTags[i] ?: "") + v }))
        assertEquals(listOf(DifficultPassage(7, 9, 5, 80.0)), track.difficultPassages)
        assertEquals(2, track.anchors!!.size)
    }

    @Test
    fun aSecondPassageOnTheSamePointIsIgnored() {
        val two = "<bivouac:difficult sac=\"4\" length=\"10\" span=\"1\"/><bivouac:difficult sac=\"6\" length=\"99\" span=\"3\"/>"
        val track = parse(file(mapOf(2 to two)))
        assertEquals(listOf(DifficultPassage(2, 3, 4, 10.0)), track.difficultPassages)
    }

    @Test
    fun aPassageInTheWrongNamespaceOrWithoutTheNamespaceInTheFileIsIgnored() {
        val other = file(mapOf(1 to "<other:difficult xmlns:other=\"urn:x\" sac=\"4\" length=\"10\" span=\"1\"/>"))
        assertTrue(parse(other).difficultPassages.isEmpty())
        val plain = "<gpx version=\"1.1\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><trkseg>" +
            "<trkpt lat=\"45.0\" lon=\"6.0\"><extensions><difficult sac=\"4\" length=\"10\" span=\"1\"/></extensions></trkpt>" +
            "<trkpt lat=\"45.1\" lon=\"6.1\"/></trkseg></trk></gpx>"
        assertTrue(parse(plain).difficultPassages.isEmpty())
    }

    @Test
    fun aDoctypeOrMalformedXmlGivesNoPassageAndNoException() {
        val withDoctype = "<!DOCTYPE gpx>" + file(mapOf(1 to "<bivouac:difficult sac=\"4\" length=\"10\" span=\"1\"/>"))
        assertTrue(BivouacGpx.readMarks(withDoctype).difficult.isEmpty())
        val broken = "<gpx xmlns:bivouac=\"$ns\"><trk><trkseg><trkpt lat=\"1\" lon=\"2\"><extensions><bivouac:difficult sac=\"4\""
        assertEquals(BivouacGpx.Marks(emptyList(), emptyList()), BivouacGpx.readMarks(broken))
    }

    @Test
    fun anAnchorStillBreaksAloneWhenAPassageIsFine() {
        val xml = file(mapOf(0 to "<bivouac:anchor lat=\"45.0\" lon=\"6.0\" next=\"nowhere\"/><bivouac:difficult sac=\"4\" length=\"10\" span=\"1\"/>"))
        val track = parse(xml)
        assertNull(track.anchors)
        assertEquals(listOf(DifficultPassage(0, 1, 4, 10.0)), track.difficultPassages)
    }

    // --- Contrôle à la construction ---

    @Test
    fun invalidPassagesAreDroppedAloneWithoutTouchingTheAnchors() {
        val track = HikeTrack(
            "T",
            points,
            anchors,
            difficultPassages = listOf(
                DifficultPassage(2, 5, 4, 10.0), // valide
                DifficultPassage(-1, 3, 4, 10.0), // début hors de la trace
                DifficultPassage(2, 10, 4, 10.0), // fin hors de la trace
                DifficultPassage(5, 4, 4, 10.0), // fin avant le début
                DifficultPassage(5, 5, 4, 10.0), // sans étendue
                DifficultPassage(1, 2, 3, 10.0), // cote trop basse
                DifficultPassage(1, 2, 7, 10.0), // cote trop haute
                DifficultPassage(1, 2, 4, Double.NaN),
                DifficultPassage(1, 2, 4, Double.POSITIVE_INFINITY),
                DifficultPassage(1, 2, 4, -1.0),
                DifficultPassage(2, 3, 6, 77.0), // même début que le premier : écarté
            ),
        )
        assertEquals(listOf(DifficultPassage(2, 5, 4, 10.0)), track.difficultPassages)
        assertEquals(anchors, track.anchors)
    }

    @Test
    fun passagesAreSortedByStartAndCopyKeepsThem() {
        val track = HikeTrack("T", points, difficultPassages = listOf(DifficultPassage(5, 7, 4, 1.0), DifficultPassage(1, 2, 5, 2.0)))
        assertEquals(listOf(1, 5), track.difficultPassages.map { it.startIndex })
        assertEquals(track.difficultPassages, track.copy(name = "autre").difficultPassages)
        assertTrue(HikeTrack("T", points).difficultPassages.isEmpty())
    }

    @Test
    fun aDraftPassageThatDoesNotMatchThePointsIsDropped() {
        // jpx peut écarter un point invalide et décaler les rangs : la marque ne tombe plus sur son point.
        val marks = listOf(BivouacGpx.DifficultMark(2, 99.0, 99.0, 4, 10, 1))
        assertTrue(BivouacGpx.difficultOn(marks, points).isEmpty())
        val fine = listOf(BivouacGpx.DifficultMark(2, points[2].latitude, points[2].longitude, 4, 10, 1))
        assertEquals(listOf(DifficultPassage(2, 3, 4, 10.0)), BivouacGpx.difficultOn(fine, points))
    }
}
