package com.bivouac.app.route

import com.bivouac.app.data.model.RouteVariant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-258 (lot R1a) : le lecteur de la réponse `trackFormat=json` de BRouter, sur des réponses dans
 * la forme relevée sur le S22 le 12/11 (BRouter 1.7.10), coordonnées génériques. org.json étant celui
 * d'Android, ces tests tournent sous Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
class BRouterJsonTest {

    private val header = """"Longitude","Latitude","Elevation","Distance","CostPerKm","ElevCost","TurnCost","NodeCost","InitialCost","WayTags","NodeTags","Time","Energy""""

    private fun row(lon: Int, lat: Int, distance: Int, tags: String) =
        """["$lon","$lat","1000","$distance","1000","0","0","0","0","$tags","","10","20"]"""

    private fun response(coordinates: String, messages: String?, extraProperties: String = """"creator":"BRouter-1.7.10","track-length":"1000""""): String {
        val msg = if (messages == null) "" else ""","messages":$messages"""
        return """{"type":"FeatureCollection","features":[{"type":"Feature","properties":{$extraProperties$msg},""" +
            """"geometry":{"type":"LineString","coordinates":$coordinates}}]}"""
    }

    private val coordinates = "[[6.000000,45.000000,1000.25],[6.000500,45.005000,1050.5],[6.001000,45.010000]]"

    @Test
    fun readsPointsAndMessagesOfARealShapedResponse() {
        val messages = "[[$header],${row(6000500, 45005000, 600, "reversedirection=yes highway=path foot=yes route_hiking_nwn=yes")}," +
            "${row(6001000, 45010000, 400, "highway=tertiary surface=asphalt foot=yes sidewalk=no")}]"
        val track = BRouterJson.read(response(coordinates, messages))
        assertEquals(3, track.points.size)
        assertEquals(45.0, track.points[0].latitude, 0.0)
        assertEquals(6.0, track.points[0].longitude, 0.0)
        assertEquals(1000.25, track.points[0].elevationMeters!!, 0.0)
        assertEquals(1050.5, track.points[1].elevationMeters!!, 0.0)
        assertNull(track.points[0].time)
        val rows = track.messages!!
        assertEquals(3, rows.size)
        assertEquals(13, rows[0].size)
        assertEquals("Longitude", rows[0][0])
        assertEquals("WayTags", rows[0][9])
        assertEquals("6000500", rows[1][0])
        assertEquals("highway=tertiary surface=asphalt foot=yes sidewalk=no", rows[2][9])
    }

    @Test
    fun anAltitudeThatIsAbsentGivesAPointWithoutAltitude() {
        val track = BRouterJson.read(response(coordinates, null))
        assertNull(track.points[2].elevationMeters)
        assertEquals(45.01, track.points[2].latitude, 0.0)
        val noAltitudeAtAll = BRouterJson.read(response("[[6.0,45.0],[6.1,45.1]]", null))
        assertTrue(noAltitudeAtAll.points.all { it.elevationMeters == null })
    }

    @Test
    fun aResponseWithoutMessagesIsStillATrack() {
        val track = BRouterJson.read(response(coordinates, null))
        assertEquals(3, track.points.size)
        assertNull(track.messages)
    }

    @Test
    fun aHeaderInAnotherOrderIsReadAsIs() {
        // Le lecteur rend les lignes telles quelles ; ce sont les noms de l'en-tête que l'analyse repère.
        val other = """"WayTags","Distance","Longitude","Latitude""""
        val messages = """[[$other],["highway=path","10","6000500","45005000"]]"""
        val rows = BRouterJson.read(response(coordinates, messages)).messages!!
        assertEquals(listOf("WayTags", "Distance", "Longitude", "Latitude"), rows[0])
        assertEquals(listOf("highway=path", "10", "6000500", "45005000"), rows[1])
    }

