package com.bivouac.app.gpximport

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.db.BivouacDatabase
import com.bivouac.app.data.db.PlanificationGpxStore
import com.bivouac.app.data.db.SavedTrackRepository
import com.bivouac.app.data.elevation.ElevationModel
import com.bivouac.app.data.elevation.GeoPosition
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.operations.ExclusiveOperations
import com.bivouac.app.route.EngineAvailability
import com.bivouac.app.route.LegMode
import com.bivouac.app.route.MarkedLevel
import com.bivouac.app.route.LegState
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RouteLeg
import com.bivouac.app.route.RoutePoint
import com.bivouac.app.route.RoutingEngine
import com.bivouac.app.route.RoutingResult
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-23 (lot G2) : « Rendre la trace modifiable » côté ViewModel de Planification, avec un faux
 * moteur de routage et un faux modèle de terrain (aucun réseau, aucun BRouter). Coordonnées
 * génériques, inventées : une ligne droite vers le nord, que le faux moteur suit exactement.
 */
@RunWith(RobolectricTestRunner::class)
class GpxImportMakeEditableTest {

    private class FakeModel : ElevationModel {
        override suspend fun elevationAt(latitude: Double, longitude: Double): Double? = 1000.0

        override suspend fun elevationsAt(points: List<GeoPosition>): List<Double?> = points.map { 1000.0 }
    }

    private class FakeEngine(
        var availability: EngineAvailability = EngineAvailability.BOUND,
        var answer: suspend (RoutePoint, RoutePoint) -> RoutingResult = { from, to ->
            RoutingResult.Success(listOf(TrackPoint(from.latitude, from.longitude, 1000.0, null), TrackPoint(to.latitude, to.longitude, 1100.0, null)))
        },
    ) : RoutingEngine {
        @Volatile var binds = 0
        @Volatile var unbinds = 0
        @Volatile var calls = 0

        override fun bind(): EngineAvailability {
            binds++
            return availability
        }

        override fun unbind() {
            unbinds++
        }

        override suspend fun route(
            from: RoutePoint,
            to: RoutePoint,
            maxRunningSeconds: Int?,
            variant: RouteVariant,
            markedLevel: MarkedLevel,
        ): RoutingResult {
            calls++
            return answer(from, to)
        }
    }

    private val application: Application = ApplicationProvider.getApplicationContext()
    private val engine = FakeEngine()
    private var built = 0
    private lateinit var viewModel: GpxImportViewModel

    private val line = HikeTrack(
        name = "Ligne",
        points = (0..4).map { TrackPoint(45.0 + it * 0.001, 6.0, 1000.0 + it * 10, null) },
    )

    @Before
    fun setUp() {
        BivouacDatabase.closeAndReset()
        application.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        PlanificationGpxStore.dir(application).deleteRecursively()
        ExclusiveOperations.resetForTests()
        viewModel = GpxImportViewModel(application, FakeModel()) {
            built++
            engine
        }
        viewModel.openCreatedRoute(line, "Ligne")
        waitUntil { viewModel.currentBankedId.value != null && ExclusiveOperations.current.value == null }
        viewModel.addBivouacPoint(2)
        waitUntil { viewModel.bivouacPoints.value.size == 1 }
    }

    @After
    fun tearDown() {
        ExclusiveOperations.resetForTests()
        BivouacDatabase.closeAndReset()
        application.deleteDatabase(BivouacDatabase.DATABASE_NAME)
        PlanificationGpxStore.dir(application).deleteRecursively()
    }

    private fun loaded() = viewModel.uiState.value as GpxImportUiState.Loaded

    private fun start() {
        viewModel.requestMakeEditable()
        assertTrue("dialogue d'entrée", viewModel.revecIntro.value)
        viewModel.startMakeEditable()
        assertFalse(viewModel.revecIntro.value)
    }

    @Test
    fun theIntroIsRefusedForATraceWithAnchors() {
        val draft = RouteDraft(
            listOf(RoutePoint(45.0, 6.0), RoutePoint(45.004, 6.0)),
            listOf(RouteLeg(1, LegMode.TRAILS, LegState.Computed(line.points))),
        )
        val withAnchors = draft.toHikeTrack("Parcours")!!
        assertNotNull(withAnchors.anchors)
        viewModel.openCreatedRoute(withAnchors, "Parcours")
        waitUntil { (viewModel.uiState.value as? GpxImportUiState.Loaded)?.track?.name == "Parcours" && ExclusiveOperations.current.value == null }
        viewModel.requestMakeEditable()
        assertFalse(viewModel.revecIntro.value)
        viewModel.dismissMakeEditable()
    }

    @Test
    fun aRefusedBindShowsTheBRouterDialogAndLaunchesNothing() {
        for ((availability, refusal) in listOf(
            EngineAvailability.NOT_INSTALLED to RoutingResult.NotInstalled,
            EngineAvailability.NOT_BINDABLE to RoutingResult.NotReady,
        )) {
            engine.availability = availability
            val unbinds = engine.unbinds
            start()
            assertEquals(refusal, viewModel.revecRefusal.value)
            assertNull("aucun calcul", viewModel.revecProgress.value)
            assertEquals(0, engine.calls)
            assertEquals(unbinds + 1, engine.unbinds)
            viewModel.dismissRevecRefusal()
            assertNull(viewModel.revecRefusal.value)
        }
        assertEquals("un moteur neuf à chaque geste", 2, built)
    }

