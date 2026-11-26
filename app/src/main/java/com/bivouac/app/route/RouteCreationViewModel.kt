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
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.prefs.SettingsPreferences
import com.bivouac.app.route.revec.RevecOrigin
import com.bivouac.app.route.revec.RevecOriginSource
import com.bivouac.app.route.revec.RevecLevel
import com.bivouac.app.route.revec.RevecResult
import com.bivouac.app.route.revec.RevecVariant
import com.bivouac.app.route.revec.SessionRevecOriginSource
import com.bivouac.app.route.revec.decideRevecSave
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
    /**
     * Lot G2, mode résultat : la trace d'origine, dessinée en gris sous les tronçons ; vide hors de ce
     * mode ou tant qu'elle n'est pas lue.
     */
    val originTrack: List<TrackPoint> = emptyList(),
    /**
     * Lot I, mode résultat : le sélecteur des deux niveaux ; null quand il n'y a pas de choix (une
     * seule variante, brouillon déjà modifié, ou brouillon restauré après la mort du processus).
     */
    val revecChoice: RevecLevelChoice? = null,
    /** RIC-258 (lot R1b) : l'itinéraire du prochain tronçon ([RouteDraft.currentVariant]). */
    val currentVariant: RouteVariant = RouteVariant.CLASSIC,
    /** Lot R1b : les indices des tronçons créés par la dernière action, ceux dont l'écran montrera les étiquettes. */
    val proposedLegIndices: List<Int> = emptyList(),
    /**
     * Lot R2 : le réglage « Itinéraires proposés », seuil de la règle de proposition. Dans l'état pour que
     * l'écran recalcule ses étiquettes dès qu'il change, même pendant une création ouverte.
     */
    val proposalLevel: ProposalLevel = RouteVariantDefaults.PROPOSAL_LEVEL,
)

