package com.bivouac.app.route

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-23 : ce qui, dans BRouterEngine, se vérifie sans appareil : BRouter absent, les deux
 * intents, les paramètres d'appel. La lecture du json est dans BRouterJsonTest. La liaison réelle et la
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
    fun maxRunningTimeIsSentOnlyWhenAsked() {
        val with = BRouterEngine.routeParams(Pts.A, Pts.B, 20)
        assertEquals("20", with.getString("maxRunningTime"))
        assertEquals("hiking-mountain", with.getString("profile"))
        assertEquals(lonlatsParam(Pts.A, Pts.B), with.getString("lonlats"))
        val without = BRouterEngine.routeParams(Pts.A, Pts.B, null)
        assertFalse(without.containsKey("maxRunningTime"))
        assertEquals("json", without.getString("trackFormat"))
    }

    @Test
    fun aTimeoutTextIsAnOtherErrorAndAOnePointJsonIsASuccessOfOnePoint() {
        // Lot G1 : un délai dépassé revient en texte (forme illustrative, celle du banc du 09/11) ; ni
        // profil ni carré : OtherError, message gardé tel quel.
        val timeout = "pass1 timeout after 20 seconds"
        assertEquals(RoutingResult.OtherError(timeout), classifyBRouterResponse(timeout) { error("not a json") })
        // Comportement existant, inchangé : un tracé d'un seul point passe en Success d'un point ; c'est
        // le moteur de revectorisation qui le compte comme un échec du tronçon.
        val onePoint = """{"type":"FeatureCollection","features":[{"type":"Feature","properties":{},
            "geometry":{"type":"LineString","coordinates":[[6.000000,45.000000,1000.0]]}}]}"""
        val result = classifyBRouterResponse(onePoint, BRouterJson::read)
        assertEquals(1, (result as RoutingResult.Success).points.size)
    }
}