    @Test
    fun anAbortShowsTheDialogOfItsCauseAndLeavesTheTraceAsItIs() {
        for (cause in listOf(RoutingResult.NotInstalled, RoutingResult.NotReady, RoutingResult.MissingTile("E6_N45"))) {
            engine.answer = { _, _ -> cause }
            val before = loaded().track
            val unbinds = engine.unbinds
            start()
            waitUntil { viewModel.revecRefusal.value != null && viewModel.revecProgress.value == null }
            assertEquals(cause, viewModel.revecRefusal.value)
            assertEquals(unbinds + 1, engine.unbinds)
            assertEquals(before, loaded().track)
            assertNull(viewModel.revecReady.value)
            viewModel.dismissRevecRefusal()
        }
    }

    @Test
    fun cancellingStopsEverythingLeavesTheTraceAndUnbinds() {
        engine.answer = { _, _ -> awaitCancellation() }
        val before = loaded().track
        val bivouacs = viewModel.bivouacPoints.value
        start()
        waitUntil { engine.calls == 1 }
        assertNotNull("le dialogue de progression est affiché", viewModel.revecProgress.value)
        viewModel.cancelMakeEditable()
        assertNull(viewModel.revecProgress.value)
        waitUntil { engine.unbinds == 1 }
        Thread.sleep(50)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(before, loaded().track)
        assertEquals(bivouacs, viewModel.bivouacPoints.value)
        assertNull(viewModel.revecReady.value)
        assertNull(viewModel.revecRefusal.value)
        assertFalse(viewModel.revecFailed.value)
    }

    @Test
    fun closingTheTraceDuringTheComputationOpensNothing() {
        engine.answer = { _, _ -> awaitCancellation() }
        start()
        waitUntil { engine.calls == 1 }
        viewModel.discardAndClose()
        waitUntil { engine.unbinds == 1 }
        Thread.sleep(50)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(viewModel.revecReady.value)
    }

    @Test
    fun doneWritesTheSessionThenAsksForNavigationAndUnbinds() {
        start()
        waitUntil { viewModel.revecReady.value != null }
        val result = viewModel.revecReady.value!!
        assertEquals(1, engine.binds)
        waitUntil { engine.unbinds == 1 }
        assertNull(viewModel.revecProgress.value)
        // Lot I : tout suit des sentiers aux deux seuils, tracés identiques : une seule variante.
        assertEquals(1, result.variants.size)
        assertEquals(listOf(LegMode.TRAILS), result.defaultVariant.legs.map { it.mode })
        assertEquals(0, result.defaultVariant.summary.straightLegCount)
        // La session est sur le disque, bivouacs compris, avant toute ouverture de l'écran de création.
        val session = runBlocking { SavedTrackRepository(application).loadLast() }!!
        assertEquals(line.points.map { it.latitude }, session.track.points.map { it.latitude })
        assertEquals(listOf(2), session.bivouacPoints.map { it.trackPointIndex })
        // La trace ouverte n'a pas changé.
        assertEquals(line.points, loaded().track.points)
        viewModel.consumeRevecReady()
        assertNull(viewModel.revecReady.value)
    }

    @Test
    fun theSavedResultIsANewEntryWithItsBivouacsAndTheOriginalIsUntouched() {
        val originalId = viewModel.currentBankedId.value!!
        // L'entrée d'origine telle qu'enregistrée (le bivouac posé est une modification en attente).
        val originalFile = PlanificationGpxStore.resolve(application, PlanificationGpxStore.bankedRelativePath(originalId))
        val originalBytes = originalFile.readBytes()
        val result = HikeTrack(name = "Ligne revue", points = line.points.map { it.copy(elevationMeters = 900.0) })

        viewModel.openCreatedRoute(result, "  Ligne revue  ", listOf(3))
        waitUntil { viewModel.bankedTraces.value.size == 2 && ExclusiveOperations.current.value == null }

        val newId = viewModel.currentBankedId.value!!
        assertNotEquals(originalId, newId)
        assertEquals("nom normalisé", "Ligne revue", loaded().track.name)
        assertEquals(listOf(3), viewModel.bivouacPoints.value.map { it.trackPointIndex })
        assertFalse("sans modification en attente", viewModel.dirty.value)
        assertTrue("l'entrée d'origine est intacte", originalBytes.contentEquals(originalFile.readBytes()))
        val session = runBlocking { SavedTrackRepository(application).loadLast() }!!
        assertEquals(newId, session.bankedId)
        assertEquals(listOf(3), session.bivouacPoints.map { it.trackPointIndex })
    }

    private fun waitUntil(timeoutMillis: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) {
                shadowOf(Looper.getMainLooper()).idle()
                return
            }
            Thread.sleep(5)
        }
        fail("condition jamais atteinte")
    }
}
