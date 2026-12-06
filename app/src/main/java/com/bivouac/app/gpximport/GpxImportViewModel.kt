package com.bivouac.app.gpximport

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bivouac.app.BuildConfig
import com.bivouac.app.R
import com.bivouac.app.data.db.BankedTrackEntity
import com.bivouac.app.data.db.BankedTrackRepository
import com.bivouac.app.data.db.SavedTrackRepository
import com.bivouac.app.data.elevation.CopernicusGlo30
import com.bivouac.app.data.elevation.ElevationModel
import com.bivouac.app.data.elevation.HttpRangeFetcher
import com.bivouac.app.data.gpx.ElevationAvailability
import com.bivouac.app.data.gpx.GpxParser
import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.gpx.TrackStatsCalculator
import com.bivouac.app.data.model.BivouacPoint
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.Segment
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.model.reversedBivouacPoints
import com.bivouac.app.data.model.reversedTrack
import com.bivouac.app.data.operations.ExclusiveOperation
import com.bivouac.app.data.operations.ExclusiveOperations
import com.bivouac.app.data.operations.exclusiveOperationRefusalMessage
import com.bivouac.app.data.prefs.MapLayerPreferences
import com.bivouac.app.data.prefs.SettingsPreferences
import com.bivouac.app.route.BRouterEngine
import com.bivouac.app.route.EditedRouteRequest
import com.bivouac.app.route.EngineAvailability
import com.bivouac.app.route.RoutingEngine
import com.bivouac.app.route.RoutingResult
import com.bivouac.app.route.StraightLegBuilder
import com.bivouac.app.route.revec.RevecResult
import com.bivouac.app.route.revec.Revectorizer
import com.bivouac.app.ui.components.WriteFailure
import com.bivouac.app.ui.components.runWriting
import com.bivouac.app.ui.map.MapLayer
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface GpxImportUiState {
    data object Idle : GpxImportUiState
    data object Loading : GpxImportUiState
    data class Loaded(val track: HikeTrack, val stats: TrackStats) : GpxImportUiState
    data class Error(val message: String) : GpxImportUiState
}

enum class NameDialogPurpose { FIRST_SAVE, RENAME, RENAME_FROM_LIST, DUPLICATE, SAVE_THEN_CLOSE }

// RIC-27: pourquoi la fermeture est bloquée : modifications non enregistrées sur une trace déjà
// banquée, ou trace jamais banquée du tout (même sans modification depuis son ouverture).
enum class CloseConfirmationReason { DIRTY, NEVER_SAVED }

data class NameDialogRequest(val suggestedName: String, val purpose: NameDialogPurpose, val targetId: String? = null)

sealed interface DeleteTarget {
    val id: String
    val name: String

    data class Current(override val id: String, override val name: String) : DeleteTarget
    data class FromList(override val id: String, override val name: String) : DeleteTarget
}

/**
 * [elevationModel] (RIC-23, lot F2) : le modèle de terrain de l'estimation d'altitude, une seule
 * instance par ViewModel ; le constructeur public (celui de la fabrique par défaut de `viewModel()`)
 * construit celui de la création de parcours, l'autre sert aux tests, avec un faux modèle.
 *
 * [routingEngineFactory] (lot G2) : le moteur de routage de « Rendre la trace modifiable », construit
 * à la demande, un par calcul ; BRouter en vrai, un faux moteur dans les tests.
 */
