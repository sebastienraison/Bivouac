package com.bivouac.app.route

import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-258 (lot R1a) : les mesures et les passages difficiles tirés des `messages`, sur des lignes aux
 * étiquettes de la forme relevée sur le S22 le 12/11, coordonnées génériques. Pur JVM.
 */
class WayAnalysisTest {

    private val header = listOf(
        "Longitude", "Latitude", "Elevation", "Distance", "CostPerKm", "ElevCost", "TurnCost", "NodeCost",
        "InitialCost", "WayTags", "NodeTags", "Time", "Energy",
    )

    /** Le point [i] : des nœuds espacés de 100 micro-degrés en latitude et 200 en longitude. */
    private fun node(i: Int) = TrackPoint(45.0 + i * 0.0001, 6.0 + i * 0.0002, 1000.0 + i, null)

    private fun points(count: Int) = List(count) { node(it) }

    /** Une ligne de `messages` qui finit sur le nœud [end]. */
    private fun row(end: Int, distance: Int, tags: String): List<String> = row(
        (6_000_000L + end * 200L).toString(),
        (45_000_000L + end * 100L).toString(),
        distance,
        tags,
    )

    private fun row(lon: String, lat: String, distance: Int, tags: String): List<String> =
        listOf(lon, lat, "1000", distance.toString(), "1000", "0", "0", "0", "0", tags, "", "10", "20")

    private fun analyse(vararg rows: List<String>, count: Int = 12) =
        WayAnalysis.analyse(listOf(header) + rows, points(count))

    private val flat = "highway=path foot=yes"
    private val t2 = "highway=path sac_scale=mountain_hiking"
    private val t4 = "highway=path sac_scale=alpine_hiking"
    private val t5 = "highway=path sac_scale=demanding_alpine_hiking"
    private val t6 = "highway=path sac_scale=difficult_alpine_hiking"

    // --- Mesures ---

    @Test
    fun measuresRoadTrackTrailMarkedAndHighestGrade() {
        val ways = analyse(
            row(1, 100, "reversedirection=yes highway=path foot=yes route_hiking_nwn=yes"),
            row(2, 50, "highway=track tracktype=grade2"),
            row(3, 200, "highway=tertiary surface=asphalt foot=yes sidewalk=no"),
            row(4, 30, "surface=gravel"), // clé highway absente : route
            row(5, 40, "highway=footway route_foot_xyz=yes"),
            row(6, 60, "highway=steps sac_scale=hiking"),
            row(7, 10, "highway=bridleway sac_scale=demanding_mountain_hiking"),
        )!!
        val m = ways.measures
        assertEquals(490.0, m.lengthMeters, 0.0)
        assertEquals(100.0 + 40.0 + 60.0 + 10.0, m.trailMeters, 0.0)
        assertEquals(50.0, m.trackMeters, 0.0)
        assertEquals(200.0 + 30.0, m.roadMeters, 0.0)
        assertEquals(100.0 + 40.0, m.markedMeters, 0.0)
        assertEquals(3, m.maxSac)
        assertTrue(ways.difficult.isEmpty())
    }

    @Test
    fun theWordsOfEachGradeGiveTheirRank() {
        assertEquals(0, WayAnalysis.sacRank(null))
        assertEquals(0, WayAnalysis.sacRank("unknown"))
        assertEquals(1, WayAnalysis.sacRank("hiking"))
        assertEquals(2, WayAnalysis.sacRank("mountain_hiking"))
        assertEquals(3, WayAnalysis.sacRank("demanding_mountain_hiking"))
        assertEquals(4, WayAnalysis.sacRank("alpine_hiking"))
        assertEquals(5, WayAnalysis.sacRank("demanding_alpine_hiking"))
        assertEquals(6, WayAnalysis.sacRank("difficult_alpine_hiking"))
        assertEquals(6, analyse(row(1, 10, t6))!!.measures.maxSac)
    }