    @Test
    fun otherPropertiesAreIgnored() {
        val props = """"creator":"x","name":"y","track-length":"1","filtered ascend":"2","plain-ascend":"3","total-time":"4","total-energy":"5","cost":"6","times":[0.0,1.0]"""
        assertEquals(3, BRouterJson.read(response(coordinates, null, props)).points.size)
    }

    @Test
    fun anUnreadableJsonThrowsAndNeverReachesTheUser() {
        for (bad in listOf("{", "{\"features\":[]}", "{\"features\":[{\"geometry\":{}}]}", "{\"features\":[{\"geometry\":{\"coordinates\":[[6.0]]}}]}")) {
            val result = classifyBRouterResponse(bad, BRouterJson::read)
            assertTrue("$bad -> $result", result is RoutingResult.OtherError)
        }
    }

    @Test
    fun aJsonWithoutAnyPointIsAnOtherError() {
        val result = classifyBRouterResponse(response("[]", null), BRouterJson::read)
        assertEquals(RoutingResult.OtherError("BRouter returned an empty track"), result)
    }

    @Test
    fun aJsonResponseIsASuccessThroughTheClassifier() {
        val result = classifyBRouterResponse("\n " + response(coordinates, null), BRouterJson::read)
        assertEquals(3, (result as RoutingResult.Success).points.size)
    }

    @Test
    fun theThreeTextRefusalsAreUnchanged() {
        assertEquals(RoutingResult.NotReady, classifyBRouterResponse("Profile hiking-mountain does not exists", BRouterJson::read))
        assertEquals(RoutingResult.MissingTile("E5_N45"), classifyBRouterResponse("datafile E5_N45.rd5 not found", BRouterJson::read))
        assertEquals(RoutingResult.OtherError("some other refusal"), classifyBRouterResponse("some other refusal", BRouterJson::read))
    }

    // --- Paramètres d'appel ---

    private fun extra(variant: RouteVariant, level: MarkedLevel = MarkedLevel.DEFAULT): String? =
        BRouterEngine.routeParams(Pts.A, Pts.B, null, variant, level).getString("extraParams")

    @Test
    fun everyCallAsksForJsonAndClassicSendsNoExtraParams() {
        for (variant in RouteVariant.entries) {
            assertEquals("json", BRouterEngine.routeParams(Pts.A, Pts.B, 20, variant).getString("trackFormat"))
        }
        assertFalse(BRouterEngine.routeParams(Pts.A, Pts.B, null).containsKey("extraParams"))
        assertFalse(BRouterEngine.routeParams(Pts.A, Pts.B, null, RouteVariant.CLASSIC, MarkedLevel.LOW).containsKey("extraParams"))
    }

    @Test
    fun extraParamsOfEachVariantWordForWord() {
        assertEquals("hiking_routes_preference=2.0", extra(RouteVariant.MARKED))
        assertEquals("Offroad_factor=3", extra(RouteVariant.AVOID_ROADS))
        assertEquals("shortest_way=1", extra(RouteVariant.SHORTEST))
    }

    @Test
    fun theMarkedLevelIsAParameterOfTheCallWithThreeNamedLevels() {
        assertEquals(MarkedLevel.HIGH, MarkedLevel.DEFAULT)
        assertEquals("hiking_routes_preference=0.60", extra(RouteVariant.MARKED, MarkedLevel.LOW))
        assertEquals("hiking_routes_preference=1.0", extra(RouteVariant.MARKED, MarkedLevel.MEDIUM))
        assertEquals("hiking_routes_preference=2.0", extra(RouteVariant.MARKED, MarkedLevel.HIGH))
        // Le niveau ne touche aucun autre itinéraire.
        assertEquals("shortest_way=1", extra(RouteVariant.SHORTEST, MarkedLevel.LOW))
    }

    @Test
    fun numbersNeverFollowTheDeviceLanguage() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            assertEquals("hiking_routes_preference=0.60", extra(RouteVariant.MARKED, MarkedLevel.LOW))
            assertEquals("Offroad_factor=3", extra(RouteVariant.AVOID_ROADS))
        } finally {
            Locale.setDefault(saved)
        }
    }
}
