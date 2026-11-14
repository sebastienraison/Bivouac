package com.bivouac.app.ui.route

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bivouac.app.R
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.operations.ExclusiveOperations
import com.bivouac.app.data.operations.exclusiveOperationRefusalMessage
import com.bivouac.app.route.BRouterEngine
import com.bivouac.app.route.CreatedRouteRequest
import com.bivouac.app.route.EditSaveDecision
import com.bivouac.app.route.EditSavePlan
import com.bivouac.app.route.EditedRouteRequest
import com.bivouac.app.route.EditedRouteWrite
import com.bivouac.app.route.bivouacRemovalNotice
import com.bivouac.app.route.needsQuitConfirmation
import com.bivouac.app.route.RouteCreationViewModel
import com.bivouac.app.route.revec.RevecResult
import com.bivouac.app.ui.components.TrackNameDialog
import com.bivouac.app.ui.map.MapControls
import com.bivouac.app.ui.map.statusBarCoverPx
import com.bivouac.app.ui.nav.AppSection
import com.bivouac.app.ui.nav.SectionMenuButton
import com.bivouac.app.ui.map.MapLayer

/**
 * RIC-23, lot B : l'écran de création de parcours. Plein écran, sans en-tête de section. Il ne parle
 * qu'à [RouteCreationViewModel], qui vit avec l'entrée de la pile de navigation qui l'affiche.
 *
 * - [onSectionSelected] : lot M, le bouton de section ; « Planification » ne fait rien, les autres
 *   sections sont ouvertes sans rien demander (la création reste en pile sauvegardée).
 * - [onClose] : sortie sans enregistrer (croix ou retour système, confirmés s'il y a des points).
 * - [onRouteDone] : « Enregistrer » au dialogue de nommage ; l'appelant remet la trace à la
 *   Planification et ferme l'écran. Si une opération longue tient le verrou à ce moment, l'écran
 *   reste ouvert, brouillon intact, avec le message du verrou.
 *
 * Lot D, mode modification (le ViewModel porte l'id de l'entrée de la banque) : second mode du même
 * écran. Aucun dialogue de nommage (le nom ne change pas), « Enregistrer » à la place de
 * « Parcours terminé », et [onRouteEdited] remplace [onRouteDone] : l'appelant remet la demande à la
 * Planification, qui écrit sous le verrou puis ouvre l'entrée.
 *
 * Lot G2, mode résultat ([RouteCreationViewModel.revecMode]) : troisième mode du même écran, ouvert
 * sur le résultat d'une revectorisation ([pendingRevecResult], boîte aux lettres de MainActivity,
 * consommée une fois). Il se comporte comme la modification (titre, « Enregistrer », abandon), avec
 * la trace d'origine en gris ; « Enregistrer » passe par le dialogue
 * de nommage, prérempli, puis [onRouteDone] crée une NOUVELLE entrée de la banque, bivouacs replacés.
 *
 * Lot P2 : ce panneau est le tiroir à crans partagé (Synthèse à l'ouverture, Profil avec le profil d'altitude
 * du parcours et son curseur sur la carte).
 *
 * Lot L : un seul panneau en bas ([RouteCreationPanel]) remplace la carte de titre, le cartouche inversé et le
 * bouton « Parcours terminé » ; la disquette enregistre, la croix ouvre le dialogue de fermeture de la
 * Planification quand il y a quelque chose à perdre.
 *
 * Lot I : quand le résultat porte deux niveaux, le sélecteur du panneau du bas bascule de
 * l'un à l'autre tant que le brouillon n'a pas été modifié ; « Enregistrer » enregistre le niveau
 * affiché. Après la mort du processus, seul le brouillon affiché revient, sans sélecteur.
 */
