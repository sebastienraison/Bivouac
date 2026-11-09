package com.bivouac.app.route

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.bivouac.app.BuildConfig
import com.bivouac.app.data.elevation.CopernicusGlo30
import com.bivouac.app.data.elevation.HttpRangeFetcher
import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.prefs.SettingsPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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
    /** Mode modification seulement, et une fois l'entrée lue ; null à la création. */
    val edit: RouteEditState? = null,
    /** Lot F1 : tronçons droits « sans altitude » ([missingElevationLegCount]) ; 0 tant que [totalStats] est null. */
    val missingElevationLegs: Int = 0,
)

/**
 * RIC-23 (lot D) : ce que le mode modification ajoute à l'état. [bivouacs] : les positions
 * d'origine des bivouacs de l'entrée (jamais celles d'après replacement). [modified] : modification
 * réelle, voir [isRealChange].
 */
data class RouteEditState(val bivouacs: List<TrackPoint>, val modified: Boolean)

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
    private val entries: EditedEntrySource,
    straightLegs: StraightLegBuilder = StraightLegBuilder.WITHOUT_MODEL,
) : AndroidViewModel(application) {

    constructor(application: Application, savedStateHandle: SavedStateHandle) :
        this(
            application,
            savedStateHandle,
            BRouterEngine(application),
            // Lot D3 : partie de la trace ouverte, l'entrée est la session sur le disque, pas la banque.
            if (savedStateHandle.get<Boolean>(ARG_FROM_SESSION) == true) {
                SessionEditedEntrySource(application)
            } else {
                BankedEditedEntrySource(application)
            },
            terrainStraightLegs(application),
        )

    internal constructor(application: Application, savedStateHandle: SavedStateHandle, engine: RoutingEngine) :
        this(application, savedStateHandle, engine, BankedEditedEntrySource(application))

    /**
     * Mode modification : l'id de l'entrée de la banque, argument de navigation (le SavedStateHandle
     * le porte, donc il survit à la mort du processus). Null à la création.
     */
    val editedBankedId: String? = savedStateHandle.get<String>(ARG_BANKED_ID)

    /**
     * Lot D3 : la modification est partie de la trace ouverte (argument de navigation, donc survivant
     * à la mort du processus) : l'entrée de départ est la session, voir [SessionEditedEntrySource].
     */
    val editsSession: Boolean = editedBankedId != null && savedStateHandle.get<Boolean>(ARG_FROM_SESSION) == true

    /** L'entrée lue et le squelette du brouillon à l'ouverture, une fois chargés (mode modification). */
    private class EditBase(val entry: EditedEntry, val baseline: RouteSkeleton)

    private val editBase = MutableStateFlow<EditBase?>(null)

    private val _editUnavailable = MutableStateFlow(false)

    /** Mode modification : l'entrée n'a plus de points d'appui valides (ou n'existe plus) : l'écran se ferme. */
    val editUnavailable: StateFlow<Boolean> = _editUnavailable.asStateFlow()

    private val _pendingEditPlan = MutableStateFlow<EditSavePlan?>(null)

    /** Le plan en attente du dialogue des bivouacs retirés ; null hors dialogue. */
    val pendingEditPlan: StateFlow<EditSavePlan?> = _pendingEditPlan.asStateFlow()

    // Liée avant toute restauration : les tronçons restaurés partent en calcul aussitôt.
    private val _availability = MutableStateFlow(engine.bind())
    val availability: StateFlow<EngineAvailability> = _availability.asStateFlow()

    private val controller = RouteDraftController(engine, viewModelScope, straightLegs)

    val activeCalibration: StateFlow<SpeedCalibration> = SettingsPreferences(application).effectiveCalibration
        .stateIn(viewModelScope, SharingStarted.Eagerly, SpeedCalibration.DEFAULT)

    val state: StateFlow<RouteCreationState> = combine(
        controller.draft, controller.canUndo, activeCalibration, editBase,
    ) { draft, canUndo, calibration, base ->
        val edit = base?.let { b ->
            RouteEditState(
                bivouacs = b.entry.bivouacIndices.mapNotNull { b.entry.track.points.getOrNull(it) },
                modified = isRealChange(draft, b.baseline),
            )
        }
        val total = draft.totalStats(calibration)
        RouteCreationState(draft, canUndo, total, edit, if (total != null) draft.missingElevationLegCount() else 0)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RouteCreationState(RouteDraft.EMPTY, false, null))

    // Mode modification : vrai dès que le brouillon vient de l'entrée (chargé, ou restauré après la
    // mort du processus). Écrit dans le handle avec le squelette, jamais avant lui.
    private var editDraftReady = false

    init {
        // Ordre en mode modification : 1. la restauration (le squelette tenu à jour dans le handle
        // prend le pas sur le fichier : c'est le travail de l'utilisateur) ; 2. seulement sans elle,
        // le chargement de l'entrée dans le brouillon. Dans les deux cas l'entrée est relue ensuite,
        // pour ses bivouacs et pour la comparaison « modification réelle ». Le squelette n'est une
        // restauration en mode modification que si le brouillon avait déjà été chargé : sinon c'est
        // celui, vide, de l'instant d'avant le chargement.
        val skeleton = savedStateHandle.get<ByteArray>(KEY_SKELETON)?.let(RouteSkeleton::decode)
        val restored = skeleton != null && (editedBankedId == null || savedStateHandle.get<Boolean>(KEY_EDIT_LOADED) == true)
        if (restored && skeleton != null) {
            controller.restore(skeleton)
            editDraftReady = editedBankedId != null
        }
        viewModelScope.launch {
            controller.draft.map { it.skeleton() }.distinctUntilChanged().collect {
                savedStateHandle[KEY_SKELETON] = it.encode()
                if (editDraftReady) savedStateHandle[KEY_EDIT_LOADED] = true
            }
        }
        editedBankedId?.let { id -> viewModelScope.launch { openEntry(id, alreadyRestored = restored) } }
    }

    private suspend fun openEntry(id: String, alreadyRestored: Boolean) {
        val entry = try {
            entries.open(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val fromFile = entry?.let { RouteDraft.fromHikeTrack(it.track) }
        if (entry == null || fromFile == null) {
            _editUnavailable.value = true
            return
        }
        if (!alreadyRestored) {
            if (!controller.load(fromFile)) {
                _editUnavailable.value = true
                return
            }
            editDraftReady = true
        }
        // Après le brouillon : jamais un état « entrée lue » devant un brouillon encore vide.
        editBase.value = EditBase(entry, fromFile.skeleton())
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

    /** Lot F1 : la mention d'altitude de la fenêtre d'un tronçon droit ; null hors tronçon droit calculé. */
    fun legElevation(legIndex: Int): StraightLegElevation? = controller.draft.value.straightLegElevation(legIndex)

    /** En-tête de la fenêtre d'un point : son altitude. */
    fun pointElevation(index: Int): Double? = controller.draft.value.pointElevation(index)

    /**
     * Mode modification : la suite d'un appui sur « Enregistrer », voir [decideEditSave]. Rien n'est
     * écrit ici : l'écriture est faite par la Planification, sous le verrou d'opérations longues.
     */
    fun decideEditSave(): EditSaveDecision {
        val base = editBase.value
        return decideEditSave(controller.draft.value, base?.entry, base?.baseline)
    }

    /** Pose (dialogue des bivouacs retirés) ou retire (null) le plan en attente. */
    fun setPendingEditPlan(plan: EditSavePlan?) {
        _pendingEditPlan.value = plan
    }

    /** La trace à remettre à GpxImportViewModel.openCreatedRoute ; null si l'assemblage est refusé. */
    fun toHikeTrack(name: String): HikeTrack? = controller.draft.value.toHikeTrack(name)

    override fun onCleared() {
        engine.unbind()
    }

    companion object {
        private const val KEY_SKELETON = "route_draft_skeleton"
        private const val KEY_EDIT_LOADED = "route_edit_loaded"

        /** Argument de navigation optionnel : l'id de l'entrée de la banque à rééditer. */
        const val ARG_BANKED_ID = "bankedId"

        /** Argument de navigation optionnel (lot D3) : vrai quand la modification part de la trace ouverte. */
        const val ARG_FROM_SESSION = "fromSession"

        /**
         * Lot F1 : les tronçons droits prennent l'altitude de Copernicus GLO-30, fonction non libre :
         * l'interrupteur est relu à chaque tronçon, pas une fois à l'ouverture de l'écran.
         */
        private fun terrainStraightLegs(application: Application): StraightLegBuilder {
            val settings = SettingsPreferences(application)
            val model = CopernicusGlo30(application.cacheDir, HttpRangeFetcher(HttpRangeFetcher.userAgent(BuildConfig.VERSION_NAME)))
            return StraightLegBuilder(model) { !settings.nonFreeFeaturesDisabled.first() }
        }
    }
}
