package com.bivouac.app.route

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.gpx.GpxParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-23 : ce qui, dans BRouterEngine, se vérifie sans appareil : BRouter absent, les deux
 * intents, et la lecture par GpxParser d'un GPX au format de BRouter. La liaison réelle et la
 * release (R8) sont vérifiées par le pilotage sur appareil.
 */
@RunWith(RobolectricTestRunner::class)
class BRouterEngineTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun withoutBRouterTheEngineSaysNotInstalledAndRoutingRefuses() {
        val engine = BRouterEngine(application)
        assertFalse(engine.isInstalled())
        assertEquals(EngineAvailability.NOT_INSTALLED, engine.bind())
        val result = runBlocking { engine.route(Pts.A, Pts.B) }
        assertEquals(RoutingResult.NotInstalled, result)
        engine.unbind() // sans liaison : sans effet, sans exception
    }

    @Test
    fun intentsTargetBRouterWithoutBeingLaunched() {
        val open = BRouterEngine.openSilentlyIntent()
        assertEquals("btools.routingapp", open.component?.packageName)
        assertEquals("btools.routingapp.BRouterActivity", open.component?.className)
        assertTrue(open.getBooleanExtra("runsilent", false))

        val store = BRouterEngine.storeIntent()
        assertEquals(Intent.ACTION_VIEW, store.action)
        assertEquals("market://details?id=btools.routingapp", store.data.toString())
    }

    @Test
    fun aBRouterStyleGpxIsReadByGpxParserAsASuccess() {
        // Forme d'un GPX rendu par BRouter (trk, trkseg, trkpt avec ele), coordonnées génériques.
        val gpx = """<?xml version="1.0" encoding="UTF-8"?>
<gpx xmlns="http://www.topografix.com/GPX/1/1" creator="BRouter-1.7.10" version="1.1">
 <trk>
  <name>brouter_hiking-mountain_0</name>
  <trkseg>
   <trkpt lon="6.000000" lat="45.000000"><ele>1000.0</ele></trkpt>
   <trkpt lon="6.000500" lat="45.005000"><ele>1050.5</ele></trkpt>
   <trkpt lon="6.001000" lat="45.010000"><ele>1100.0</ele></trkpt>
  </trkseg>
 </trk>
</gpx>
"""
        val result = classifyBRouterResponse(gpx) { GpxParser.parse(it.byteInputStream()).points }
        val points = (result as RoutingResult.Success).points
        assertEquals(3, points.size)
        assertEquals(45.0, points.first().latitude, 1e-9)
        assertEquals(6.0, points.first().longitude, 1e-9)
        assertEquals(1050.5, points[1].elevationMeters!!, 1e-9)
    }

    @Test
    fun maxRunningTimeIsSentOnlyWhenAsked() {
        val with = BRouterEngine.routeParams(Pts.A, Pts.B, 20)
        assertEquals("20", with.getString("maxRunningTime"))
        assertEquals("hiking-mountain", with.getString("profile"))
        assertEquals(lonlatsParam(Pts.A, Pts.B), with.getString("lonlats"))
        val without = BRouterEngine.routeParams(Pts.A, Pts.B, null)
        assertFalse(without.containsKey("maxRunningTime"))
        assertEquals("gpx", without.getString("trackFormat"))
    }

    @Test
    fun aTimeoutTextIsAnOtherErrorAndAOnePointGpxIsASuccessOfOnePoint() {
        // Lot G1 : un délai dépassé revient en texte (forme illustrative, celle du banc du 09/11) ; ni
        // profil ni carré : OtherError, message gardé tel quel.
        val timeout = "pass1 timeout after 20 seconds"
        assertEquals(RoutingResult.OtherError(timeout), classifyBRouterResponse(timeout) { error("not a GPX") })
        // Comportement existant, inchangé : un GPX d'un seul point passe en Success d'un point ; c'est
        // le moteur de revectorisation qui le compte comme un échec du tronçon.
        val onePoint = """<?xml version="1.0" encoding="UTF-8"?>
<gpx xmlns="http://www.topografix.com/GPX/1/1" creator="BRouter-1.7.10" version="1.1">
 <trk><trkseg><trkpt lon="6.000000" lat="45.000000"><ele>1000.0</ele></trkpt></trkseg></trk>
</gpx>
"""
        val result = classifyBRouterResponse(onePoint) { GpxParser.parse(it.byteInputStream()).points }
        assertEquals(1, (result as RoutingResult.Success).points.size)
    }
}