@Composable
fun RouteCreationScreen(
    onClose: () -> Unit,
    onRouteDone: (CreatedRouteRequest) -> Unit,
    onRouteEdited: (EditedRouteRequest) -> Unit,
    onSectionSelected: (AppSection) -> Unit,
    modifier: Modifier = Modifier,
    pendingRevecResult: RevecResult.Done? = null,
    onPendingRevecResultConsumed: () -> Unit = {},
    viewModel: RouteCreationViewModel = viewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val calibration by viewModel.activeCalibration.collectAsStateWithLifecycle()
    val availability by viewModel.availability.collectAsStateWithLifecycle()
    val draft = state.draft
    val editedId = viewModel.editedBankedId
    val isEditing = editedId != null
    // Lot G2 : le mode résultat se comporte comme la modification, sauf à l'enregistrement.
    val isRevec = viewModel.revecMode
    val editsExisting = isEditing || isRevec
    val pendingEditPlan by viewModel.pendingEditPlan.collectAsStateWithLifecycle()
    val editUnavailable by viewModel.editUnavailable.collectAsStateWithLifecycle()

    // --- Carte : couche et position d'ouverture (Q48) ---
    val settings = remember { RouteMapSettings(context) }
    val start by produceState<RouteMapStart?>(null) { value = settings.readStart() }
    val selectedLayer by settings.selectedLayer.collectAsStateWithLifecycle(initialValue = start?.layer ?: MapLayer.HIKING)
    val nonFreeDisabled by settings.nonFreeFeaturesDisabled.collectAsStateWithLifecycle(initialValue = false)
    var recenterSignal by remember { mutableIntStateOf(0) }

    // --- État de l'écran ---
    var mode by rememberSaveable(stateSaver = RouteEditMode.Saver) { mutableStateOf<RouteEditMode>(RouteEditMode.None) }
    var menu by rememberSaveable(stateSaver = RouteMenu.Saver) { mutableStateOf<RouteMenu>(RouteMenu.None) }
    var showNameDialog by rememberSaveable { mutableStateOf(false) }
    var nameAfterLoopClose by rememberSaveable { mutableStateOf(false) }
    var showQuitDialog by rememberSaveable { mutableStateOf(false) }
    var entryDialogHandled by rememberSaveable { mutableStateOf(false) }
    var awaitingBRouterReturn by rememberSaveable { mutableStateOf(false) }
    var operationRefusal by remember { mutableStateOf<String?>(null) }
    var failureQueue by remember { mutableStateOf(FailureQueue()) }
    var reopenedFailure by remember { mutableStateOf<LegFailure?>(null) }

    // Q47 : les derniers chiffres restent pendant un calcul ou après un échec.
    val shownStatsHolder = remember { arrayOfNulls<TrackStats>(1) }
    shownStatsHolder[0] = nextShownStats(shownStatsHolder[0], state.totalStats, draft)
    val shownStats = shownStatsHolder[0]
    // Lot F1 : la mention « D+ partiel » suit les chiffres affichés (même règle Q47).
    val shownMissingHolder = remember { intArrayOf(0) }
    shownMissingHolder[0] = nextShownMissingElevationLegs(shownMissingHolder[0], state.totalStats, state.missingElevationLegs, draft)
    val shownMissingElevationLegs = shownMissingHolder[0]
    // Lot P2 : le profil et le curseur. Les points du profil suivent la règle des chiffres ci-dessus
    // (mêmes points, donc l'axe finit sur la distance affichée). Le curseur s'efface avec le brouillon.
    // Lot R3 : les passages difficiles marqués sur le profil se gardent AVEC ces points (ShownProfile), jamais seuls.
    val shownProfileHolder = remember { arrayOfNulls<ShownProfile>(1) }
    shownProfileHolder[0] = nextShownProfile(shownProfileHolder[0], draft)
    val shownProfile = shownProfileHolder[0]
    val profileCursor = remember { RouteProfileCursor() }
    LaunchedEffect(draft) { profileCursor.draftChanged(draft) }

    // Mode modification : l'entrée n'a plus de points d'appui valides. Aucun texte n'est prévu pour
    // ce cas : l'écran se ferme, rien n'est modifié.
    LaunchedEffect(editUnavailable) { if (editUnavailable) onClose() }

    // Lot G2, mode résultat : le brouillon arrive par la boîte aux lettres, une fois. Ni brouillon
    // chargé (ou restauré) ni résultat en attente : rien à montrer, l'écran se ferme.
    LaunchedEffect(Unit) {
        if (viewModel.awaitsRevecResult) {
            val result = pendingRevecResult
            if (result != null) viewModel.openRevecResult(result) else onClose()
        }
        if (pendingRevecResult != null) onPendingRevecResultConsumed()
    }
    // Mode modification : le parcours entre dans le cadre une seule fois (le drapeau survit à la
    // rotation et à la mort du processus : la position de la carte, ensuite, est celle de l'utilisateur).
    var editFitted by rememberSaveable { mutableStateOf(false) }
    // Lot L : le cadrage attend la mesure du panneau, pour se faire au-dessus de lui.
    val editLoaded = state.edit != null
    var panelTopPx by remember { mutableIntStateOf(0) }
    var boxTopPx by remember { mutableIntStateOf(0) }
    val visibleMapHeightPx = if (panelTopPx > boxTopPx) panelTopPx - boxTopPx else Int.MAX_VALUE
    val panelMeasured = visibleMapHeightPx != Int.MAX_VALUE
    // RIC-23, lot N : la barre d'état couvre le haut de la carte (bord à bord).
    val mapTopInsetPx = statusBarCoverPx(WindowInsets.statusBars.getTop(LocalDensity.current), boxTopPx)
    LaunchedEffect(editLoaded, panelMeasured) {
        if (editLoaded && panelMeasured && !editFitted) {
            editFitted = true
            recenterSignal++
        }
    }

    // Un dialogue par tronçon et par échec (RouteFailureQueue).
    LaunchedEffect(draft) { failureQueue = failureQueue.update(draft) }

    // Fermeture de boucle : le dialogue de nommage s'ouvre dès que le brouillon est complet.
    LaunchedEffect(draft, nameAfterLoopClose) {
        if (nameAfterLoopClose) {
            when {
                !draft.isLoop -> nameAfterLoopClose = false
                draft.isComplete -> {
                    nameAfterLoopClose = false
                    showNameDialog = true
                }
            }
        }
    }

    // Retour dans Bivouac après un intent vers BRouter ou le magasin : liaison retentée, tronçons en
    // échec relancés. `forget` avant : ceux qui échouent encore sont annoncés de nouveau.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingBRouterReturn) {
                awaitingBRouterReturn = false
                failureQueue = failureQueue.forget()
                viewModel.refreshEngine()
                viewModel.retryFailedLegs()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun launchBRouterIntent(intent: Intent) {
        if (launchSafely(context, intent)) awaitingBRouterReturn = true
    }

    val kind = when {
        isEditing -> RouteScreenKind.EDIT
        isRevec -> RouteScreenKind.RESULT
        else -> RouteScreenKind.CREATE
    }
    val saveState = saveIconState(kind, draft.points.size, draft.isComputing, mode != RouteEditMode.None, state.edit?.modified == true)

    fun requestQuit() {
        // Q177 : le mode résultat n'a jamais été enregistré, la croix demande toujours, comme une trace
        // importée jamais enregistrée dans la Planification. Seule la modification d'un parcours
        // enregistré ferme sans dialogue quand rien n'a changé.
        if (needsQuitConfirmation(isEditing, draft.points.size, state.edit?.modified == true)) showQuitDialog = true else onClose()
    }

    // Mode modification : une opération longue tient le verrou, on reste ici, brouillon intact.
    fun writeEdit(plan: EditSavePlan) {
        if (ExclusiveOperations.current.value != null) {
            operationRefusal = exclusiveOperationRefusalMessage(context)
            return
        }
        val write = EditedRouteWrite(plan.track.name.orEmpty(), plan.track, plan.relocation.trackPointIndices)
        onRouteEdited(EditedRouteRequest(editedId ?: return, write, viewModel.editsSession))
    }

    fun saveEdit() {
        when (val decision = viewModel.decideEditSave()) {
            EditSaveDecision.NotReady -> Unit
            // Rien n'a changé : rien n'est écrit, l'entrée s'ouvre.
            EditSaveDecision.Unchanged -> onRouteEdited(EditedRouteRequest(editedId ?: return, null, viewModel.editsSession))
            is EditSaveDecision.Confirm -> viewModel.setPendingEditPlan(decision.plan)
            is EditSaveDecision.Write -> writeEdit(decision.plan)
        }
    }

    fun finish() {
        // Un tronçon en échec : le bouton rouvre le dialogue de cette erreur au lieu du nommage.
        val failure = FailureQueue.firstFailure(draft)
        when {
            failure != null -> reopenedFailure = failure
            isEditing -> saveEdit()
            else -> showNameDialog = true
        }
    }

    // Lot G2, mode résultat : une nouvelle entrée de la banque, bivouacs de la trace d'origine replacés.
    fun writeRevec(plan: EditSavePlan, name: String) {
        if (ExclusiveOperations.current.value != null) {
            operationRefusal = exclusiveOperationRefusalMessage(context)
            return
        }
        onRouteDone(CreatedRouteRequest(plan.track, name, plan.relocation.trackPointIndices))
    }

    fun saveRevec(name: String) {
        when (val decision = viewModel.decideRevecSave(name)) {
            EditSaveDecision.NotReady, EditSaveDecision.Unchanged -> Unit
            is EditSaveDecision.Confirm -> viewModel.setPendingEditPlan(decision.plan)
            is EditSaveDecision.Write -> writeRevec(decision.plan, name)
        }
    }

    fun save(name: String) {
        showNameDialog = false
        // Une opération longue tient le verrou : on reste ici, brouillon intact.
        if (ExclusiveOperations.current.value != null) {
            operationRefusal = exclusiveOperationRefusalMessage(context)
            return
        }
        if (isRevec) {
            saveRevec(name)
            return
        }
        val track = viewModel.toHikeTrack(name) ?: return
        onRouteDone(CreatedRouteRequest(track, name))
    }

    // Retour système : un mode actif se quitte d'abord.
    BackHandler {
        if (mode != RouteEditMode.None) mode = RouteEditMode.None else requestQuit()
    }

    val callbacks = RouteMapCallbacks(
        onShortPress = { location, action ->
            when (val m = mode) {
                is RouteEditMode.Insert -> {
                    viewModel.insertPoint(m.legIndex, location)
                    mode = RouteEditMode.None
                }
                is RouteEditMode.Move -> {
                    viewModel.movePoint(m.pointIndex, location)
                    mode = RouteEditMode.None
                }
                RouteEditMode.None -> when (action) {
                    ShortPressAction.ADD_POINT -> viewModel.addPoint(location)
                    // Mode modification : le nom ne change pas, aucun dialogue de nommage. Lot G2, mode
                    // résultat : pas de nommage d'office non plus, il vient avec « Enregistrer ».
                    ShortPressAction.CLOSE_LOOP -> if (viewModel.closeLoop() && !editsExisting) nameAfterLoopClose = true
                    ShortPressAction.NOTHING -> Unit
                }
            }
        },
        onLongPress = { target ->
            if (mode == RouteEditMode.None) {
                when (target) {
                    is LongPressTarget.Point -> menu = RouteMenu.Point(target.index)
                    is LongPressTarget.Leg -> menu = RouteMenu.Leg(target.index)
                    LongPressTarget.None -> Unit
                }
            }
        },
        onPositionChanged = settings::savePosition,
        // Lot R2 : retenir un itinéraire par son étiquette ; le tronçon reste proposé (l'ancien s'estompe à son tour).
        onVariantTapped = { legIndex, variant -> viewModel.retainVariant(legIndex, variant) },
    )

    // Lot R2 : les étiquettes suivent le brouillon et le réglage « Itinéraires proposés » (recalculées dès que l'un
    // des deux change), et les repères des passages difficiles le brouillon.
    // Lot R2b : « Aucun » n'en montre aucune ; le taux de la calibration active pèse le D+ de leurs deux lignes.
    val variantLabels = remember(draft, state.proposedLegIndices, state.proposalLevel, calibration) {
        if (state.proposalLevel.showsLabels) {
            variantLabels(draft, state.proposedLegIndices, state.proposalLevel.thresholdPercent, calibration)
        } else {
            emptyList()
        }
    }
    val difficultMarkers = remember(draft) { difficultMarkerPoints(draft) }

    // Lot R2b : l'aide s'ouvre d'elle-même à la première apparition d'étiquettes (une fois par création, tant que
    // « Ne plus afficher » n'a jamais été touché) ; elle s'ouvre toujours depuis la vue Détails.
    var showHelp by rememberSaveable { mutableStateOf(false) }
    val labelsShown = variantLabels.isNotEmpty()
    LaunchedEffect(labelsShown) { if (viewModel.claimAutoHelp(labelsShown)) showHelp = true }

    val highlightedLeg = when {
        mode is RouteEditMode.Insert -> (mode as RouteEditMode.Insert).legIndex
        menu is RouteMenu.Leg -> (menu as RouteMenu.Leg).legIndex
        else -> null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onGloballyPositioned { boxTopPx = it.positionInRoot().y.toInt() },
    ) {
        val loaded = start
        if (loaded != null) {
            RouteCreationMap(
                draft = draft,
                bivouacs = state.edit?.bivouacs.orEmpty(),
                originTrack = state.originTrack,
                highlightedLeg = highlightedLeg,
                selectedLayer = selectedLayer,
                recenterSignal = recenterSignal,
                initialPosition = loaded.position,
                attributionTopInset = 0.dp,
                callbacks = callbacks,
                visibleHeightPx = visibleMapHeightPx,
                topInsetPx = mapTopInsetPx,
                cursorPoints = shownProfile?.points.orEmpty(),
                cursorIndex = profileCursor.index,
                onCursorCleared = profileCursor::clear,
                variantLabels = variantLabels,
                difficultMarkers = difficultMarkers,
                labelsTouchable = mode == RouteEditMode.None,
            )
        }

        // Lot M : même colonne que la Planification (bouton de section puis contrôles de carte).
        // 16 dp de marge + 40 dp de bouton : c'est la réserve de 56 dp que la mention de la couche
        // laisse déjà à droite (RouteCreationMap). Le bouton reste actif dans tous les états.
        Column(
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionMenuButton(
                current = AppSection.PLANIFICATION,
                // Planification : on y est déjà, rien à faire (onSectionSelected dépilerait l'écran).
                // Toute autre section : appel direct, ni dialogue ni enregistrement ni abandon. Ce qui
                // garde la création en cours est la sauvegarde de pile de MainActivity.onSectionSelected
                // (popUpTo { saveState = true }, restoreState = true) : l'entrée et son ViewModel sont
                // rétablis au retour vers la Planification. À PROUVER EN RECETTE sur le S22, non testé en JVM.
                onSelect = { section -> if (section != AppSection.PLANIFICATION) onSectionSelected(section) },
            )
            MapControls(
                selectedLayer = selectedLayer,
                onLayerSelected = settings::setLayer,
                recenterEnabled = draft.points.isNotEmpty(),
                onRecenterClick = { recenterSignal++ },
                nonFreeFeaturesDisabled = nonFreeDisabled,
            )
        }

        RouteCreationPanel(
            title = if (editsExisting) R.string.route_edit_title else R.string.route_create_title,
            stats = shownStats,
            missingElevationLegs = shownMissingElevationLegs,
            pointCount = draft.points.size,
            isLoop = draft.isLoop,
            save = saveState,
            undoEnabled = state.canUndo && mode == RouteEditMode.None,
            context = contextLine(mode, state.revecChoice, draft.isLoop, labelsShown = variantLabels.isNotEmpty()),
            onSave = ::finish,
            onUndo = viewModel::undo,
            onQuit = ::requestQuit,
            onCancelMode = { mode = RouteEditMode.None },
            onSelectLevel = { viewModel.selectRevecLevel(it) },
            onTopMeasured = { panelTopPx = it },
            profilePoints = shownProfile?.points,
            profilePassages = shownProfile?.passages.orEmpty(),
            cursorIndex = profileCursor.index,
            onCursorDragged = profileCursor::place,
            variant = state.currentVariant,
            warnings = difficultWarnings(draft),
            onOpenHelp = { showHelp = true },
        )
    }

    // --- Dialogues : BRouter d'abord (un seul à la fois), puis les autres ---
    val entryKind = if (entryDialogHandled) null else brouterEntryDialogKind(availability)
    val activeFailure = reopenedFailure ?: failureQueue.head(draft)
    val brouterKind = entryKind ?: activeFailure?.let { brouterDialogKind(it.result) }
    if (brouterKind != null) {
        BRouterDialog(
            kind = brouterKind,
            onInstall = {
                dismissBRouterDialog(entryKind != null, reopenedFailure, activeFailure, { entryDialogHandled = true }, { reopenedFailure = null }) {
                    failureQueue = failureQueue.dismiss(it)
                }
                launchBRouterIntent(BRouterEngine.storeIntent())
            },
            onOpenBRouter = {
                dismissBRouterDialog(entryKind != null, reopenedFailure, activeFailure, { entryDialogHandled = true }, { reopenedFailure = null }) {
                    failureQueue = failureQueue.dismiss(it)
                }
                launchBRouterIntent(BRouterEngine.openSilentlyIntent())
            },
            onDismiss = {
                dismissBRouterDialog(entryKind != null, reopenedFailure, activeFailure, { entryDialogHandled = true }, { reopenedFailure = null }) {
                    failureQueue = failureQueue.dismiss(it)
                }
            },
        )
        return
    }

    operationRefusal?.let { message ->
        OperationRefusalDialog(message = message, onDismiss = { operationRefusal = null })
        return
    }

    if (showHelp) {
        RouteHelpDialog(
            proposalsDisabled = !state.proposalLevel.showsLabels,
            onDismiss = { showHelp = false },
            onDontShowAgain = {
                showHelp = false
                viewModel.setHelpHidden()
            },
        )
        return
    }

    if (showNameDialog) {
        TrackNameDialog(
            title = stringResource(R.string.route_save_dialog_title),
            // Lot G2, mode résultat : le nom de la trace d'origine.
            suggestedName = if (isRevec) viewModel.revecSuggestedName() else "",
            onConfirm = ::save,
            // Q46 : « Annuler » ramène à la construction, boucle comprise.
            onDismiss = { showNameDialog = false },
        )
        return
    }

    if (showQuitDialog) {
        QuitConfirmationDialog(
            shape = quitDialogShape(kind, saveState.active),
            onSave = {
                showQuitDialog = false
                finish()
            },
            onCancel = { showQuitDialog = false },
            onDiscard = {
                showQuitDialog = false
                onClose()
            },
        )
        return
    }

    // Mode modification : des bivouacs seraient retirés. « Revenir au tracé » ferme, rien n'est écrit.
    pendingEditPlan?.let { plan ->
        val notice = bivouacRemovalNotice(plan.relocation)
        if (notice == null) {
            // Ne se produit pas (un plan en attente retire toujours un bivouac) : rien à demander.
            viewModel.setPendingEditPlan(null)
        } else {
            BivouacRemovedDialog(
                notice = notice,
                onWrite = {
                    viewModel.setPendingEditPlan(null)
                    if (isRevec) writeRevec(plan, plan.track.name.orEmpty()) else writeEdit(plan)
                },
                onBack = { viewModel.setPendingEditPlan(null) },
            )
            return
        }
    }

    when (val m = menu) {
        RouteMenu.None -> Unit
        is RouteMenu.Leg -> {
            val leg = draft.legs.getOrNull(m.legIndex)
            val variantsOfLeg = remember(draft, state.proposalLevel, m.legIndex) { viewModel.legOthers(m.legIndex) }
            if (leg == null) {
                menu = RouteMenu.None
            } else {
                LegMenuDialog(
                    legNumber = m.legIndex + 1,
                    mode = leg.mode,
                    stats = viewModel.legStats(m.legIndex),
                    elevation = viewModel.legElevation(m.legIndex),
                    onChangeMode = { newMode ->
                        viewModel.setLegMode(m.legIndex, newMode)
                        menu = RouteMenu.None
                    },
                    onInsert = {
                        menu = RouteMenu.None
                        mode = RouteEditMode.Insert(m.legIndex)
                    },
                    onDismiss = { menu = RouteMenu.None },
                    // Lot R2 : les quatre itinéraires du tronçon, relus quand le brouillon change (un autre
                    // itinéraire qui arrive met la fenêtre à jour) ; la demande part à l'ouverture.
                    variants = variantsOfLeg,
                    calibration = calibration,
                    // La fenêtre se ferme d'elle-même après le choix (onDismiss).
                    onRetain = { variant -> viewModel.retainVariant(m.legIndex, variant) },
                    onShown = { viewModel.requestOthers(m.legIndex) },
                )
            }
        }
        is RouteMenu.Point -> {
            if (m.pointIndex !in draft.points.indices) {
                menu = RouteMenu.None
            } else {
                PointMenuDialog(
                    pointNumber = m.pointIndex + 1,
                    elevationMeters = viewModel.pointElevation(m.pointIndex),
                    deleteDetailApplies = deleteDetailApplies(draft, m.pointIndex),
                    onMove = {
                        menu = RouteMenu.None
                        mode = RouteEditMode.Move(m.pointIndex)
                    },
                    onDelete = {
                        menu = RouteMenu.None
                        viewModel.deletePoint(m.pointIndex)
                    },
                    onDismiss = { menu = RouteMenu.None },
                )
            }
        }
    }
}

/** Ferme le dialogue BRouter affiché : celui de l'entrée, celui rouvert par le bouton, ou la tête de la file. */
private fun dismissBRouterDialog(
    isEntry: Boolean,
    reopened: LegFailure?,
    active: LegFailure?,
    markEntryHandled: () -> Unit,
    clearReopened: () -> Unit,
    dismissQueued: (legId: Long) -> Unit,
) {
    when {
        isEntry -> markEntryHandled()
        reopened != null -> clearReopened()
        active != null -> dismissQueued(active.legId)
    }
}

/** Lance [intent] sans jamais faire planter l'app : pas de magasin, pas d'activité, rien ne se passe. */
private fun launchSafely(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    false
} catch (e: SecurityException) {
    false
}