    @Test
    fun aHeaderWithoutDistanceOrWayTagsGivesNothing() {
        val noDistance = listOf(listOf("Longitude", "Latitude", "WayTags"), listOf("6000200", "45000100", flat))
        assertNull(WayAnalysis.analyse(noDistance, points(4)))
        val noTags = listOf(listOf("Longitude", "Latitude", "Distance"), listOf("6000200", "45000100", "10"))
        assertNull(WayAnalysis.analyse(noTags, points(4)))
        assertNull(WayAnalysis.analyse(emptyList(), points(4)))
        assertNull(WayAnalysis.analyse(listOf(header), points(4)))
    }

    @Test
    fun aHeaderInAnotherOrderIsReadByName() {
        val other = listOf("WayTags", "Distance", "Latitude", "Longitude")
        val rows = listOf(
            other,
            listOf(flat, "10", "45000100", "6000200"),
            listOf(t4, "30", "45000300", "6000600"),
            listOf(flat, "5", "45000400", "6000800"),
        )
        val ways = WayAnalysis.analyse(rows, points(6))!!
        assertEquals(45.0, ways.measures.lengthMeters, 0.0)
        assertEquals(listOf(DifficultPassage(1, 3, 4, 30.0)), ways.difficult)
    }

    @Test
    fun aTagWithoutEqualsIsAKeyWithAnEmptyValue() {
        val tags = WayAnalysis.parseTags("  highway=path   lonely  a=b=c ")
        assertEquals("path", tags["highway"])
        assertEquals("", tags["lonely"])
        assertEquals("b=c", tags["a"])
    }

    // --- Passages ---

    @Test
    fun oneT4StretchGivesOnePassage() {
        val ways = analyse(row(2, 100, flat), row(5, 300, t4), row(8, 60, flat))!!
        assertEquals(listOf(DifficultPassage(2, 5, 4, 300.0)), ways.difficult)
        assertEquals(4, ways.measures.maxSac)
    }

    @Test
    fun contiguousT4ThenT5IsOnePassageOfGradeFive() {
        val ways = analyse(row(2, 100, flat), row(4, 120, t4), row(6, 80, t5), row(9, 50, flat))!!
        assertEquals(listOf(DifficultPassage(2, 6, 5, 200.0)), ways.difficult)
    }

    @Test
    fun twoStretchesSeparatedByT2GiveTwoPassages() {
        val ways = analyse(
            row(1, 10, flat),
            row(3, 100, t4),
            row(5, 40, t2),
            row(8, 70, t6),
            row(10, 20, flat),
        )!!
        assertEquals(listOf(DifficultPassage(1, 3, 4, 100.0), DifficultPassage(5, 8, 6, 70.0)), ways.difficult)
    }

    @Test
    fun grades1To3NeverMakeAPassage() {
        val rows = listOf(
            row(2, 10, "highway=path sac_scale=hiking"),
            row(4, 10, "highway=path sac_scale=mountain_hiking"),
            row(6, 10, "highway=path sac_scale=demanding_mountain_hiking"),
        )
        assertTrue(WayAnalysis.analyse(listOf(header) + rows, points(8))!!.difficult.isEmpty())
    }

    @Test
    fun aPassageAtTheVeryStartBeginsOnTheFirstPoint() {
        val ways = analyse(row(3, 150, t5), row(6, 40, flat))!!
        assertEquals(listOf(DifficultPassage(0, 3, 5, 150.0)), ways.difficult)
    }

    @Test
    fun aPassageAtTheVeryEndFinishesOnTheLastPoint() {
        val ways = analyse(row(4, 40, flat), row(11, 500, t4), count = 12)!!
        assertEquals(listOf(DifficultPassage(4, 11, 4, 500.0)), ways.difficult)
    }

