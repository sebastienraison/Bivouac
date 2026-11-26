package com.bivouac.app.route

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.prefs.SettingsPreferences
import com.bivouac.app.route.Pts.A
import com.bivouac.app.route.Pts.B
import com.bivouac.app.route.Pts.C
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * RIC-258 (lot R2b) : « Itinéraire par défaut » est le mode en cours de tout brouillon qui commence (nouveau
 * parcours, parcours rouvert, trace rendue modifiable), jamais celui d'une restauration ni d'une création
 * déjà ouverte ; et le choix « Ne plus afficher » de l'aide, une fois par création.
 */
@RunWith(RobolectricTestRunner::class)
class RouteCreationViewModelDefaultVariantTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun reset() {
        SettingsPreferences.resetCache()
    }

    @After
    fun tearDown() {
        SettingsPreferences.resetCache()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition() && System.currentTimeMillis() < deadline) {
            idle()
            Thread.sleep(20)
        }
        assertTrue("$what n'est pas arrivé", condition())
    }

    private fun setDefault(variant: RouteVariant) = runBlocking { SettingsPreferences(application).setRouteDefaultVariant(variant) }

    private fun tp(lat: Double, lon: Double) = TrackPoint(lat, lon, 1000.0, null)

    private val savedDraft = RouteDraft(
        listOf(A, B, C),
        listOf(
            RouteLeg(1, LegMode.TRAILS, LegState.Computed(listOf(tp(45.0, 6.0), tp(45.005, 6.001), tp(45.01, 6.0)))),
            RouteLeg(2, LegMode.TRAILS, LegState.Computed(listOf(tp(45.01, 6.0), tp(45.01, 6.005), tp(45.01, 6.01)))),
        ),
    )
    private val savedTrack = savedDraft.toHikeTrack("Boucle")!!

    /** Une entrée qui ne répond qu'une fois la barrière levée : le réglage a le temps d'arriver avant le chargement. */
    private class GatedSource(private val entry: EditedEntry, private val gate: CompletableDeferred<Unit>) : EditedEntrySource {
        override suspend fun open(id: String): EditedEntry? {
            gate.await()
            return entry
        }
    }

    @Test
    fun theDefaultIsClassicWhenNothingIsSet() {
        val vm = RouteCreationViewModel(application, SavedStateHandle(), ImmediateRoutingEngine())
        vm.addPoint(A)
        vm.addPoint(B)
        idle()
        assertEquals(RouteVariant.CLASSIC, vm.state.value.currentVariant)
    }

    @Test
    fun aNewRouteStartsInTheDefaultVariantAndItsLegsAreComputedInIt() {
        setDefault(RouteVariant.MARKED)
        val engine = FakeRoutingEngine()
        val vm = RouteCreationViewModel(application, SavedStateHandle(), engine)
        await("le réglage") { vm.defaultVariantSetting.value == RouteVariant.MARKED }
        vm.addPoint(A)
        vm.addPoint(B)
        idle()
        assertEquals(RouteVariant.MARKED, vm.state.value.currentVariant)
        assertEquals("le premier tronçon part dans l'itinéraire par défaut", RouteVariant.MARKED, engine.calls.first().variant)
    }

    @Test
    fun aChangeDoesNotActOnACreationAlreadyOpen() {
        val vm = RouteCreationViewModel(application, SavedStateHandle(), ImmediateRoutingEngine())
        vm.addPoint(A)
        vm.addPoint(B)
        idle()
        setDefault(RouteVariant.SHORTEST)
        await("le réglage") { vm.defaultVariantSetting.value == RouteVariant.SHORTEST }
        vm.addPoint(C)
        idle()
        assertEquals(RouteVariant.CLASSIC, vm.state.value.currentVariant)
        assertTrue(vm.state.value.draft.legs.all { it.variant == RouteVariant.CLASSIC })
    }

    @Test
    fun aReopenedRouteOrATraceMadeEditableStartsInTheDefaultVariant() {
        for (fromSession in listOf(false, true)) {
            SettingsPreferences.resetCache()
            setDefault(RouteVariant.AVOID_ROADS)
            val gate = CompletableDeferred<Unit>()
            val handle = SavedStateHandle().apply {
                set(RouteCreationViewModel.ARG_BANKED_ID, "id-1")
                if (fromSession) set(RouteCreationViewModel.ARG_FROM_SESSION, true)
            }
            val vm = RouteCreationViewModel(
                application,
                handle,
                ImmediateRoutingEngine(),
                GatedSource(EditedEntry("id-1", "Boucle", savedTrack, emptyList()), gate),
            )
            await("le réglage") { vm.defaultVariantSetting.value == RouteVariant.AVOID_ROADS }
            gate.complete(Unit)
            await("le brouillon") { vm.state.value.draft.isComplete }
            assertEquals("session = $fromSession", RouteVariant.AVOID_ROADS, vm.state.value.currentVariant)
            assertFalse(vm.state.value.canUndo)
        }
    }

    @Test
    fun aRestoredDraftKeepsTheVariantOfItsSkeletonWhateverTheSetting() {
        val handle = SavedStateHandle()
        val vm = RouteCreationViewModel(application, handle, ImmediateRoutingEngine())
        vm.addPoint(A)
        vm.addPoint(B)
        idle()
        vm.retainVariant(0, RouteVariant.SHORTEST)
        idle()
        setDefault(RouteVariant.MARKED)

        val restored = RouteCreationViewModel(application, handle, ImmediateRoutingEngine())
        await("le réglage") { restored.defaultVariantSetting.value == RouteVariant.MARKED }
        idle()
        assertEquals(RouteVariant.SHORTEST, restored.state.value.currentVariant)
    }

    @Test
    fun theHelpOpensOnceAtTheFirstLabelsAndNeverAfterNeverShowAgain() {
        val handle = SavedStateHandle()
        val vm = RouteCreationViewModel(application, handle, ImmediateRoutingEngine())
        assertFalse("sans étiquette", vm.claimAutoHelp(labelsShown = false))
        assertTrue("à la première apparition", vm.claimAutoHelp(labelsShown = true))
        assertFalse("une fois par création", vm.claimAutoHelp(labelsShown = true))
        val rotated = RouteCreationViewModel(application, handle, ImmediateRoutingEngine())
        assertFalse("le drapeau suit le brouillon restauré", rotated.claimAutoHelp(labelsShown = true))

        val another = RouteCreationViewModel(application, SavedStateHandle(), ImmediateRoutingEngine())
        another.setHelpHidden()
        await("le choix") { another.helpHidden.value }
        assertFalse("jamais après « Ne plus afficher »", another.claimAutoHelp(labelsShown = true))
        val next = RouteCreationViewModel(application, SavedStateHandle(), ImmediateRoutingEngine())
        await("le choix retenu") { next.helpHidden.value }
        assertFalse(next.claimAutoHelp(labelsShown = true))
    }
}
