package com.bivouac.app.route

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.prefs.SettingsPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * RIC-23 : ce que l'écran de création lit. [totalStats] est null tant que l'assemblage est refusé
 * (un tronçon en calcul ou en échec) : ce que le bandeau montre pendant ce temps est un choix de
 * l'écran.
 */
data class RouteCreationState(
    val draft: RouteDraft,
    val canUndo: Boolean,
    val totalStats: TrackStats?,
)

/**
 * RIC-23 : porte le brouillon de l'écran de création de parcours (lot B), sans écran.
 *
 * - Liaison à BRouter à la création ([availability]), déliaison à la destruction ; [refreshEngine]
 *   la retente, au retour du magasin d'applications par exemple.
 * - Survie à la mort du processus : le squelette du brouillon (points et modes, quelques dizaines
 *   d'octets) est tenu à jour dans le [SavedStateHandle] ; à la recréation, il est restauré et
 *   tous les tronçons repartent en calcul. La pile d'annulation, elle, ne survit pas.
 * - Chiffres sur la calibration active de l'utilisateur, comme la Planification.
 *
 * Le constructeur public (Application, SavedStateHandle) est celui qu'utilise la fabrique par
 * défaut de `viewModel()` ; l'autre sert aux tests, avec un faux moteur.
 */
class RouteCreationViewModel internal constructor(
    application: Application,
    savedStateHandle: SavedStateHandle,
    private val engine: RoutingEngine,
) : AndroidViewModel(application) {

    constructor(application: Application, savedStateHandle: SavedStateHandle) :
        this(application, savedStateHandle, BRouterEngine(application))

    // Liée avant toute restauration : les tronçons restaurés partent en calcul aussitôt.
    private val _availability = MutableStateFlow(engine.bind())
    val availability: StateFlow<EngineAvailability> = _availability.asStateFlow()

    private val controller = RouteDraftController(engine, viewModelScope)

    val activeCalibration: StateFlow<SpeedCalibration> = SettingsPreferences(application).effectiveCalibration
        .stateIn(viewModelScope, SharingStarted.Eagerly, SpeedCalibration.DEFAULT)

    val state: StateFlow<RouteCreationState> = combine(
        controller.draft, controller.canUndo, activeCalibration,
    ) { draft, canUndo, calibration ->
        RouteCreationState(draft, canUndo, draft.totalStats(calibration))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RouteCreationState(RouteDraft.EMPTY, false, null))

    init {
        savedStateHandle.get<ByteArray>(KEY_SKELETON)?.let(RouteSkeleton::decode)?.let(controller::restore)
        viewModelScope.launch {
            controller.draft.map { it.skeleton() }.distinctUntilChanged().collect {
                savedStateHandle[KEY_SKELETON] = it.encode()
            }
        }
    }

    fun refreshEngine() {
        _availability.value = engine.bind()
    }

    fun addPoint(point: RoutePoint): Boolean = controller.addPoint(point)

    fun insertPoint(legIndex: Int, point: RoutePoint): Boolean = controller.insertPoint(legIndex, point)

    fun movePoint(index: Int, point: RoutePoint): Boolean = controller.movePoint(index, point)

    fun deletePoint(index: Int): Boolean = controller.deletePoint(index)

    fun setLegMode(legIndex: Int, mode: LegMode): Boolean = controller.setLegMode(legIndex, mode)

    fun closeLoop(): Boolean = controller.closeLoop()

    fun undo(): Boolean = controller.undo()

    fun retryFailedLegs(): Boolean = controller.retryFailedLegs()

    /** En-tête de la fenêtre d'un tronçon : longueur, D+, D-. */
    fun legStats(legIndex: Int): TrackStats? = controller.draft.value.legStats(legIndex, activeCalibration.value)

    /** En-tête de la fenêtre d'un point : son altitude. */
    fun pointElevation(index: Int): Double? = controller.draft.value.pointElevation(index)

    /** La trace à remettre à GpxImportViewModel.openCreatedRoute ; null si l'assemblage est refusé. */
    fun toHikeTrack(name: String): HikeTrack? = controller.draft.value.toHikeTrack(name)

    override fun onCleared() {
        engine.unbind()
    }

    private companion object {
        const val KEY_SKELETON = "route_draft_skeleton"
    }
}