    @Test
    fun aNodeVisitedTwiceIsFoundInOrder() {
        // Un tracé qui repasse par le même nœud : la seconde ligne retrouve l'occurrence qui suit la première.
        val loop = listOf(node(0), node(1), node(2), node(1), node(4), node(5))
        val rows = listOf(header, row(1, 10, flat), row(2, 10, flat), row(1, 25, t4), row(5, 40, flat))
        val ways = WayAnalysis.analyse(rows, loop)!!
        // Ligne T4 : de la fin de la ligne précédente (indice 2) à l'occurrence suivante du nœud 1 (indice 3).
        assertEquals(listOf(DifficultPassage(2, 3, 4, 25.0)), ways.difficult)
    }

    @Test
    fun aPositionThatCannotBeFoundDropsOnlyThePassagesThatDependOnIt() {
        val lost = row("6999999", "45999999", 70, t4) // fin introuvable parmi les points
        val ways = analyse(
            row(1, 10, flat),
            row(3, 100, t4), // début 1, fin 3 : retrouvés
            row(4, 10, flat),
            lost, // un passage dont la FIN est inconnue : écarté
            row(7, 10, flat), // début (fin de la ligne perdue) inconnu pour la suivante
            row(8, 50, t5), // début 7, fin 8 : retrouvés
            row(9, 10, flat),
            lost, // fin du tronçon : passage dont la fin est inconnue
        )!!
        assertEquals(listOf(DifficultPassage(1, 3, 4, 100.0), DifficultPassage(7, 8, 5, 50.0)), ways.difficult)
        // Les mesures n'en dépendent pas.
        assertEquals(10.0 + 100.0 + 10.0 + 70.0 + 10.0 + 50.0 + 10.0 + 70.0, ways.measures.lengthMeters, 0.0)
        assertEquals(5, ways.measures.maxSac)
    }

    @Test
    fun aPassageStartingAfterALostPositionIsDropped() {
        val lost = row("1", "2", 10, flat)
        val ways = analyse(lost, row(4, 90, t4), row(6, 10, flat))!!
        assertTrue(ways.difficult.isEmpty())
        assertEquals(4, ways.measures.maxSac)
    }

    @Test
    fun withoutPositionColumnsOnlyTheMeasuresRemain() {
        val rows = listOf(listOf("Distance", "WayTags"), listOf("100", t4), listOf("50", flat))
        val ways = WayAnalysis.analyse(rows, points(5))!!
        assertTrue(ways.difficult.isEmpty())
        assertEquals(150.0, ways.measures.lengthMeters, 0.0)
        assertEquals(4, ways.measures.maxSac)
    }

    @Test
    fun aRowThatIsTooShortOrNotNumericNeverFailsTheLeg() {
        val rows = listOf(header, listOf("6000200"), row(2, 10, flat), row("abc", "def", 20, t4))
        val ways = WayAnalysis.analyse(rows, points(4))
        assertNotNull(ways)
        assertEquals(30.0, ways!!.measures.lengthMeters, 0.0)
        assertTrue(ways.difficult.isEmpty())
    }

    // --- Du json aux mesures, par le classement de la réponse ---

    @Test
    fun theClassifierCarriesTheWaysAndNeverFailsOnThem() {
        val pts = points(6)
        val rows = listOf(header, row(2, 100, flat), row(5, 300, t4))
        val ok = classifyBRouterResponse("{}") { BRouterTrack(pts, rows) } as RoutingResult.Success
        assertEquals(listOf(DifficultPassage(2, 5, 4, 300.0)), ok.ways!!.difficult)
        val noMessages = classifyBRouterResponse("{}") { BRouterTrack(pts, null) } as RoutingResult.Success
        assertNull(noMessages.ways)
        assertEquals(pts, noMessages.points)
        val badHeader = classifyBRouterResponse("{}") { BRouterTrack(pts, listOf(listOf("Foo"), listOf("1"))) } as RoutingResult.Success
        assertNull(badHeader.ways)
        assertEquals(pts, badHeader.points)
    }
}
