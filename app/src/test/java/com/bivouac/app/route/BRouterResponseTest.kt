package com.bivouac.app.route

import com.bivouac.app.data.model.TrackPoint
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * RIC-23 : classement des réponses de BRouter, sur les messages réels du prototype du 07/11
 * (S22, BRouter 1.7.10), mot pour mot. Le cinquième cas, « non installé », ne vient pas d'un
 * message mais du refus de liaison : voir BRouterEngineTest.
 */
class BRouterResponseTest {

    private val onePoint = listOf(TrackPoint(45.0, 6.0, 1000.0, null))
    private val fakeParser: (String) -> BRouterTrack = { BRouterTrack(onePoint, null) }

    @Test
    fun jsonIsASuccess() {
        assertEquals(RoutingResult.Success(onePoint), classifyBRouterResponse("{\"type\":\"FeatureCollection\"}", fakeParser))
        assertEquals(RoutingResult.Success(onePoint), classifyBRouterResponse("\n  {}", fakeParser))
    }

    @Test
    fun missingProfileMeansNotReady() {
        assertEquals(RoutingResult.NotReady, classifyBRouterResponse("Profile hiking-mountain does not exists", fakeParser))
    }

    @Test
    fun missingDatafileGivesTheTileName() {
        assertEquals(RoutingResult.MissingTile("E5_N45"), classifyBRouterResponse("datafile E5_N45.rd5 not found", fakeParser))
        assertEquals(RoutingResult.MissingTile("W10_S5"), classifyBRouterResponse("datafile W10_S5.rd5 not found", fakeParser))
    }

    @Test
    fun anythingElseIsAnOtherErrorWithTheRawMessage() {
        val msg = "any other text returned by BRouter" // message arbitraire, pas un message réel
        assertEquals(RoutingResult.OtherError(msg), classifyBRouterResponse(msg, fakeParser))
        assertEquals(RoutingResult.OtherError("BRouter returned no result"), classifyBRouterResponse(null, fakeParser))
    }

    @Test
    fun unreadableOrEmptyJsonIsAnOtherError() {
        val throwing: (String) -> BRouterTrack = { throw java.io.IOException("bad") }
        assertEquals(RoutingResult.OtherError("Unreadable BRouter json: bad"), classifyBRouterResponse("{", throwing))
        assertEquals(
            RoutingResult.OtherError("BRouter returned an empty track"),
            classifyBRouterResponse("{}") { BRouterTrack(emptyList(), null) },
        )
    }

    @Test
    fun lonlatsAreLongitudeFirstWithADotWhateverTheLocale() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            val from = RoutePoint(42.5, 2.25)
            val to = RoutePoint(42.4, -0.125)
            assertEquals("2.2500000,42.5000000|-0.1250000,42.4000000", lonlatsParam(from, to))
        } finally {
            Locale.setDefault(saved)
        }
    }
}