/** Lot I : les niveaux proposés par le sélecteur, dans l'ordre d'affichage, et celui qui est affiché. */
data class RevecLevelChoice(val levels: List<RevecLevel>, val shown: RevecLevel)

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
    private val savedStateHandle: SavedStateHandle,
    private val engine: RoutingEngine,
    private val entries: EditedEntrySource,
    straightLegs: StraightLegBuilder = StraightLegBuilder.WITHOUT_MODEL,
    private val revecOrigins: RevecOriginSource = SessionRevecOriginSource(application),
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

    /**
     * Lot G2 : le mode résultat d'une revectorisation (argument de navigation, donc survivant à la
     * mort du processus). Le brouillon arrive par [openRevecResult] ; la trace d'origine et ses
     * bivouacs sont lus dans la session ([RevecOriginSource]).
     */
    val revecMode: Boolean = editedBankedId == null && savedStateHandle.get<Boolean>(ARG_REVEC) == true

    /**
     * Mode résultat : le squelette du résultat à l'ouverture (lot I : de la variante affichée),
     * la trace d'origine une fois lue, et les variantes entre lesquelles on peut encore basculer
     * (null : aucun choix).
     */
    private class RevecBase(
        val baseline: RouteSkeleton,
        val origin: RevecOrigin?,
        val choice: RevecVariants?,
    )

    /** Lot I : les variantes d'un résultat à deux niveaux, en mémoire seulement, et celle qui est affichée. */
    private class RevecVariants(val variants: List<RevecVariant>, val shown: RevecLevel)

    private val revecBase = MutableStateFlow<RevecBase?>(null)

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

    private val settings = SettingsPreferences(application)

    /**
     * Lot R2 : « Préférence pour le balisé », suivi en continu depuis les préférences (aucune lecture
     * bloquante du fil principal : le contrôleur lit la dernière valeur reçue au départ de chaque calcul).
     * Avant la première lecture du fichier (quelques millisecondes à l'ouverture), c'est le défaut.
     */
    internal val routeMarkedLevel: StateFlow<MarkedLevel> = settings.routeMarkedLevel
        .stateIn(viewModelScope, SharingStarted.Eagerly, RouteVariantDefaults.MARKED_LEVEL)

    /** Lot R2 : « Itinéraires proposés », même principe ; lu par [legOthers] et par l'état. */
    internal val proposalLevel: StateFlow<ProposalLevel> = settings.routeProposalLevel
        .stateIn(viewModelScope, SharingStarted.Eagerly, RouteVariantDefaults.PROPOSAL_LEVEL)

    /**
     * Lot R2b : « Itinéraire par défaut », même principe (lecture non bloquante). Relu quand un brouillon
     * commence (premier point, chargement d'un parcours) ; jamais pour une restauration.
     */
    internal val defaultVariantSetting: StateFlow<RouteVariant> = settings.routeDefaultVariant
        .stateIn(viewModelScope, SharingStarted.Eagerly, RouteVariantDefaults.DEFAULT_VARIANT)

    /** Lot R2b : « Ne plus afficher » de l'aide des itinéraires a été touché (préférence persistée). */
    internal val helpHidden: StateFlow<Boolean> = settings.routeHelpHidden
        .stateIn(viewModelScope, SharingStarted.Eagerly, RouteVariantDefaults.HELP_HIDDEN)

    private val controller = RouteDraftController(
        engine,
        viewModelScope,
        straightLegs,
        markedLevel = { routeMarkedLevel.value },
        defaultVariant = { defaultVariantSetting.value },
    )

    val activeCalibration: StateFlow<SpeedCalibration> = settings.effectiveCalibration
        .stateIn(viewModelScope, SharingStarted.Eagerly, SpeedCalibration.DEFAULT)

    val state: StateFlow<RouteCreationState> = combine(
        controller.draft, controller.canUndo, activeCalibration, editBase, revecBase,
    ) { draft, canUndo, calibration, base, revec ->
        val edit = base?.let { b ->
            RouteEditState(
                bivouacs = b.entry.bivouacIndices.mapNotNull { b.entry.track.points.getOrNull(it) },
                modified = isRealChange(draft, b.baseline),
            )
        } ?: revec?.let { r ->
            // Lot G2 : les bivouacs de la trace d'origine, à leur position d'origine ; « modifié »
            // compare au résultat tel qu'ouvert.
            RouteEditState(
                bivouacs = r.origin?.let { o -> o.bivouacIndices.mapNotNull { o.track.points.getOrNull(it) } }.orEmpty(),
                modified = isRealChange(draft, r.baseline),
            )
        }
        val total = draft.totalStats(calibration)
        RouteCreationState(
            draft,
            canUndo,
            total,
            edit,
            if (total != null) draft.missingElevationLegCount() else 0,
            originTrack = revec?.origin?.track?.points.orEmpty(),
            revecChoice = revec?.choice?.takeIf { !canUndo }?.let { c -> RevecLevelChoice(c.variants.map { it.level }, c.shown) },
            currentVariant = draft.currentVariant,
            proposedLegIndices = draft.proposedLegIndices,
        )
    }.combine(proposalLevel) { state, level ->
        state.copy(proposalLevel = level)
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
        // Lot G2 : le mode résultat suit la même règle que la modification (son brouillon est chargé,
        // pas tracé) ; restauré, il relit sa base de comparaison dans le handle.
        val loadsDraft = editedBankedId != null || revecMode
        val skeleton = savedStateHandle.get<ByteArray>(KEY_SKELETON)?.let(RouteSkeleton::decode)
        val restored = skeleton != null && (!loadsDraft || savedStateHandle.get<Boolean>(KEY_EDIT_LOADED) == true)
        if (restored && skeleton != null) {
            controller.restore(skeleton)
            editDraftReady = loadsDraft
        }
        viewModelScope.launch {
            controller.draft.map { it.skeleton() }.distinctUntilChanged().collect {
                savedStateHandle[KEY_SKELETON] = it.encode()
                if (editDraftReady) savedStateHandle[KEY_EDIT_LOADED] = true
            }
        }
        editedBankedId?.let { id -> viewModelScope.launch { openEntry(id, alreadyRestored = restored) } }
        // Lot I : restauré, seul le brouillon affiché revient (squelette et base de comparaison
        // de la variante affichée au moment de la mort) ; l'autre variante, jamais écrite dans le
        // handle, est perdue, et le sélecteur ne revient pas. Limite acceptée (09/11).
        if (revecMode && restored) {
            val baseline = savedStateHandle.get<ByteArray>(KEY_REVEC_BASELINE)?.let(RouteSkeleton::decode)
            if (baseline != null) viewModelScope.launch { openRevecOrigin(baseline, null) }
        }
    }

    /**
     * Lot G2, mode résultat : vrai tant que le brouillon n'est ni chargé ni restauré. L'écran remet
     * alors le résultat reçu par la boîte aux lettres ([openRevecResult]), ou se ferme s'il n'y en a
     * pas.
     */
    val awaitsRevecResult: Boolean get() = revecMode && !editDraftReady

    /**
     * Lot G2, mode résultat : charge le brouillon du moteur, tronçons déjà calculés (aucun appel à
     * BRouter), puis lit la trace d'origine dans la session. Le squelette, la base de comparaison
     * partent dans le handle aussitôt : ils survivent à la mort du processus. Sans effet hors
     * de ce mode ou une fois le brouillon chargé. Brouillon refusé (un tronçon non calculé) : l'écran
     * se ferme.
     *
     * Lot I : la variante chargée est celle du niveau par défaut ; avec deux variantes, l'autre reste
     * en mémoire pour [selectRevecLevel].
     */
    fun openRevecResult(result: RevecResult.Done) {
        if (!awaitsRevecResult) return
        val variant = result.defaultVariant
        if (!loadRevecVariant(variant)) {
            _editUnavailable.value = true
            return
        }
        editDraftReady = true
        savedStateHandle[KEY_EDIT_LOADED] = true
        val choice = if (result.variants.size >= 2) RevecVariants(result.variants, variant.level) else null
        viewModelScope.launch { openRevecOrigin(variant.toDraft().skeleton(), choice) }
    }

    /**
     * Lot I : bascule sur la variante de [level] : son brouillon est chargé (aucun appel à BRouter, pile
     * d'annulation vide), la base de comparaison devient la sienne, dans l'état et dans
     * le handle ; trace d'origine et bivouacs restent. Refusé (false, rien ne change) sans choix
     * proposé (une seule variante, brouillon déjà modifié, restauration), pour le niveau déjà affiché,
     * ou si le brouillon est refusé.
     */
    fun selectRevecLevel(level: RevecLevel): Boolean {
        val base = revecBase.value ?: return false
        val choice = base.choice ?: return false
        if (controller.canUndo.value || level == choice.shown) return false
        val variant = choice.variants.firstOrNull { it.level == level } ?: return false
        if (!loadRevecVariant(variant)) return false
        revecBase.value = RevecBase(variant.toDraft().skeleton(), base.origin, RevecVariants(choice.variants, level))
        return true
    }

    /** Charge [variant] dans le brouillon et écrit son squelette, et sa base dans le handle. */
    private fun loadRevecVariant(variant: RevecVariant): Boolean {
        val draft = variant.toDraft()
        if (!controller.load(draft)) return false
        savedStateHandle[KEY_REVEC_BASELINE] = draft.skeleton().encode()
        savedStateHandle[KEY_SKELETON] = controller.draft.value.skeleton().encode()
        return true
    }

    private suspend fun openRevecOrigin(baseline: RouteSkeleton, choice: RevecVariants?) {
        val origin = try {
            revecOrigins.open()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        revecBase.value = RevecBase(baseline, origin, choice)
    }

    /** Lot G2, mode résultat : le nom proposé au dialogue de nommage, celui de la trace d'origine. */
    fun revecSuggestedName(): String = revecBase.value?.origin?.name.orEmpty()

    /** Lot G2, mode résultat : la suite d'un « Enregistrer » sous [name], voir [decideRevecSave]. */
    fun decideRevecSave(name: String): EditSaveDecision =
        decideRevecSave(controller.draft.value, revecBase.value?.origin, name)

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
            if (!controller.load(fromFile, defaultVariantSetting.value)) {
                _editUnavailable.value = true
                return
            }
            editDraftReady = true
        }
        // Après le brouillon : jamais un état « entrée lue » devant un brouillon encore vide.
        editBase.value = EditBase(entry, fromFile.skeleton())
    }

    /**
     * Lot R2b : vrai UNE fois par création, la première fois que des étiquettes sont affichées
     * ([labelsShown]) tant que « Ne plus afficher » n'a jamais été touché : l'aide s'ouvre alors d'elle-même.
     * Le drapeau est dans le [SavedStateHandle] (il survit à la rotation et à la mort du processus) ;
     * « Aucun » n'affiche pas d'étiquette, donc ne passe jamais ici avec [labelsShown] vrai.
     */
    fun claimAutoHelp(labelsShown: Boolean): Boolean {
        if (!labelsShown || helpHidden.value || savedStateHandle.get<Boolean>(KEY_HELP_SHOWN) == true) return false
        savedStateHandle[KEY_HELP_SHOWN] = true
        return true
    }

    /** Lot R2b : « Ne plus afficher » : retient le choix dans les préférences. */
    fun setHelpHidden() {
        viewModelScope.launch { settings.setRouteHelpHidden(true) }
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

    /**
     * RIC-258 (lot R1b) : retient l'itinéraire [variant], prêt, du tronçon [legIndex] (action
     * annulable, aucun appel au service) ; voir [RouteDraftController.retain].
     */
    fun retainVariant(legIndex: Int, variant: RouteVariant): Boolean = controller.retain(legIndex, variant)

    /**
     * Lot R1b : demande les autres itinéraires du tronçon [legIndex] (relu d'un fichier, restauré,
     * sorti de « Rendre modifiable ») ; pas une action ; voir [RouteDraftController.requestOthers].
     */
    fun requestOthers(legIndex: Int): Boolean = controller.requestOthers(legIndex)

    /**
     * Lot R1b : les autres itinéraires du tronçon [legIndex] et ce que la règle de proposition en dit
     * (réglage « Itinéraires proposés » en cours) ; null hors tronçon calculé par les sentiers. Calcul pur, à la
     * demande : l'écran le lit quand l'état change, pas à chaque résultat d'un autre tronçon.
     */
    fun legOthers(legIndex: Int): LegOthers? =
        controller.draft.value.legOthers(legIndex, proposalLevel.value.thresholdPercent)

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
        private const val KEY_REVEC_BASELINE = "route_revec_baseline"
        private const val KEY_HELP_SHOWN = "route_help_shown"

        /** Argument de navigation optionnel : l'id de l'entrée de la banque à rééditer. */
        const val ARG_BANKED_ID = "bankedId"

        /** Argument de navigation optionnel (lot D3) : vrai quand la modification part de la trace ouverte. */
        const val ARG_FROM_SESSION = "fromSession"

        /** Argument de navigation optionnel (lot G2) : vrai pour ouvrir le résultat d'une revectorisation. */
        const val ARG_REVEC = "revec"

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