class GpxImportViewModel internal constructor(
    application: Application,
    private val elevationModel: ElevationModel,
    private val routingEngineFactory: () -> RoutingEngine = { BRouterEngine(application) },
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application,
        CopernicusGlo30(application.cacheDir, HttpRangeFetcher(HttpRangeFetcher.userAgent(BuildConfig.VERSION_NAME))),
    )

    private companion object {
        const val TAG = "GpxImportViewModel"
    }

    private val repository = SavedTrackRepository(application)
    private val bankRepository = BankedTrackRepository(application)
    private val mapLayerPreferences = MapLayerPreferences(application)
    private val settingsPreferences = SettingsPreferences(application)

    // Satellite falls back to the free default the instant non-free features get disabled, even
    // though the stored preference is left untouched: re-enabling later restores the user's
    // actual choice instead of having silently overwritten it.
    val selectedLayer: StateFlow<MapLayer> = combine(
        mapLayerPreferences.selectedLayer,
        settingsPreferences.nonFreeFeaturesDisabled,
    ) { layer, nonFreeDisabled ->
        if (nonFreeDisabled && layer == MapLayer.SATELLITE) MapLayer.HIKING else layer
    }.stateIn(viewModelScope, SharingStarted.Eagerly, MapLayer.HIKING)

    val nonFreeFeaturesDisabled: StateFlow<Boolean> = settingsPreferences.nonFreeFeaturesDisabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // BIV-16 Vitesse personnalisée: whichever calibration (Manuel/Auto/Sélection) is currently
    // active, applied to every TrackStatsCalculator.compute() call below.
    val activeCalibration: StateFlow<SpeedCalibration> = settingsPreferences.effectiveCalibration
        .stateIn(viewModelScope, SharingStarted.Eagerly, SpeedCalibration.DEFAULT)

    fun setSelectedLayer(layer: MapLayer) {
        viewModelScope.launch { mapLayerPreferences.setSelectedLayer(layer) }
    }

    private val _uiState = MutableStateFlow<GpxImportUiState>(GpxImportUiState.Idle)
    val uiState: StateFlow<GpxImportUiState> = _uiState.asStateFlow()

    private val _bivouacPoints = MutableStateFlow<List<BivouacPoint>>(emptyList())
    val bivouacPoints: StateFlow<List<BivouacPoint>> = _bivouacPoints.asStateFlow()

    // Live position of a point currently being dragged on the map, kept separate from
    // [bivouacPoints] so the segments table can reflect it in real time without feeding back into
    // HikeMapView: that would tear down and recreate the marker mid-gesture and break the drag.
    private val _dragPreview = MutableStateFlow<Pair<String, Int>?>(null)

    // Bivouac points with the currently dragged one (if any) at its live preview position,
    // shared by the segments table and the elevation profile marker, both of which should track
    // the gesture in real time rather than only jump on release.
    val effectiveBivouacPoints: StateFlow<List<BivouacPoint>> = combine(_bivouacPoints, _dragPreview) { points, preview ->
        applyDragPreview(points, preview)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // RIC-114, RIC-265 : les bornes suivent le glissement en cours (effectiveBivouacPoints) ; la
    // série est celle de la trace entière, sans coupure : segments et total la lisent, et leur somme
    // tombe exactement sur le total, glissement en cours compris.
    val segments: StateFlow<List<Segment>> = combine(
        _uiState, effectiveBivouacPoints, activeCalibration,
    ) { state, points, calibration ->
        val track = (state as? GpxImportUiState.Loaded)?.track
        if (track == null || points.isEmpty()) return@combine emptyList()
        planificationSegments(track.points, points, calibration)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // --- Banque de traces ---
    // The auto-save above (repository / SavedTrackEntity) is an invisible safety net against a
    // crash or restart. This section is the deliberate, named collection the user explicitly
    // saves to: a separate table and a separate mechanism, on purpose (see CONCEPTION notes).

    private val _dirty = MutableStateFlow(false)
    val dirty: StateFlow<Boolean> = _dirty.asStateFlow()

    private val _currentBankedId = MutableStateFlow<String?>(null)
    val currentBankedId: StateFlow<String?> = _currentBankedId.asStateFlow()

    private val _bankedTraces = MutableStateFlow<List<BankedTrackEntity>>(emptyList())
    val bankedTraces: StateFlow<List<BankedTrackEntity>> = _bankedTraces.asStateFlow()

    // Même motif que JournalViewModel.tracksLoaded : tant que la toute première lecture Room n'a
    // pas abouti, bankedTraces vaut encore emptyList() par construction, indiscernable d'une
    // banque vraiment vide. Sans ce drapeau, l'écran "Aucune trace en préparation" flashait au
    // tout premier lancement : le temps de cette lecture ET de restoreLastTrack, alors qu'une
    // session précédente était bel et bien sur le point d'être restaurée.
    private val _bankedTracesLoaded = MutableStateFlow(false)
    val bankedTracesLoaded: StateFlow<Boolean> = _bankedTracesLoaded.asStateFlow()

    private val _nameDialogRequest = MutableStateFlow<NameDialogRequest?>(null)
    val nameDialogRequest: StateFlow<NameDialogRequest?> = _nameDialogRequest.asStateFlow()

    private val _closeConfirmationReason = MutableStateFlow<CloseConfirmationReason?>(null)
    val closeConfirmationReason: StateFlow<CloseConfirmationReason?> = _closeConfirmationReason.asStateFlow()

    private val _deleteTarget = MutableStateFlow<DeleteTarget?>(null)
    val deleteTarget: StateFlow<DeleteTarget?> = _deleteTarget.asStateFlow()

    // RIC-127 (suite) : un GPX illisible dans la banque échoue en restant sur la liste (Idle),
    // avec ce message en popup par-dessus : même patron que RestoreOutcome.Error côté Réglages.
    // GpxImportUiState.Error écrase tout l'écran, ce qui convient à restoreLastTrack (rien à
    // perdre au démarrage) mais pas ici : la liste contient d'autres traces valides, un
    // remplacement complet les ferait disparaître pour rien.
    private val _bankOpenError = MutableStateFlow<String?>(null)
    val bankOpenError: StateFlow<String?> = _bankOpenError.asStateFlow()

    fun dismissBankOpenError() {
        _bankOpenError.value = null
    }

    // RIC-23 (lot D2) : l'échec d'une écriture demandée par l'utilisateur (enregistrer, dupliquer,
    // renommer, modifier un parcours), message commun à tous les gestes : voir WriteFailure. Posé
    // APRÈS que l'état d'avant le geste a été conservé ; l'écran l'affiche en popup par-dessus.
    private val _writeFailure = MutableStateFlow<WriteFailure?>(null)
    val writeFailure: StateFlow<WriteFailure?> = _writeFailure.asStateFlow()

    fun dismissWriteFailure() {
        _writeFailure.value = null
    }

    /** Pour les écritures faites par l'écran lui-même (export GPX) : même message, même dialogue. */
    fun reportWriteFailure(error: Throwable) {
        _writeFailure.value = WriteFailure.of(error)
    }

    // --- RIC-23 (lot F2) : altitude estimée par le modèle de terrain ---

    private val _elevationEstimateOffer = MutableStateFlow(false)

    /** La proposition faite à l'import d'une trace sans altitude : vrai tant que le dialogue attend la réponse. */
    val elevationEstimateOffer: StateFlow<Boolean> = _elevationEstimateOffer.asStateFlow()

    private val _elevationEstimating = MutableStateFlow(false)

    /** Une estimation est en cours (téléchargement des tuiles) : l'écran le montre. */
    val elevationEstimating: StateFlow<Boolean> = _elevationEstimating.asStateFlow()

    private val _elevationEstimateFailed = MutableStateFlow(false)

    /** Le modèle n'a pas pu répondre : la trace est restée telle quelle ; l'écran le dit. */
    val elevationEstimateFailed: StateFlow<Boolean> = _elevationEstimateFailed.asStateFlow()

    private var estimationJob: Job? = null

    /** Refus de la proposition (bouton, fermeture par l'extérieur ou retour système). */
    fun declineElevationEstimate() {
        _elevationEstimateOffer.value = false
    }

    fun dismissElevationEstimateFailure() {
        _elevationEstimateFailed.value = false
    }

    /** L'utilisateur interrompt l'estimation en cours : rien ne s'applique, aucun message. */
    fun cancelElevationEstimate() {
        estimationJob?.cancel()
    }

    /**
     * Estime l'altitude de la trace ouverte (bouton de la proposition, ou entrée du menu ⋮), voir
     * [estimateTrackElevation]. Le réglage non libre est relu à cet instant. Échec (un seul point sans
     * réponse) : la trace ne change pas, [elevationEstimateFailed] passe à vrai. Succès : trace
     * recopiée (altitudes, marqueur), statistiques et segments recalculés, session persistée ; si la
     * trace est une entrée de la banque SANS modification en attente, l'entrée est réécrite (une
     * modification en attente resterait sinon enregistrée à l'insu de l'utilisateur : la trace reste
     * alors « non enregistrée »). Le résultat n'est appliqué que si la trace ouverte est encore celle
     * du départ ; l'abandon du ViewModel (écran quitté) interrompt tout.
     */
    fun estimateElevation() {
        val start = _uiState.value as? GpxImportUiState.Loaded ?: return
        if (estimationJob?.isActive == true) return
        _elevationEstimateOffer.value = false
        _elevationEstimating.value = true
        estimationJob = viewModelScope.launch {
            try {
                val estimate = withContext(Dispatchers.IO) {
                    estimateTrackElevation(start.track, elevationModel) { !settingsPreferences.nonFreeFeaturesDisabled.first() }
                }
                when (estimate) {
                    ElevationEstimate.Disabled -> Unit
                    ElevationEstimate.Unavailable -> _elevationEstimateFailed.value = true
                    is ElevationEstimate.Done -> {
                        val stats = withContext(Dispatchers.Default) { computeTotalStats(estimate.track.points) }
                        applyEstimatedElevation(start, estimate.track, stats)
                    }
                }
            } finally {
                _elevationEstimating.value = false
            }
        }
    }

    private suspend fun applyEstimatedElevation(start: GpxImportUiState.Loaded, track: HikeTrack, stats: TrackStats) {
        // Une autre trace (ou plus aucune) à l'écran depuis le départ : le résultat ne la concerne pas.
        val current = _uiState.value as? GpxImportUiState.Loaded ?: return
        if (current.track.points !== start.track.points) return
        val bankedId = _currentBankedId.value
        val points = _bivouacPoints.value
        val rewriteEntry = bankedId != null && !_dirty.value
        if (rewriteEntry) {
            val name = _bankedTraces.value.firstOrNull { it.id == bankedId }?.name ?: track.name ?: ""
            val saved = runWriting(TAG, "Échec de la réécriture d'une trace de la banque après l'estimation d'altitude") { // i18n-ok : message de journal, jamais affiché
                withContext(Dispatchers.IO) { bankRepository.save(bankedId, name, track, points, stats) }
            }
            saved.exceptionOrNull()?.let {
                // Écriture sûre : l'entrée est intacte ; la trace ouverte reste telle quelle.
                _writeFailure.value = WriteFailure.of(it)
                return
            }
        }
        _uiState.value = current.copy(track = track, stats = stats)
        persistCurrentStateNow()
        if (rewriteEntry) refreshBankedTraces()
    }

    // --- RIC-23 (lot G2) : rendre la trace modifiable (revectorisation) ---

    private val _revecIntro = MutableStateFlow(false)

    /** Le dialogue d'entrée attend la réponse. */
    val revecIntro: StateFlow<Boolean> = _revecIntro.asStateFlow()

    private val _revecProgress = MutableStateFlow<RevecProgress?>(null)

    /** Le calcul est en cours (dialogue de progression) ; null sinon. */
    internal val revecProgress: StateFlow<RevecProgress?> = _revecProgress.asStateFlow()

    private val _revecRefusal = MutableStateFlow<RoutingResult?>(null)

    /**
     * BRouter a refusé : absent ou non liable à l'entrée, ou abandon du moteur (`NotInstalled`,
     * `NotReady`, `MissingTile`) ; l'écran montre le dialogue BRouter du lot B. Null sinon.
     */
    val revecRefusal: StateFlow<RoutingResult?> = _revecRefusal.asStateFlow()

    private val _revecFailed = MutableStateFlow(false)

    /** Échec d'une autre nature (exception hors annulation) : la trace est restée telle quelle. */
    val revecFailed: StateFlow<Boolean> = _revecFailed.asStateFlow()

    private val _revecReady = MutableStateFlow<RevecResult.Done?>(null)

    /**
     * Le résultat, session écrite sur le disque : l'écran le remet à l'écran de création puis le
     * consomme ([consumeRevecReady]). Null sinon.
     */
    val revecReady: StateFlow<RevecResult.Done?> = _revecReady.asStateFlow()

    private var revecJob: Job? = null

    /** Entrée du menu ⋮ : trace ouverte sans points d'appui, d'au moins deux points. */
    fun requestMakeEditable() {
        val track = (_uiState.value as? GpxImportUiState.Loaded)?.track ?: return
        if (track.anchors != null || track.points.size < 2) return
        _revecIntro.value = true
    }

    /** « Annuler » du dialogue d'entrée, fermeture par l'extérieur ou retour système. */
    fun dismissMakeEditable() {
        _revecIntro.value = false
    }

    /**
     * « Convertir » : lie BRouter (moteur neuf, à la demande) ; refusé, le dialogue BRouter et rien
     * n'est lancé. Sinon la revectorisation tourne dans viewModelScope, le calcul hors du fil
     * principal, les tronçons droits sur le modèle de terrain de l'estimation d'altitude (même
     * règle : réglage non libre relu à chaque tronçon). Issue : `Done` → session écrite sur le disque
     * puis [revecReady] ; `Aborted` → [revecRefusal] ; autre exception → [revecFailed]. Le résultat
     * n'est remis que si la trace ouverte est encore celle du départ. [RoutingEngine.unbind] dans
     * tous les cas : réussi, annulé, abandonné ou refusé.
     */
    fun startMakeEditable() {
        _revecIntro.value = false
        val start = _uiState.value as? GpxImportUiState.Loaded ?: return
        if (revecJob?.isActive == true || estimationJob?.isActive == true) return
        if (start.track.anchors != null || start.track.points.size < 2) return
        val engine = routingEngineFactory()
        // Même lecture que l'écran de création : « pas installé », ou « pas prêt » s'il ne se lie pas.
        val refusal = when (engine.bind()) {
            EngineAvailability.NOT_INSTALLED -> RoutingResult.NotInstalled
            EngineAvailability.NOT_BINDABLE -> RoutingResult.NotReady
            EngineAvailability.BOUND -> null
        }
        if (refusal != null) {
            _revecRefusal.value = refusal
            engine.unbind()
            return
        }
        _revecProgress.value = RevecProgress.START
        revecJob = viewModelScope.launch {
            try {
                val straightLegs = StraightLegBuilder(elevationModel) { !settingsPreferences.nonFreeFeaturesDisabled.first() }
                val result = withContext(Dispatchers.Default) {
                    Revectorizer(engine, straightLegs).revectorize(start.track) { event ->
                        _revecProgress.value = _revecProgress.value?.next(event)
                    }
                }
                when (result) {
                    is RevecResult.Aborted -> _revecRefusal.value = result.cause
                    is RevecResult.Done -> deliverRevecResult(start, result)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Échec de la revectorisation", e) // i18n-ok : message de journal, jamais affiché
                _revecFailed.value = true
            } finally {
                _revecProgress.value = null
                engine.unbind()
            }
        }
    }

    // La session est écrite sur le disque avant toute ouverture : l'écran de création y relit la trace
    // d'origine et ses bivouacs, y compris après la mort du processus (même garantie qu'au lot D3).
    private suspend fun deliverRevecResult(start: GpxImportUiState.Loaded, result: RevecResult.Done) {
        val current = _uiState.value as? GpxImportUiState.Loaded ?: return
        if (current.track.points !== start.track.points) return
        persistCurrentStateNow()
            .onFailure { _writeFailure.value = WriteFailure.of(it) }
            .onSuccess { _revecReady.value = result }
    }

    /** « Annuler » du dialogue de progression (fermeture par l'extérieur, retour système) : rien ne change. */
    fun cancelMakeEditable() {
        revecJob?.cancel()
        _revecProgress.value = null
    }

    fun dismissRevecRefusal() {
        _revecRefusal.value = null
    }

    fun dismissRevecFailure() {
        _revecFailed.value = false
    }

    /** L'écran a remis le résultat à l'écran de création. */
    fun consumeRevecReady() {
        _revecReady.value = null
    }

    init {
        refreshBankedTraces()
    }

    private fun refreshBankedTraces() {
        viewModelScope.launch {
            _bankedTraces.value = withContext(Dispatchers.IO) { bankRepository.list() }
            _bankedTracesLoaded.value = true
        }
    }

    // Silent update if already banked or the track already has a name (e.g. from the GPX itself);
    // otherwise prompts for one: matches the "ask a name only if it doesn't have one yet" rule.
    fun requestSave() {
        val state = _uiState.value as? GpxImportUiState.Loaded ?: return
        val name = state.track.name
        when {
            _currentBankedId.value != null -> saveToBank(name ?: "")
            !name.isNullOrBlank() -> saveToBank(name)
            else -> _nameDialogRequest.value = NameDialogRequest("", NameDialogPurpose.FIRST_SAVE)
        }
    }

    // Only meaningful once the trace is actually banked: renaming something never saved is just
    // editing the name before that first save, already covered by the FIRST_SAVE prompt.
    fun requestRename() {
        val state = _uiState.value as? GpxImportUiState.Loaded ?: return
        if (_currentBankedId.value == null) return
        _nameDialogRequest.value = NameDialogRequest(state.track.name ?: "", NameDialogPurpose.RENAME)
    }

    fun requestDuplicate() {
        val state = _uiState.value as? GpxImportUiState.Loaded ?: return
        val baseName = state.track.name?.takeIf { it.isNotBlank() }
            ?: string(R.string.planification_default_track_name)
        _nameDialogRequest.value = NameDialogRequest(
            string(R.string.journal_detail_duplicate_name_prefix, baseName),
            NameDialogPurpose.DUPLICATE,
        )
    }

    // Same convention as the open-trace toolbar, applied to a list row: renames that specific
    // bank entry directly, independent of whatever (if anything) is currently open: the home
    // screen list and an open trace are never shown at once, so there's no id collision to worry
    // about between this and requestRename().
    fun requestRenameFromList(id: String, currentName: String) {
        _nameDialogRequest.value = NameDialogRequest(currentName, NameDialogPurpose.RENAME_FROM_LIST, targetId = id)
    }

    fun confirmNameDialog(name: String) {
        val request = _nameDialogRequest.value ?: return
        _nameDialogRequest.value = null
        val trimmed = normalizedTrackName(name)
        when (request.purpose) {
            // A rename is just a save under the existing id with a new name: no separate
            // persistence path needed.
            NameDialogPurpose.FIRST_SAVE, NameDialogPurpose.RENAME -> saveToBank(trimmed)
            NameDialogPurpose.RENAME_FROM_LIST -> renameInBank(request.targetId ?: return, trimmed)
            NameDialogPurpose.DUPLICATE -> duplicateToBank(trimmed)
            NameDialogPurpose.SAVE_THEN_CLOSE -> saveToBank(trimmed, thenClose = true)
        }
    }

    private fun renameInBank(id: String, name: String) {
        viewModelScope.launch {
            // RIC-127 : rename() reparse le GPX (pour resynchroniser le <name> embarqué) et peut
            // donc échouer sur un fichier devenu illisible. Pas de _uiState.Error ici à dessein :
            // cette fonction peut s'exécuter pendant qu'une AUTRE trace est ouverte à l'écran
            // (rename depuis la liste de la banque), écraser tout l'écran pour un échec sur une
            // entrée différente serait pire. RIC-23 (lot D2) : le retour utilisateur est le message
            // commun d'échec d'écriture (writeFailure), en popup ; la liste garde l'ancien nom,
            // l'écriture étant sûre (ancien fichier et ancienne ligne intacts).
            runWriting(TAG, "Échec du renommage d'une trace de la banque") { // i18n-ok : message de journal, jamais affiché
                withContext(Dispatchers.IO) { bankRepository.rename(id, name) }
            }.onFailure { _writeFailure.value = WriteFailure.of(it) }
            refreshBankedTraces()
        }
    }

    /**
     * RIC-23 (lot D) : l'entrée [id] est-elle un parcours qu'on peut rééditer (points d'appui valides
     * dans son fichier) ? Lit tout le fichier, hors du fil principal : à n'appeler que pour la ligne
     * dont on ouvre le menu.
     */
    suspend fun hasRouteAnchors(id: String): Boolean = bankRepository.hasRouteAnchors(id)

    fun dismissNameDialog() {
        // RIC-270 / RIC-271 : abandonner le nom d'un « enregistrer puis ouvrir » abandonne ce qui
        // attendait la fermeture : le fichier reçu, ou la duplication d'une sortie du Journal.
        if (_nameDialogRequest.value?.purpose == NameDialogPurpose.SAVE_THEN_CLOSE) {
            setPendingReceivedFile(null)
            setPendingDuplicate(null)
        }
        _nameDialogRequest.value = null
    }

    // RIC-23 : partagé avec openCreatedRoute, pour qu'un parcours créé se nomme exactement comme une
    // trace ouverte puis enregistrée par le dialogue.
    private fun normalizedTrackName(name: String): String = name.trim().ifBlank { "Trace" }

    // Overwrites the current banked entry (currentBankedId != null) or creates a new one.
    private fun saveToBank(name: String, thenClose: Boolean = false) {
        val state = _uiState.value as? GpxImportUiState.Loaded ?: return
        val points = _bivouacPoints.value
        viewModelScope.launch { writeToBank(state, points, name, thenClose) }
    }

    // RIC-23 : corps de saveToBank, extrait tel quel pour que openCreatedRoute l'attende dans sa
    // propre coroutine (sous le verrou d'import) au lieu d'en lancer une autre.
    //
    // Lot D2 : un échec d'écriture (message commun) laisse tout comme avant le geste : la trace reste
    // ouverte, non enregistrée (dirty et id courant inchangés), et elle ne se ferme pas même si
    // [thenClose] le demandait ; l'utilisateur peut réessayer par « Enregistrer ».
    private suspend fun writeToBank(
        state: GpxImportUiState.Loaded,
        points: List<BivouacPoint>,
        name: String,
        thenClose: Boolean,
    ) {
        val renamedTrack = state.track.copy(name = name)
        val saved = runWriting(TAG, "Échec de l'enregistrement dans la banque") { // i18n-ok : message de journal, jamais affiché
            withContext(Dispatchers.IO) {
                bankRepository.save(_currentBankedId.value, name, renamedTrack, points, state.stats)
            }
        }
        val id = saved.getOrElse {
            _writeFailure.value = WriteFailure.of(it)
            // RIC-270 / RIC-271 : la trace reste ouverte, le fichier reçu ou la duplication qui
            // attendait sa fermeture est oublié.
            if (thenClose) {
                setPendingReceivedFile(null)
                setPendingDuplicate(null)
            }
            return
        }
        _currentBankedId.value = id
        _uiState.value = state.copy(track = renamedTrack)
        _dirty.value = false
        // RIC-135 : synchronise l'auto-save avec ce lien tout de suite, sans attendre une
        // prochaine modif : sinon un kill de l'app juste après cette sauvegarde restaure une
        // session encore "détachée" au prochain lancement.
        persistCurrentState()
        refreshBankedTraces()
        if (thenClose) performClose()
    }

    // Always creates a new entry (new id) and switches the current session onto it.
    // RIC-23 (lot D2) : un échec d'écriture (message commun) laisse la session sur l'entrée d'origine.
    private fun duplicateToBank(name: String) {
        val state = _uiState.value as? GpxImportUiState.Loaded ?: return
        val points = _bivouacPoints.value
        val renamedTrack = state.track.copy(name = name)
        viewModelScope.launch {
            val saved = runWriting(TAG, "Échec de la duplication dans la banque") { // i18n-ok : message de journal, jamais affiché
                withContext(Dispatchers.IO) {
                    bankRepository.save(null, name, renamedTrack, points, state.stats)
                }
            }
            val id = saved.getOrElse {
                _writeFailure.value = WriteFailure.of(it)
                return@launch
            }
            _currentBankedId.value = id
            _uiState.value = state.copy(track = renamedTrack)
            _dirty.value = false
            persistCurrentState()
            refreshBankedTraces()
        }
    }

    fun openFromBank(id: String) {
        _uiState.value = GpxImportUiState.Loading
        viewModelScope.launch { openBankedEntry(id) }
    }

    // Corps d'openFromBank, extrait tel quel pour qu'applyEditedRoute l'attende dans sa propre
    // coroutine (sous le verrou d'import) après l'écriture.
    private suspend fun openBankedEntry(id: String) {
        // RIC-127 : un GPX illisible en banque ne doit pas crasher l'app, voir openTrack
        // (JournalViewModel) pour le même filet côté Journal. Distinct de "introuvable en
        // banque" (opened == null sans exception, cas légitime -> Idle).
        val result = runCatching { withContext(Dispatchers.IO) { bankRepository.open(id) } }
        if (result.isFailure) {
            Log.e("GpxImportViewModel", "Échec de l'ouverture d'une trace de la banque", result.exceptionOrNull())
            // Reste sur la liste (Idle) plutôt que GpxImportUiState.Error : les autres
            // traces de la banque restent valides, pas de raison de les faire disparaître.
            _uiState.value = GpxImportUiState.Idle
            _bankOpenError.value = string(R.string.journal_error_track_unreadable)
            return
        }
        val opened = result.getOrNull()
        if (opened == null) {
            _uiState.value = GpxImportUiState.Idle
            return
        }
        val (track, points) = opened
        _uiState.value = GpxImportUiState.Loaded(track, computeTotalStats(track.points))
        _bivouacPoints.value = points
        _currentBankedId.value = id
        _dirty.value = false
        persistCurrentState()
    }

    /**
     * RIC-23 (lot D) : un parcours réédité à l'écran de création. Sans écriture (rien n'a changé),
     * l'entrée s'ouvre comme au toucher sur sa ligne. Sinon, sous le même verrou d'opérations
     * longues que [openCreatedRoute] : écrasement de l'entrée sous son id et son nom (nouvelle trace,
     * bivouacs replacés, statistiques recalculées sur la calibration active), puis ouverture de
     * l'entrée par le même chemin. Même précondition : rien d'ouvert (Idle). Un échec d'écriture
     * ramène à la liste, puis affiche le message commun d'échec d'écriture (lot D2).
     */
    fun applyEditedRoute(request: EditedRouteRequest) {
        val write = request.write
        if (write == null) {
            when {
                !request.fromSession -> openFromBank(request.bankedId)
                // Lot D3 : partie de la trace ouverte et rien n'a changé : la session reste telle
                // quelle (bivouacs et état « non enregistré » compris), rien n'est relu depuis la
                // banque. Seul un processus tué entre-temps l'a vidée : le disque la rend alors.
                _uiState.value is GpxImportUiState.Idle -> restoreLastTrack()
            }
            return
        }
        val previousState = _uiState.value
        if (!ExclusiveOperations.tryStart(ExclusiveOperation.PLANIFICATION_IMPORT)) {
            _uiState.value = GpxImportUiState.Error(exclusiveOperationRefusalMessage())
            return
        }
        _uiState.value = GpxImportUiState.Loading
        viewModelScope.launch {
            try {
                val saved = runWriting(TAG, "Échec de l'écriture d'un parcours réédité") { // i18n-ok : message de journal, jamais affiché
                    withContext(Dispatchers.IO) {
                        val bivouacs = write.bivouacTrackPointIndices.map { BivouacPoint(UUID.randomUUID().toString(), it) }
                        bankRepository.save(
                            request.bankedId,
                            write.name,
                            write.track,
                            bivouacs,
                            computeTotalStats(write.track.points),
                        )
                    }
                }
                saved.exceptionOrNull()?.let {
                    // Lot D3 : partie de la trace ouverte, l'échec la rend telle quelle (sa session,
                    // intacte, est aussi sur le disque) au lieu de ramener à la liste.
                    when {
                        !request.fromSession -> _uiState.value = GpxImportUiState.Idle
                        previousState is GpxImportUiState.Loaded -> _uiState.value = previousState
                        else -> restoreLastTrack()
                    }
                    refreshBankedTraces()
                    _writeFailure.value = WriteFailure.of(it)
                    return@launch
                }
                refreshBankedTraces()
                openBankedEntry(request.bankedId)
            } finally {
                ExclusiveOperations.finish(ExclusiveOperation.PLANIFICATION_IMPORT)
            }
        }
    }

    fun requestDelete() {
        val id = _currentBankedId.value ?: return
        val name = (_uiState.value as? GpxImportUiState.Loaded)?.track?.name
            ?: string(R.string.planification_delete_target_fallback_name)
        _deleteTarget.value = DeleteTarget.Current(id, name)
    }

    fun requestDeleteFromList(id: String, name: String) {
        _deleteTarget.value = DeleteTarget.FromList(id, name)
    }

    fun confirmDelete() {
        val target = _deleteTarget.value ?: return
        _deleteTarget.value = null
        viewModelScope.launch {
            withContext(Dispatchers.IO) { bankRepository.delete(target.id) }
            refreshBankedTraces()
            if (target is DeleteTarget.Current) {
                performClose()
            }
        }
    }

    fun dismissDeleteConfirmation() {
        _deleteTarget.value = null
    }

    // Jamais banquée l'emporte sur simplement modifiée : dans ce cas c'est la trace entière qui
    // n'est pas enregistrée, pas seulement les changements depuis le dernier save.
    fun requestClose() {
        val reason = closeConfirmationReasonForCurrentTrack()
        _closeConfirmationReason.value = reason
        if (reason == null) {
            performClose()
        }
    }

    // Null quand fermer ne fait rien perdre : parce que rien n'est ouvert, ou parce que ce qui
    // l'est est déjà banqué et intact.
    private fun closeConfirmationReasonForCurrentTrack(): CloseConfirmationReason? = when {
        _uiState.value !is GpxImportUiState.Loaded -> null
        _currentBankedId.value == null -> CloseConfirmationReason.NEVER_SAVED
        _dirty.value -> CloseConfirmationReason.DIRTY
        else -> null
    }

    fun dismissCloseConfirmation() {
        _closeConfirmationReason.value = null
        // L'utilisateur a choisi de garder ce qui est ouvert plutôt que de le lâcher : une
        // duplication en attente (voir openDuplicateFromLoggedTrack) n'attendait que cette même
        // confirmation, elle doit donc être abandonnée aussi, pas rejouée en douce. C'est ce que
        // dit le bouton « Annuler la duplication » de RIC-121.
        setPendingDuplicate(null)
        // RIC-270 : même règle pour un fichier reçu d'une autre app : « Ne pas ouvrir le fichier »
        // l'oublie, il n'est jamais rejoué plus tard.
        setPendingReceivedFile(null)
    }

    fun discardAndClose() {
        _closeConfirmationReason.value = null
        performClose()
    }

    fun saveAndClose() {
        _closeConfirmationReason.value = null
        val state = _uiState.value as? GpxImportUiState.Loaded ?: run { performClose(); return }
        val name = state.track.name
        when {
            _currentBankedId.value != null -> saveToBank(name ?: "", thenClose = true)
            !name.isNullOrBlank() -> saveToBank(name, thenClose = true)
            else -> _nameDialogRequest.value = NameDialogRequest("", NameDialogPurpose.SAVE_THEN_CLOSE)
        }
    }

    private fun performClose() {
        estimationJob?.cancel()
        revecJob?.cancel()
        _elevationEstimateOffer.value = false
        _uiState.value = GpxImportUiState.Idle
        _bivouacPoints.value = emptyList()
        _currentBankedId.value = null
        _dirty.value = false
        viewModelScope.launch { withContext(Dispatchers.IO) { repository.clear() } }
        // Chaque appel à performClose() (abandon, enregistrer-puis-fermer, supprimer-puis-fermer)
        // est un moment valide pour appliquer une duplication qui n'attendait que la fermeture de
        // la trace en cours : voir openDuplicateFromLoggedTrack.
        val pending = pendingDuplicateLoad
        setPendingDuplicate(null)
        pending?.let { loadDuplicate(it) }
        // RIC-270 : idem pour le fichier reçu d'une autre app (openReceivedFile) : import normal,
        // origine IMPORTED_FILE. Les deux attentes ne coexistent pas (openReceivedFile refuse quand
        // un dialogue est déjà ouvert), l'ordre n'a donc pas d'importance.
        val received = pendingReceivedFile
        setPendingReceivedFile(null)
        received?.let { importGpx(it.resolver, it.uri) }
    }

    // --- RIC-40 : dupliquer une trace du Journal vers la Planification ---

    private var pendingDuplicateLoad: DuplicatePlan? = null

    /**
     * RIC-121 : nom de la sortie du Journal dont la copie attend que la trace en cours soit
     * fermée, null quand aucune duplication n'est en attente. C'est la seule chose dont l'IHM ait
     * besoin pour savoir que le dialogue de confirmation de fermeture ne parle pas d'une simple
     * fermeture mais d'un remplacement, et pour nommer la trace qui prendra la place.
     *
     * Écrit exclusivement par [setPendingDuplicate], en même temps que [pendingDuplicateLoad] :
     * deux champs mais un seul point de mutation, donc pas de divergence possible, et la valeur
     * est posée de façon synchrone (pas dérivée par un flux) pour que le dialogue n'ait jamais une
     * frame d'avance sur elle.
     */
    private val _pendingDuplicateName = MutableStateFlow<String?>(null)
    val pendingDuplicateName: StateFlow<String?> = _pendingDuplicateName.asStateFlow()

    private fun setPendingDuplicate(plan: DuplicatePlan?) {
        pendingDuplicateLoad = plan
        _pendingDuplicateName.value = plan?.sourceName
    }

    private data class DuplicatePlan(
        val track: HikeTrack,
        val bivouacPoints: List<BivouacPoint>,
        val suggestedName: String,
        // Le nom tel qu'il s'affiche dans le Journal (LoggedTrackEntity.name), et non
        // [suggestedName] qui vaut déjà « Copie de ... » : c'est la sortie d'origine que le
        // dialogue de RIC-121 doit nommer.
        val sourceName: String,
    )

    /**
     * Charge une trace dupliquée depuis le Journal (immuable là-bas : on ne fait que la lire) en
     * tant que nouveau plan éditable, avec un point de bivouac déjà posé à chaque jonction de
     * fichiers (voir JournalViewModel.buildDuplicateForPlanification). Le reste emprunte le flux
     * « Dupliquer » déjà en place : même dialogue de nom, même chemin
     * [NameDialogPurpose.DUPLICATE] vers une nouvelle entrée de la banque, plutôt que
     * d'inventer une seconde façon de faire atterrir un plan.
     *
     * Si une trace est déjà ouverte ici et que la fermer poserait question, ça ne l'écrase pas en
     * silence : la même confirmation qu'une fermeture manuelle s'affiche d'abord, et la
     * duplication ne se charge qu'une fois l'utilisateur décidé (voir performClose /
     * dismissCloseConfirmation). RIC-121 : c'est [pendingDuplicateName] qui permet à ce
     * dialogue-là de se raconter comme un remplacement plutôt que comme une fermeture.
     */
    fun openDuplicateFromLoggedTrack(
        track: HikeTrack,
        bivouacPoints: List<BivouacPoint>,
        suggestedName: String,
        sourceName: String,
    ) {
        val plan = DuplicatePlan(track, bivouacPoints, suggestedName, sourceName)
        val reason = closeConfirmationReasonForCurrentTrack()
        if (reason == null) {
            loadDuplicate(plan)
        } else {
            setPendingDuplicate(plan)
            _closeConfirmationReason.value = reason
        }
    }

    /**
     * RIC-158 : entre au registre d'exclusion : l'écriture qui suit atterrit dans gpx-planif/,
     * exactement ce qu'une sauvegarde zippe et qu'une restauration remplace en bloc. loadDuplicate()
     * n'est jamais appelée qu'à un moment où [_uiState] vaut Idle (soit rien n'était ouvert, soit
     * performClose() vient de l'y remettre juste avant) : un refus peut donc toujours s'exprimer en
     * GpxImportUiState.Error sans écraser une trace en cours d'édition.
     */
    private fun loadDuplicate(plan: DuplicatePlan) {
        if (!ExclusiveOperations.tryStart(ExclusiveOperation.PLANIFICATION_IMPORT)) {
            _uiState.value = GpxImportUiState.Error(exclusiveOperationRefusalMessage())
            return
        }
        _uiState.value = GpxImportUiState.Loaded(
            plan.track,
            computeTotalStats(plan.track.points),
        )
        _bivouacPoints.value = plan.bivouacPoints
        _currentBankedId.value = null
        _dirty.value = false
        viewModelScope.launch {
            try {
                persistCurrentStateNow()
            } finally {
                ExclusiveOperations.finish(ExclusiveOperation.PLANIFICATION_IMPORT)
            }
        }
        _nameDialogRequest.value = NameDialogRequest(plan.suggestedName, NameDialogPurpose.DUPLICATE)
    }

    // --- RIC-270 : fichier GPX reçu d'une autre app alors qu'une trace est ouverte ---

    private data class ReceivedFile(val resolver: ContentResolver, val uri: Uri)

    private var pendingReceivedFile: ReceivedFile? = null

    private val _hasPendingReceivedFile = MutableStateFlow(false)

    /**
     * Un fichier reçu attend la décision du dialogue de fermeture : l'écran en tire les textes
     * « Remplacer la trace en cours ? » propres au fichier reçu. Écrit exclusivement par
     * [setPendingReceivedFile], comme [pendingDuplicateName].
     */
    val hasPendingReceivedFile: StateFlow<Boolean> = _hasPendingReceivedFile.asStateFlow()

    private fun setPendingReceivedFile(file: ReceivedFile?) {
        pendingReceivedFile = file
        _hasPendingReceivedFile.value = file != null
    }

    /**
     * Prend en charge un fichier GPX reçu d'une autre app (boîte aux lettres de MainActivity),
     * toujours consommé par l'appelant : rien n'est différé.
     *
     * - rien d'ouvert (Idle ou Error) : import direct ([importGpx], origine IMPORTED_FILE) ;
     * - trace ouverte sans rien à enregistrer : fermée comme par une fermeture manuelle, puis le
     *   fichier s'importe à sa place ([performClose]) ;
     * - trace ouverte modifiée ou jamais enregistrée : même confirmation que la duplication d'une
     *   sortie du Journal ; [saveAndClose] ou [discardAndClose] importent ensuite le fichier,
     *   [dismissCloseConfirmation] l'oublie ;
     * - chargement en cours, opération longue en vol (verrou [ExclusiveOperations]) ou dialogue déjà
     *   ouvert (confirmation de fermeture, nom, suppression) : rien ne change à l'écran, le fichier
     *   est refusé avec le message « Impossible pour l'instant » existant (popup [bankOpenError]).
     *   Une estimation d'altitude ou une revectorisation en cours n'est pas un refus : la
     *   fermeture les annule, comme pour une fermeture manuelle.
     */
    fun openReceivedFile(resolver: ContentResolver, uri: Uri) {
        val state = _uiState.value
        val busy = state is GpxImportUiState.Loading ||
            ExclusiveOperations.current.value != null ||
            _closeConfirmationReason.value != null ||
            _nameDialogRequest.value != null ||
            _deleteTarget.value != null
        if (busy) {
            _bankOpenError.value = exclusiveOperationRefusalMessage()
            return
        }
        if (state !is GpxImportUiState.Loaded) {
            importGpx(resolver, uri)
            return
        }
        setPendingReceivedFile(ReceivedFile(resolver, uri))
        val reason = closeConfirmationReasonForCurrentTrack()
        if (reason == null) {
            performClose()
        } else {
            _closeConfirmationReason.value = reason
        }
    }

    // --- Import / restauration ---

    /**
     * RIC-158 : même registre que loadDuplicate() ci-dessus : l'auto-save de fin d'import écrit
     * dans gpx-planif/. Le bouton « Ouvrir une trace » qui appelle cette fonction n'existe que
     * lorsque [_uiState] vaut déjà Idle ou Error (voir GpxImportScreen), donc un refus, comme pour
     * loadDuplicate(), ne peut jamais écraser une trace en cours d'édition : d'où le verrou pris
     * AVANT de rien remettre à zéro.
     */
    fun importGpx(resolver: ContentResolver, uri: Uri) = loadNewTrack(saveAs = null, origin = TrackLoadOrigin.IMPORTED_FILE) {
        resolver.openInputStream(uri)?.use { GpxParser.parse(it) }
            // i18n-ok : message d'exception technique, attrapé plus bas dans loadNewTrack et
            // remplacé à l'écran par journal_error_track_unreadable. Il ne remonte qu'au logcat,
            // il n'a pas à être traduit (RIC-191).
            ?: throw IOException("Impossible d'ouvrir le fichier sélectionné")
    }

    /**
     * RIC-23 : un parcours tracé à l'écran de création (lot B) entre en Planification par le même
     * chemin qu'un GPX ouvert puis enregistré par le dialogue de nommage (FIRST_SAVE) : même
     * verrou, état Loaded, persistance de la session, puis enregistrement en banque sous [name],
     * normalisé comme au dialogue. Même précondition qu'[importGpx] : appelée quand rien n'est
     * ouvert (Idle ou Error) ; une trace ouverte serait remplacée sans confirmation, comme par
     * importGpx (question ouverte au rapport du lot A).
     *
     * Lot G2 : le résultat d'une revectorisation arrive aussi par ici, avec les bivouacs de la trace
     * d'origine replacés ([bivouacTrackPointIndices], indices dans [track]) : nouvelle entrée de la
     * banque, la trace ouverte (celle d'origine) est remplacée dans la session sans confirmation.
     */
    fun openCreatedRoute(track: HikeTrack, name: String, bivouacTrackPointIndices: List<Int> = emptyList()) =
        loadNewTrack(
            saveAs = normalizedTrackName(name),
            origin = TrackLoadOrigin.CREATED_ROUTE,
            bivouacTrackPointIndices = bivouacTrackPointIndices,
        ) { track }

    /**
     * Corps commun d'[importGpx] et d'[openCreatedRoute]. [read] s'exécute hors du fil principal ;
     * [saveAs] non nul enregistre aussitôt la trace chargée en banque sous ce nom, dans la même
     * coroutine, avant de relâcher le verrou. [origin] (lot F2) décide de la proposition d'estimation
     * d'altitude, voir [shouldOfferElevationEstimate].
     */
    private fun loadNewTrack(
        saveAs: String?,
        origin: TrackLoadOrigin,
        bivouacTrackPointIndices: List<Int> = emptyList(),
        read: () -> HikeTrack,
    ) {
        if (!ExclusiveOperations.tryStart(ExclusiveOperation.PLANIFICATION_IMPORT)) {
            _uiState.value = GpxImportUiState.Error(exclusiveOperationRefusalMessage())
            return
        }
        _uiState.value = GpxImportUiState.Loading
        _bivouacPoints.value = emptyList()
        _currentBankedId.value = null
        _dirty.value = false
        _elevationEstimateOffer.value = false
        viewModelScope.launch {
            try {
                // Lot G2 : les bivouacs replacés d'une revectorisation ; aucun à l'import.
                val bivouacs = bivouacTrackPointIndices.map { BivouacPoint(UUID.randomUUID().toString(), it) }
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val track = read()
                        track to computeTotalStats(track.points)
                    }
                }
                _uiState.value = result.fold(
                    onSuccess = { (track, stats) ->
                        _bivouacPoints.value = bivouacs
                        GpxImportUiState.Loaded(track, stats)
                    },
                    onFailure = {
                        Log.e("GpxImportViewModel", "Échec de l'import GPX", it)
                        GpxImportUiState.Error(string(R.string.journal_error_track_unreadable))
                    },
                )
                persistCurrentStateNow()
                val loaded = _uiState.value as? GpxImportUiState.Loaded
                if (saveAs != null && loaded != null) writeToBank(loaded, _bivouacPoints.value, saveAs, thenClose = false)
                // Lot F2 : une seule proposition par chargement ; le réglage est lu à cet instant.
                if (loaded != null && shouldOfferElevationEstimate(
                        ElevationAvailability.of(loaded.track.points),
                        settingsPreferences.nonFreeFeaturesDisabled.first(),
                        origin,
                    )
                ) {
                    _elevationEstimateOffer.value = true
                }
            } finally {
                ExclusiveOperations.finish(ExclusiveOperation.PLANIFICATION_IMPORT)
            }
        }
    }

    /**
     * RIC-158 : ce que l'utilisateur lit quand un import ou une duplication vers la Planification
     * est refusé parce qu'une autre opération longue tourne. Même politique que
     * JournalViewModel.exclusiveOperationRefusalMessage : voir ExclusiveOperations pour ce que ce
     * verrou protège.
     */
    private fun exclusiveOperationRefusalMessage(): String =
        exclusiveOperationRefusalMessage(getApplication())

    /**
     * RIC-191 (lot 4 i18n) : raccourci de résolution des textes de ce ViewModel, même pattern et
     * même limite que JournalViewModel.string : le ViewModel continue d'exposer des `String` à son
     * écran, et un message déjà émis garde la langue de son émission.
     */
    private fun string(@StringRes id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    // Restores the trace saved from the previous session, if any: called once on a fresh start
    // (not after an incoming-GPX import already handled it), so a restart doesn't lose the plan.
    // RIC-135 : restored.bankedId (persisted alongside the auto-save since the same commit that
    // added this note) tells us whether that session is already linked to a bank entry: without
    // it, every restored session used to look "never saved" (currentBankedId forced to null),
    // wrongly triggering the close confirmation and, worse, duplicating the entry on save.
    fun restoreLastTrack() {
        _uiState.value = GpxImportUiState.Loading
        viewModelScope.launch {
            // RIC-127 : exécuté à chaque démarrage à froid : sans ce filet, une session
            // auto-sauvegardée devenue illisible bloquerait le lancement de l'app. Distinct de
            // "rien à restaurer" (restored == null sans exception, cas normal -> Idle).
            //
            // RIC-200 : un échec ici n'écrase plus tout l'écran (GpxImportUiState.Error masquait
            // la banque, pourtant intacte, sans bouton de retour) : il se traite comme "rien à
            // restaurer" (Idle), avec ce même popup non bloquant que bankOpenError ci-dessus
            // (RIC-127) plutôt qu'un nouveau mécanisme.
            val result = runCatching { withContext(Dispatchers.IO) { repository.loadLast() } }
            val error = result.exceptionOrNull()
            if (error != null) {
                Log.e("GpxImportViewModel", "Échec de la restauration de la session précédente", error)
                // Fichier absent (FileNotFoundException) ou GPX que GpxParser refuse de lire
                // (toujours enveloppé en IOException, voir GpxParser.parse) : rien à retenter, la
                // ligne singleton est purgée pour que ce message ne revienne pas à chaque
                // démarrage. Toute autre exception (accès disque transitoire...) n'est pas la
                // preuve que le fichier est perdu : ne pas y toucher, seul le log ci-dessus la
                // distingue.
                if (error is IOException) {
                    runCatching { withContext(Dispatchers.IO) { repository.clear() } }
                        .onFailure { Log.e("GpxImportViewModel", "Échec de la purge de la session illisible", it) }
                }
                _uiState.value = GpxImportUiState.Idle
                _bankOpenError.value = string(R.string.gpximport_restore_failed_message)
                return@launch
            }
            val restored = result.getOrNull()
            if (restored == null) {
                _uiState.value = GpxImportUiState.Idle
                return@launch
            }
            val (track, points, bankedId) = restored
            _uiState.value = GpxImportUiState.Loaded(track, computeTotalStats(track.points))
            _bivouacPoints.value = points
            _currentBankedId.value = bankedId
            _dirty.value = false
        }
    }

    fun addBivouacPoint(trackPointIndex: Int) {
        val current = _bivouacPoints.value
        if (current.any { it.trackPointIndex == trackPointIndex }) return
        _bivouacPoints.value = (current + BivouacPoint(UUID.randomUUID().toString(), trackPointIndex))
            .sortedBy { it.trackPointIndex }
        _dirty.value = true
        persistCurrentState()
    }

    fun removeBivouacPoint(id: String) {
        val previous = _bivouacPoints.value
        _bivouacPoints.value = previous.filterNot { it.id == id }
        _dirty.value = true
        persistCurrentState()
    }

    fun moveBivouacPoint(id: String, newTrackPointIndex: Int) {
        _dragPreview.value = null
        val previous = _bivouacPoints.value
        _bivouacPoints.value = previous
            .map { if (it.id == id) it.copy(trackPointIndex = newTrackPointIndex) else it }
            .sortedBy { it.trackPointIndex }
        _dirty.value = true
        persistCurrentState()
    }

    /**
     * RIC-23 (lot Q) : « Inverser le parcours », entrée du menu ⋮ de la trace ouverte (au moins deux
     * points). Même chemin dans l'autre sens, sans recalcul d'itinéraire ([reversedTrack]) : points,
     * points d'appui et bivouacs retournés, horodatages retirés ; statistiques recalculées par le
     * chemin habituel (D+ et D- s'échangent, la durée est réestimée).
     *
     * Comme un bivouac posé ou déplacé, c'est une modification EN MÉMOIRE : [dirty] passe à vrai, la
     * session automatique est persistée, et RIEN n'est écrit dans la banque tant que l'utilisateur
     * n'enregistre pas (fermer passe par la confirmation existante, le fichier reste intact). Ce n'est
     * donc pas le patron de [estimateElevation], qui réécrit l'entrée de la banque d'office quand rien
     * n'est en attente. Une estimation d'altitude en cours est abandonnée de fait : son résultat ne
     * s'applique qu'à la trace d'origine.
     */
    fun reverseOpenTrack() {
        val state = _uiState.value as? GpxImportUiState.Loaded ?: return
        val track = state.track
        if (track.points.size < 2) return
        val reversed = reversedTrack(track)
        val bivouacs = reversedBivouacPoints(_bivouacPoints.value, track.points.size)
        _dragPreview.value = null
        _bivouacPoints.value = bivouacs
        _uiState.value = state.copy(track = reversed, stats = computeTotalStats(reversed.points))
        _dirty.value = true
        persistCurrentState()
    }

    // Fire-and-forget: called after every settled (non-transient) change to the loaded track or
    // its bivouac points. Never called from previewBivouacDrag, which fires on every drag frame:
    // only the drop (moveBivouacPoint) persists. This is the auto-save singleton, unrelated to the
    // banque de traces mechanism above.
    //
    // RIC-158 : ces écritures-là, routinières et très fréquentes (chaque déplacement de point), ne
    // rejoignent PAS le registre d'exclusion : le geste voulu ici, c'est importGpx()/loadDuplicate()
    // ci-dessus, où cette même écriture fait atterrir du contenu NOUVEAU dans gpx-planif/. Le
    // registre les couvre déjà en attendant l'écriture de persistCurrentStateNow() qu'ils
    // déclenchent directement (sans repasser par ce fire-and-forget, précisément pour pouvoir
    // attendre sa fin dans leur propre finally). Geler l'édition d'un plan ouvert à chaque fois
    // qu'une sauvegarde tourne serait une régression bien plus lourde que le risque résiduel : une
    // écriture d'un seul petit fichier, quasi instantanée, que ça fermerait.
    private fun persistCurrentState() {
        viewModelScope.launch { persistCurrentStateNow() }
    }

    // Lot D3 : écritures de la session sérialisées, et état lu une fois le verrou pris : l'écriture
    // qui finit en dernier est toujours celle de l'état le plus récent (flushSession en dépend).
    private val sessionWriteLock = Mutex()

    private suspend fun persistCurrentStateNow(): Result<Unit> = sessionWriteLock.withLock {
        val track = (_uiState.value as? GpxImportUiState.Loaded)?.track ?: return@withLock Result.success(Unit)
        val points = _bivouacPoints.value
        val bankedId = _currentBankedId.value
        // RIC-23 (lot D2) : tourne à chaque geste, aucun dialogue : un échec est journalisé et l'app
        // ne plante plus. La session précédente reste entière sur le disque (écriture sûre).
        runWriting(TAG, "Échec de l'enregistrement automatique de la session de Planification") { // i18n-ok : message de journal, jamais affiché
            withContext(Dispatchers.IO) { repository.save(track, points, bankedId) }
        }
    }

    /**
     * RIC-23 (lot D3) : « Modifier le parcours » depuis la trace ouverte. Le mode modification relit la
     * session sur le DISQUE (elle y survit à la mort du processus) : on l'y écrit donc entièrement
     * d'abord, en attendant la fin de l'écriture ([persistCurrentStateNow] suspend jusqu'au renommage
     * du fichier et à la ligne Room), puis seulement [onReady] ouvre l'écran avec l'id de l'entrée.
     * Un échec d'écriture n'ouvre rien : message commun d'échec d'écriture. Sans effet si la trace
     * ouverte n'est pas une entrée de la banque portant des points d'appui.
     */
    fun requestEditOpenRoute(onReady: (bankedId: String) -> Unit) {
        val id = _currentBankedId.value ?: return
        val track = (_uiState.value as? GpxImportUiState.Loaded)?.track ?: return
        if (track.anchors == null) return
        viewModelScope.launch {
            persistCurrentStateNow()
                .onFailure { _writeFailure.value = WriteFailure.of(it) }
                .onSuccess { if (_currentBankedId.value == id) onReady(id) }
        }
    }

    fun previewBivouacDrag(id: String, trackPointIndex: Int) {
        _dragPreview.value = id to trackPointIndex
    }

    private fun applyDragPreview(points: List<BivouacPoint>, preview: Pair<String, Int>?): List<BivouacPoint> {
        if (preview == null) return points
        return points.map { if (it.id == preview.first) it.copy(trackPointIndex = preview.second) else it }
            .sortedBy { it.trackPointIndex }
    }

    private fun computeTotalStats(points: List<TrackPoint>): TrackStats =
        planificationTotalStats(points, activeCalibration.value)
}

/**
 * RIC-114, RIC-265 : statistiques d'un segment de Planification = plage d'index de la série commune
 * de la trace ENTIÈRE, et non un `compute` sur chaque sous-liste (qui relisait chaque segment
 * séparément, bords tronqués à chaque bivouac) : les deltas se partitionnent et la distance se
 * télescope, donc la somme des segments égale [planificationTotalStats], exactement. Un parcours de
 * la Planification est purement géométrique : la série n'a aucune coupure, les heures des points ne
 * sont pas lues. Bornes : [bivouacs], glissement en cours compris (voir GpxImportViewModel.segments).
 * Pur, pour être testé sans ViewModel.
 */
internal fun planificationSegments(
    points: List<TrackPoint>,
    bivouacs: List<BivouacPoint>,
    calibration: SpeedCalibration,
): List<Segment> {
    val series = TrackStatsCalculator.series(points)
    val boundaries = listOf(0) + bivouacs.map { it.trackPointIndex } + listOf(points.lastIndex)
    return boundaries.zipWithNext { start, end ->
        Segment(points.subList(start, end + 1), series.statsBetween(start, end, calibration))
    }
}

/** RIC-114, RIC-265 : le total de la Planification, sur la même série (sans coupure) que les segments et le profil. */
internal fun planificationTotalStats(
    points: List<TrackPoint>,
    calibration: SpeedCalibration,
): TrackStats = TrackStatsCalculator.compute(points, calibration)
