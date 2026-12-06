package com.bivouac.app.ui.gpximport

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditRoad
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bivouac.app.R
import com.bivouac.app.data.db.BankedTrackEntity
import com.bivouac.app.data.gpx.GpxExporter
import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.TrackStatsCalculator
import com.bivouac.app.data.model.AppLocale
import com.bivouac.app.data.weather.MeteoblueLink
import com.bivouac.app.gpximport.CloseConfirmationReason
import com.bivouac.app.gpximport.GpxImportUiState
import com.bivouac.app.gpximport.GpxImportViewModel
import com.bivouac.app.gpximport.NameDialogPurpose
import com.bivouac.app.route.BRouterEngine
import com.bivouac.app.route.CreatedRouteRequest
import com.bivouac.app.route.EditedRouteRequest
import com.bivouac.app.route.revec.RevecResult
import com.bivouac.app.ui.route.BRouterDialog
import com.bivouac.app.ui.route.brouterDialogKind
import com.bivouac.app.journal.DuplicatePlanRequest
import com.bivouac.app.ui.components.FullScreenEmptyState
import com.bivouac.app.ui.components.TrackNameDialog
import com.bivouac.app.ui.components.StatsRows
import com.bivouac.app.ui.components.WriteFailureDialog
import com.bivouac.app.ui.components.runWriting
import com.bivouac.app.ui.components.halfWindowHeight
import com.bivouac.app.ui.components.peekHeightAboveNavigationBar
import com.bivouac.app.ui.map.HikeMapView
import com.bivouac.app.ui.map.statusBarCoverPx
import com.bivouac.app.ui.map.MapControls
import com.bivouac.app.ui.map.MapViewportReporter
import com.bivouac.app.ui.route.BankMapView
import com.bivouac.app.ui.nav.AppSection
import com.bivouac.app.ui.nav.SectionMenuButton
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * RIC-164 : les quatre visages de l'écran Planification, dont deux seulement portent une carte.
 *
 * Le défaut, relevé par le test communautaire F-Droid : au tout premier lancement, cache vide,
 * l'écran affiché est « Aucune trace en préparation » (aucune carte visible), et pourtant une tuile
 * OpenTopoMap partait sur le réseau. Mécanisme exact : [GpxImportViewModel.bankedTracesLoaded] naît
 * à false, donc la toute première composition ne pouvait pas prendre la branche de l'état vide (qui
 * l'exige, pour ne pas flasher devant une session en cours de restauration) et tombait sur la
 * branche « banque non vide » : celle-ci compose un HikeMapView, qui instancie un MapView osmdroid
 * avec sa source de tuiles et son centre par défaut. Le MapView charge sa première tuile
 * immédiatement, avant même d'être dessiné, et la composition était remplacée quelques
 * millisecondes plus tard par l'état vide : un aller-retour réseau pour une carte que personne n'a
 * jamais vue.
 *
 * D'où [LOADING], qui n'existait pas : tant que la première lecture Room n'a pas répondu, l'écran
 * ne montre ni carte ni verdict sur la banque. Aucun HikeMapView n'est composé dans cet état, donc
 * aucun MapView n'est construit, donc aucune tuile n'est demandée. C'est bien la construction du
 * MapView qui déclenche le téléchargement, pas son affichage : la seule garantie possible est de ne
 * pas le créer, et c'est ce que ce mode assure.
 *
 * RIC-243 : la même fenêtre existait une seconde fois, une fois la banque lue. Au démarrage à
 * froid, la restauration de la session précédente passe par [GpxImportUiState.Loading] ; si la
 * banque (vide) avait répondu avant elle, le `else` rendait BANK, donc un MapView et une tuile,
 * puis la restauration répondait « rien » et l'écran passait à EMPTY. Une restauration ou un
 * import en vol n'est pas « quelque chose à montrer » : tout [GpxImportUiState.Loading] est donc
 * sans carte, quelle que soit la banque.
 *
 * Fonction pure et testable plutôt qu'une cascade de `if` dans le composable : l'invariant à tenir
 * (« pas de carte avant qu'il y ait quelque chose à montrer ») se vérifie alors sans appareil.
 */
internal enum class PlanificationScreenMode {
    /**
     * Deux moments sans carte : la première lecture de la banque en vol (RIC-164) et toute
     * restauration ou tout import en vol, [GpxImportUiState.Loading] (RIC-243). Aucune carte.
     */
    LOADING,

    /** Banque vide et rien d'ouvert : plein écran d'accueil. Aucune carte. */
    EMPTY,

    /** Banque non vide, rien d'ouvert : carte de fond et tiroir listant les traces bankées. */
    BANK,

    /** Une trace ouverte : carte et tiroir de détail. */
    DETAIL,
}

internal fun planificationScreenMode(
    uiState: GpxImportUiState,
    bankedTracesEmpty: Boolean,
    bankedTracesLoaded: Boolean,
): PlanificationScreenMode = when {
    // Une trace ouverte l'emporte sur tout le reste : c'est déjà quelque chose à montrer, même si
    // la lecture de la banque n'a pas encore répondu (cas de la restauration de session).
    uiState is GpxImportUiState.Loaded -> PlanificationScreenMode.DETAIL
    !bankedTracesLoaded -> PlanificationScreenMode.LOADING
    // RIC-243 : restauration de session ou import en vol, même banque lue : rien à montrer encore.
    uiState is GpxImportUiState.Loading -> PlanificationScreenMode.LOADING
    uiState is GpxImportUiState.Idle && bankedTracesEmpty -> PlanificationScreenMode.EMPTY
    else -> PlanificationScreenMode.BANK
}

/** RIC-23 (lot D) : les entrées du menu ⋮ d'une ligne de la banque, dans l'ordre d'affichage. */
internal enum class BankRowMenuAction { RENAME, EDIT_ROUTE, DELETE }

/**
 * « Modifier le parcours » entre Renommer et Supprimer, seulement pour un parcours créé dans
 * Bivouac ([hasRouteAnchors], lu dans le fichier). Une trace ordinaire garde son menu d'avant.
 */
internal fun bankRowMenuActions(hasRouteAnchors: Boolean): List<BankRowMenuAction> =
    if (hasRouteAnchors) {
        listOf(BankRowMenuAction.RENAME, BankRowMenuAction.EDIT_ROUTE, BankRowMenuAction.DELETE)
    } else {
        listOf(BankRowMenuAction.RENAME, BankRowMenuAction.DELETE)
    }

// RIC-193 : le dialogue de nom du Planning sert à la fois au premier nommage (FIRST_SAVE à
// l'import, SAVE_THEN_CLOSE à la fermeture) et à la duplication (DUPLICATE), où rien n'existe
// encore à renommer -- titre générique messages_name_dialog_title ("Nommer la trace") -- et au
// renommage d'une trace déjà banquée (RENAME depuis la trace ouverte, RENAME_FROM_LIST depuis la
// liste), qui porte déjà un nom : titre dédié gpximport_rename_dialog_title ("Renommer la trace"),
// aligné sur celui du Journal (journal_detail_rename_dialog_title). Fonction pure extraite du
// Composable pour rester testable sans Compose (GpxImportRenameDialogTitleTest).
@StringRes
internal fun nameDialogTitleRes(purpose: NameDialogPurpose): Int = when (purpose) {
    NameDialogPurpose.RENAME, NameDialogPurpose.RENAME_FROM_LIST -> R.string.gpximport_rename_dialog_title
    NameDialogPurpose.FIRST_SAVE, NameDialogPurpose.SAVE_THEN_CLOSE, NameDialogPurpose.DUPLICATE ->
        R.string.messages_name_dialog_title
}

/**
 * RIC-270 : décision d'ouverture à l'arrivée dans la Planification, extraite pour être testable.
 * Rien ne se passe tant qu'un choix d'univers ou une demande en attente gêne. Un fichier reçu est
 * alors confié à [onReceived] (qui décide selon l'état : import direct, confirmation, refus) quel
 * que soit l'état de l'écran, puis la boîte aux lettres est toujours vidée ([onConsumed]) : aucun
 * import différé. Sans fichier reçu, la session enregistrée est restaurée si l'écran est vide.
 */
@Composable
internal fun IncomingGpxEffect(
    incomingGpxUri: Uri?,
    hasPendingExternalChoice: Boolean,
    otherPendingRequest: Boolean,
    isIdle: () -> Boolean,
    onReceived: (Uri) -> Unit,
    onRestore: () -> Unit,
    onConsumed: () -> Unit,
) {
    LaunchedEffect(incomingGpxUri, hasPendingExternalChoice) {
        if (otherPendingRequest || hasPendingExternalChoice) return@LaunchedEffect
        if (incomingGpxUri != null) {
            onReceived(incomingGpxUri)
            onConsumed()
        } else if (isIdle()) {
            onRestore()
        }
    }
}

/**
 * Dialogue de confirmation de fermeture de la trace ouverte (RIC-27), extrait de [GpxImportScreen]
 * pour être testable sous Robolectric. [duplicateSourceName] non nul (RIC-121) ou
 * [hasPendingReceivedFile] (RIC-270) : le dialogue parle d'un remplacement et non d'une simple
 * fermeture.
 */
@Composable
internal fun CloseConfirmationDialog(
    reason: CloseConfirmationReason,
    duplicateSourceName: String?,
    hasPendingReceivedFile: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit,
) {
    // RIC-121 : deux dialogues, un seul état. Le blocage est le même (une trace ouverte qu'on
    // ne peut pas lâcher en silence), mais ce qui l'a déclenché change complètement ce que
    // l'utilisateur doit décider : fermer, ou remplacer par la copie d'une sortie du Journal
    // qui attend derrière (RIC-40). Le dialogue générique disait « Annuler » pour une action
    // qui abandonne toute la duplication : c'est ce contresens que ce cas dédié ferme.
    // RIC-270 : un fichier reçu d'une autre app qui attend derrière raconte le même remplacement,
    // avec ses propres textes (corps, et « Ne pas ouvrir le fichier » au lieu de « Annuler la
    // duplication »). Les textes de la duplication ne changent pas.
    if (duplicateSourceName != null || hasPendingReceivedFile) {
        val message = if (duplicateSourceName != null) {
            stringResource(
                when (reason) {
                    CloseConfirmationReason.DIRTY -> R.string.messages_replace_dirty_body
                    CloseConfirmationReason.NEVER_SAVED -> R.string.messages_replace_never_saved_body
                },
                duplicateSourceName,
            )
        } else {
            stringResource(
                when (reason) {
                    CloseConfirmationReason.DIRTY -> R.string.messages_replace_received_dirty_body
                    CloseConfirmationReason.NEVER_SAVED -> R.string.messages_replace_received_never_saved_body
                },
            )
        }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.messages_replace_current_track_title)) },
            text = { Text(message) },
            // Les trois issues empilées et non alignées sur une ligne : Material prescrit
            // l'empilement dès que les libellés ne tiennent pas côte à côte, et « Enregistrer
            // puis ouvrir » + « Ne pas enregistrer » + « Annuler la duplication » débordent
            // largement la largeur d'un dialogue sur un téléphone. Tout est dans le slot
            // confirmButton, seul moyen de garder les trois dans le même empilement.
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = onSave) {
                        Text(stringResource(R.string.messages_save_then_open_button))
                    }
                    TextButton(onClick = onDiscard) {
                        Text(stringResource(R.string.journal_msg_discard_button), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = onDismiss) {
                        Text(
                            stringResource(
                                if (duplicateSourceName != null) {
                                    R.string.messages_cancel_duplicate_button
                                } else {
                                    R.string.messages_cancel_received_file_button
                                },
                            ),
                        )
                    }
                }
            },
        )
    } else {
        val (titleRes, messageRes) = when (reason) {
            CloseConfirmationReason.DIRTY ->
                R.string.messages_dirty_title to R.string.messages_dirty_body
            CloseConfirmationReason.NEVER_SAVED ->
                R.string.messages_never_saved_title to R.string.messages_never_saved_body
        }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(titleRes)) },
            text = { Text(stringResource(messageRes)) },
            confirmButton = {
                TextButton(onClick = onSave) { Text(stringResource(R.string.common_save_button)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.common_cancel_button))
                    }
                    TextButton(onClick = onDiscard) {
                        Text(stringResource(R.string.journal_msg_discard_button), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GpxImportScreen(
    modifier: Modifier = Modifier,
    incomingGpxUri: Uri? = null,
    // RIC-104 : un fichier reçu de l'extérieur attend encore le choix d'univers (dialogue affiché
    // par MainActivity) : le repli « restaurer la dernière trace » doit patienter jusque-là, sans
    // quoi il se déclenche avant que incomingGpxUri n'ait eu la chance d'être renseigné.
    hasPendingExternalChoice: Boolean = false,
    // RIC-270 : appelé dès que incomingGpxUri a été importé ; la boîte aux lettres se vide.
    onIncomingGpxConsumed: () -> Unit = {},
    currentSection: AppSection,
    onSectionSelected: (AppSection) -> Unit,
    // RIC-40 : posé par « Dupliquer vers la planification » côté Journal, consommé une seule fois
    // ici (voir la boîte aux lettres dans MainActivity).
    pendingDuplicate: DuplicatePlanRequest? = null,
    onPendingDuplicateConsumed: () -> Unit = {},
    // RIC-23 : « Créer un parcours » (écran vide seulement) ouvre l'écran de création ; au retour,
    // le parcours terminé arrive ici dans pendingCreatedRoute, consommé une seule fois comme
    // pendingDuplicate.
    // Lot O : reçoit la vue de la carte de la banque (position, et si l'utilisateur l'a déplacée ou
    // zoomée) quand la carte est visible ; null depuis l'écran vide, qui n'a pas de carte.
    onCreateRouteClick: (BankMapView?) -> Unit = {},
    // RIC-23 (lot D) : « Modifier le parcours » du menu ⋮ d'une ligne de la banque, avec l'id de l'entrée.
    onEditRouteClick: (bankedId: String) -> Unit = {},
    // RIC-23 (lot D3) : « Modifier le parcours » du menu ⋮ de la trace ouverte ; appelé une fois la
    // session entièrement écrite sur le disque (GpxImportViewModel.requestEditOpenRoute).
    onEditOpenRouteClick: (bankedId: String) -> Unit = {},
    pendingCreatedRoute: CreatedRouteRequest? = null,
    onPendingCreatedRouteConsumed: () -> Unit = {},
    // RIC-23 (lot D) : un parcours réédité, même patron : écrit puis ouvert par le ViewModel.
    pendingEditedRoute: EditedRouteRequest? = null,
    onPendingEditedRouteConsumed: () -> Unit = {},
    // RIC-23 (lot G2) : le résultat de « Rendre la trace modifiable », session déjà écrite sur le
    // disque : l'appelant le remet à l'écran de création (mode résultat) et l'y ouvre.
    onMakeEditableReady: (RevecResult.Done) -> Unit = {},
    viewModel: GpxImportViewModel = viewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val bivouacPoints by viewModel.bivouacPoints.collectAsStateWithLifecycle()
    val effectiveBivouacPoints by viewModel.effectiveBivouacPoints.collectAsStateWithLifecycle()
    val segments by viewModel.segments.collectAsStateWithLifecycle()

    val dirty by viewModel.dirty.collectAsStateWithLifecycle()
    val currentBankedId by viewModel.currentBankedId.collectAsStateWithLifecycle()
    val bankedTraces by viewModel.bankedTraces.collectAsStateWithLifecycle()
    val bankedTracesLoaded by viewModel.bankedTracesLoaded.collectAsStateWithLifecycle()
    val nameDialogRequest by viewModel.nameDialogRequest.collectAsStateWithLifecycle()
    val closeConfirmationReason by viewModel.closeConfirmationReason.collectAsStateWithLifecycle()
    val pendingDuplicateName by viewModel.pendingDuplicateName.collectAsStateWithLifecycle()
    val hasPendingReceivedFile by viewModel.hasPendingReceivedFile.collectAsStateWithLifecycle()
    val deleteTarget by viewModel.deleteTarget.collectAsStateWithLifecycle()
    val bankOpenError by viewModel.bankOpenError.collectAsStateWithLifecycle()
    val writeFailure by viewModel.writeFailure.collectAsStateWithLifecycle()
    val elevationEstimateOffer by viewModel.elevationEstimateOffer.collectAsStateWithLifecycle()
    val elevationEstimating by viewModel.elevationEstimating.collectAsStateWithLifecycle()
    val elevationEstimateFailed by viewModel.elevationEstimateFailed.collectAsStateWithLifecycle()
    val revecIntro by viewModel.revecIntro.collectAsStateWithLifecycle()
    val revecProgress by viewModel.revecProgress.collectAsStateWithLifecycle()
    val revecRefusal by viewModel.revecRefusal.collectAsStateWithLifecycle()
    val revecFailed by viewModel.revecFailed.collectAsStateWithLifecycle()
    val revecReady by viewModel.revecReady.collectAsStateWithLifecycle()

    val selectedLayer by viewModel.selectedLayer.collectAsStateWithLifecycle()
    val nonFreeFeaturesDisabled by viewModel.nonFreeFeaturesDisabled.collectAsStateWithLifecycle()
    val activeCalibration by viewModel.activeCalibration.collectAsStateWithLifecycle()
    var recenterSignal by remember { mutableIntStateOf(0) }

    // Recentering should fit the track into whatever the sheet doesn't currently cover, not the
    // full (partly hidden) map view: osmdroid has no asymmetric-fit API, so this is done by
    // measuring both the map's and the sheet's actual on-screen position and re-centering
    // manually afterwards (see fitToTrack). Float.MAX_VALUE sentinel = not measured yet / no sheet
    // overlap known, meaning "behave as before".
    var mapBoxTopPx by remember { mutableFloatStateOf(0f) }
    // Lot O : la vue de la carte de la banque, lue au tap sur « Créer un parcours ».
    val bankViewportReporter = remember { MapViewportReporter() }
    // RIC-96 : ce screen bascule entre deux tiroirs de nature différente selon l'état : le tiroir
    // "liste" (TrackSheetContent, Idle/Loading/Error, peek height fixe et petit) et le tiroir de
    // détail (ThreeStopPlanificationDetail, Loaded, nettement plus haut), sans jamais démonter
    // l'un pour l'autre au même endroit : ce sont deux branches if/else distinctes de ce composable,
    // donc deux instances de HikeMapView différentes, chacune avec son propre mécanisme de
    // correction de fit (pendingHeightCorrection). Tant que sheetTopPx reste un seul remember
    // partagé entre les deux, la valeur mesurée par l'ancien tiroir survit à la bascule : au premier
    // fit du nouveau tiroir, visibleMapHeightPx n'est pas la sentinelle Int.MAX_VALUE : c'est une
    // valeur obsolète, plus grande que la vraie hauteur visible une fois le tiroir de détail
    // effectivement mesuré. Le mécanisme correctif de HikeMapView ne s'arme donc jamais, et le fit
    // initial cadre la trace en sous-estimant l'occultation réelle du tiroir. Clé de remember sur
    // "un tiroir Loaded est-il affiché" : elle change exactement quand l'affichage bascule de
    // branche, ce qui réinitialise sheetTopPx à la sentinelle au bon moment et laisse
    // pendingHeightCorrection s'armer normalement pour le fit correctif une fois la vraie hauteur
    // connue.
    var sheetTopPx by remember(uiState is GpxImportUiState.Loaded) { mutableFloatStateOf(Float.MAX_VALUE) }
    val visibleMapHeightPx = (sheetTopPx - mapBoxTopPx).let { if (it.isFinite() && it > 0) it.toInt() else Int.MAX_VALUE }
    // RIC-23, lot N : la barre d'état couvre le haut de la carte (bord à bord).
    val mapTopInsetPx = statusBarCoverPx(WindowInsets.statusBars.getTop(LocalDensity.current), mapBoxTopPx.toInt())

    // RIC-40 : se déclenche une fois par demande entrante (identité de la requête en clé, remise à
    // null par l'appelant juste après) : c'est openDuplicateFromLoggedTrack qui décide s'il peut
    // charger tout de suite ou s'il doit d'abord passer par la confirmation de fermeture.
    //
    // RIC-131 : la requête arrive dans le même geste que la navigation NavHost qui affiche cet
    // écran (voir MainActivity.onDuplicateToPlanification) : poser le dialogue de nom pendant que
    // la transition de destination est encore en cours lui fait recevoir un onDismissRequest
    // spontané, il disparaît sans que l'utilisateur ait cliqué. Attendre RESUMED avant d'appeler
    // openDuplicateFromLoggedTrack (qui pose ce dialogue) évite la course.
    LaunchedEffect(pendingDuplicate) {
        val request = pendingDuplicate ?: return@LaunchedEffect
        lifecycleOwner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        viewModel.openDuplicateFromLoggedTrack(
            request.track,
            request.bivouacPoints,
            request.suggestedName,
            request.sourceName,
        )
        onPendingDuplicateConsumed()
    }

    // RIC-23 : même patron que pendingDuplicate. openCreatedRoute pose l'état Loading et ouvre la
    // trace par le chemin d'un GPX ouvert puis enregistré (précondition : rien d'ouvert, garanti par
    // l'unique entrée, l'écran vide).
    LaunchedEffect(pendingCreatedRoute) {
        val request = pendingCreatedRoute ?: return@LaunchedEffect
        lifecycleOwner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        // Lot G2 : un résultat de revectorisation arrive avec ses bivouacs replacés ; la trace
        // d'origine, ouverte ici, est alors remplacée (nouvelle entrée de la banque).
        viewModel.openCreatedRoute(request.track, request.name, request.bivouacTrackPointIndices)
        onPendingCreatedRouteConsumed()
    }

    // RIC-23 (lot G2) : le résultat d'une revectorisation, une fois la session écrite : l'écran de
    // création s'ouvre en mode résultat. Écran pas au premier plan : on attend d'y revenir.
    LaunchedEffect(revecReady) {
        val result = revecReady ?: return@LaunchedEffect
        lifecycleOwner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        viewModel.consumeRevecReady()
        onMakeEditableReady(result)
    }

    // RIC-23 (lot D) : même patron. L'entrée s'ouvre par le chemin d'un toucher sur sa ligne
    // (openFromBank), après l'écriture éventuelle, faite sous le verrou d'opérations longues.
    LaunchedEffect(pendingEditedRoute) {
        val request = pendingEditedRoute ?: return@LaunchedEffect
        lifecycleOwner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        viewModel.applyEditedRoute(request)
        onPendingEditedRouteConsumed()
    }

    // Une rotation détruit et recrée l'Activity, mais le ViewModel survit : l'état n'est plus Idle,
    // l'effet ne réimporte donc rien. Un fichier reçu d'une autre app (incomingGpxUri) l'emporte sur la
    // session enregistrée ; sans fichier, on restaure la trace de la session précédente pour qu'un
    // redémarrage ne la perde pas.
    //
    // RIC-270 : le fichier reçu est confié au ViewModel (openReceivedFile : import direct, ou
    // confirmation de fermeture si une trace est ouverte) puis consommé (onIncomingGpxConsumed vide la boîte
    // aux lettres de MainActivity). Sans cela, un geste retour qui dépile la Planification détruit
    // son ViewModel, et le retour suivant (ViewModel neuf, Idle) réimportait le fichier d'origine
    // par-dessus la session (altitudes estimées et bivouacs perdus). Désormais c'est la session
    // enregistrée qui est restaurée.
    //
    // Une duplication en attente (RIC-40) court-circuite les deux : arriver ici avec une trace du
    // Journal à dupliquer est un choix explicite, il ne doit pas se faire écraser par la trace de
    // la session précédente que l'effet ci-dessus restaurerait en parallèle.
    IncomingGpxEffect(
        incomingGpxUri = incomingGpxUri,
        hasPendingExternalChoice = hasPendingExternalChoice,
        otherPendingRequest = pendingDuplicate != null || pendingCreatedRoute != null || pendingEditedRoute != null,
        // Lu en direct (pas via uiState collecté) : après importGpx, l'état Loading est posé
        // synchroniquement, et la relance de l'effet due à la consommation ne doit pas lire un Idle périmé.
        isIdle = { viewModel.uiState.value is GpxImportUiState.Idle },
        onReceived = { viewModel.openReceivedFile(context.contentResolver, it) },
        onRestore = { viewModel.restoreLastTrack() },
        onConsumed = onIncomingGpxConsumed,
    )

    val pickGpxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importGpx(context.contentResolver, it) }
    }
    val onOpenClick = { pickGpxLauncher.launch(arrayOf("*/*")) }

    // Cap the peek height to a share of the available window height so the sheet can't swallow
    // the map in landscape, where total height is much smaller than the measured content needs.
    // RIC-116 : voir halfWindowHeight pour le choix de la fenêtre plutôt que de Configuration.
    val maxPeekHeight = halfWindowHeight()
    // RIC-224 : le cran bas du tiroir de la banque se mesure depuis le bord de la fenêtre, barre
    // de navigation comprise ; à trois boutons (opaque, 48 dp) elle cachait la fin de la première
    // trace. Voir peekHeightAboveNavigationBar.
    val navigationBarHeight = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }

    // Hissés ici (et non plus créés dans TrackSheetContent) : le FAB flottant qui recouvre
    // maintenant le tiroir a besoin de lire ces deux états pour savoir s'il doit être étendu ou
    // replié. Les deux sont nécessaires : sheetScrollState seul ne suffit pas, parce que
    // BottomSheetScaffold consomme d'abord tout le geste de défilement pour tirer le tiroir de
    // son repli vers son plein déploiement (nested scroll) : tant que le tiroir n'a pas fini de
    // se déployer, le Column interne reste à scrollState.value == 0, quel que soit l'ampleur du
    // geste. C'est ce qui donnait l'impression que le FAB ne se repliait qu'« au bout du tiroir » :
    // en pratique il attendait que le tiroir ait fini de se tirer avant même de commencer à
    // recevoir le défilement. bottomSheetState.targetValue capte ce premier temps, réactif dès le
    // début du geste de tirage et pas seulement une fois le tiroir au repos.
    val sheetScrollState = rememberScrollState()
    val bottomSheetScaffoldState = rememberBottomSheetScaffoldState()

    // RIC-188 : les deux textes du nom de fichier exporte, lus ici pour que les lambdas d'export
    // ci-dessous n'aient plus qu'a les composer (voir onExportSegment).
    val defaultTrackName = stringResource(R.string.planification_default_track_name)
    val segmentExportNameFormat = stringResource(R.string.planification_segment_export_name_format)

    val loaded = uiState as? GpxImportUiState.Loaded
    // RIC-105 (revu) : la banque vide n'a plus de carte du tout, plein écran dédié : même
    // traitement que le tout premier lancement du Journal, confirmé en revue. La carte ne
    // redevient pertinente qu'à partir du moment où il y a quelque chose à y montrer ou à y
    // préparer.
    //
    // bankedTracesLoaded : sans lui, ce plein écran flashait au tout premier lancement : le temps
    // que la lecture Room de la banque ET restoreLastTrack aboutissent, uiState valait encore Idle
    // et bankedTraces encore emptyList() par construction, alors qu'une session précédente était
    // bel et bien sur le point d'être restaurée (voir GpxImportViewModel.bankedTracesLoaded).
    val screenMode = planificationScreenMode(uiState, bankedTraces.isEmpty(), bankedTracesLoaded)
    if (screenMode == PlanificationScreenMode.LOADING) {
        // RIC-164, RIC-243 : rien, surtout pas de carte, tant que la première lecture Room n'a pas
        // répondu ni qu'une restauration ou un import n'est en vol. Voir [planificationScreenMode]
        // pour ce que ces trous coûtaient.
        Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            SectionMenuButton(
                current = currentSection,
                onSelect = onSectionSelected,
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp),
            )
        }
    } else if (screenMode == PlanificationScreenMode.EMPTY) {
        Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            FullScreenEmptyState(
                icon = Icons.Default.Route,
                title = stringResource(R.string.gpximport_empty_title),
                subtitle = stringResource(R.string.gpximport_empty_subtitle),
                buttonText = stringResource(R.string.gpximport_open_track_button),
                onButtonClick = onOpenClick,
                modifier = Modifier.fillMaxSize(),
                // RIC-23 : seule entrée vers la création d'un parcours : l'écran vide, nulle part ailleurs.
                secondaryButtonText = stringResource(R.string.route_create_button),
                secondaryButtonIcon = Icons.Default.AddLocationAlt,
                onSecondaryButtonClick = { onCreateRouteClick(null) },
            )
            // La carte est le seul endroit où ce bouton flottait jusqu'ici (voir les deux autres
            // branches ci-dessous), sans elle, il lui fallait un nouveau point d'ancrage. Reste
            // en haut à droite, comme partout ailleurs dans Planification : pas de barre de titre
            // introduite pour ce seul état, ça n'aurait fait diverger que lui du reste de l'écran.
            SectionMenuButton(
                current = currentSection,
                onSelect = onSectionSelected,
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp),
            )
        }
    } else if (loaded == null) {
        Box(modifier = modifier.fillMaxSize()) {
            BottomSheetScaffold(
                modifier = Modifier.fillMaxSize(),
                scaffoldState = bottomSheetScaffoldState,
                sheetPeekHeight = peekHeightAboveNavigationBar(navigationBarHeight, maxPeekHeight),
                sheetContent = {
                    TrackSheetContent(
                        uiState = uiState,
                        bankedTraces = bankedTraces,
                        activeCalibration = activeCalibration,
                        scrollState = sheetScrollState,
                        onOpenClick = onOpenClick,
                        onOpenBankedClick = viewModel::openFromBank,
                        onRenameBankedClick = viewModel::requestRenameFromList,
                        onDeleteBankedClick = viewModel::requestDeleteFromList,
                        hasRouteAnchors = viewModel::hasRouteAnchors,
                        onEditRouteBankedClick = onEditRouteClick,
                        onSheetTopMeasured = { sheetTopPx = it },
                    )
                },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { mapBoxTopPx = it.positionInRoot().y },
                ) {
                    HikeMapView(
                        track = null,
                        bivouacPoints = emptyList(),
                        selectedLayer = selectedLayer,
                        recenterSignal = recenterSignal,
                        visibleHeightPx = visibleMapHeightPx,
                        topInsetPx = mapTopInsetPx,
                        viewportReporter = bankViewportReporter,
                        onTrackTapped = viewModel::addBivouacPoint,
                        onBivouacMoved = viewModel::moveBivouacPoint,
                        onBivouacDragPreview = viewModel::previewBivouacDrag,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SectionMenuButton(current = currentSection, onSelect = onSectionSelected)
                        MapControls(
                            selectedLayer = selectedLayer,
                            onLayerSelected = viewModel::setSelectedLayer,
                            recenterEnabled = false,
                            onRecenterClick = { recenterSignal++ },
                            nonFreeFeaturesDisabled = nonFreeFeaturesDisabled,
                        )
                    }
                }
            }
            // Ancre fixe, identique à celle du Journal : posé sur le tiroir plutôt que suspendu
            // au-dessus (composé après le BottomSheetScaffold, donc dessiné par-dessus lui, y
            // compris par-dessus son contenu). Le bouton est replié en bas à droite : le
            // padding bas du tiroir (SHEET_BOTTOM_PADDING_WITH_FAB) lui réserve la place, pour que
            // le menu de la dernière trace reste visible en fin de liste.
            if (uiState is GpxImportUiState.Idle && bankedTraces.isNotEmpty()) {
                val expanded by remember {
                    derivedStateOf {
                        sheetScrollState.value == 0 &&
                            bottomSheetScaffoldState.bottomSheetState.targetValue == SheetValue.PartiallyExpanded
                    }
                }
                // RIC-23 (lot N3) : un seul bouton, qui ouvre le menu « Charger un parcours » / « Créer un
                // parcours ». BankFloatingButtons remplit la boîte (fond de fermeture du menu) et ancre le
                // bouton en bas à droite ; largeur animée au repli (lot D).
                BankFloatingButtons(
                    expanded = expanded,
                    onCreateRouteClick = {
                        val view = bankViewportReporter.current
                        onCreateRouteClick(view?.let { BankMapView(it, bankViewportReporter.moved) })
                    },
                    onOpenClick = onOpenClick,
                )
            }
        }
    } else {
        Box(
            modifier = modifier
                .fillMaxSize()
                .onGloballyPositioned { mapBoxTopPx = it.positionInRoot().y },
        ) {
            // RIC-23 (lot P1) : curseur du profil, remis à zéro quand le parcours se ferme (la branche
            // quitte la composition) ou qu'un autre s'ouvre (clé : la trace). Jamais enregistré.
            val profileCursor = remember(loaded.track) { PlanificationCursor() }
            HikeMapView(
                track = loaded.track,
                bivouacPoints = bivouacPoints,
                // RIC-265 : un parcours de la Planification est purement géométrique : ni jonction de
                // jour, ni coupure de série (dayBoundaryIndices et seriesBreaks restent vides). Les
                // bivouacs, même ceux d'un trek dupliqué, ne coupent rien : le tracé est continu, la
                // distance du total, des segments, du profil et de la bulle est la même.
                selectedLayer = selectedLayer,
                recenterSignal = recenterSignal,
                visibleHeightPx = visibleMapHeightPx,
                        topInsetPx = mapTopInsetPx,
                onTrackTapped = viewModel::addBivouacPoint,
                onBivouacMoved = viewModel::moveBivouacPoint,
                onBivouacDragPreview = viewModel::previewBivouacDrag,
                cursorIndex = profileCursor.index,
                onCursorChanged = profileCursor::place,
                cursorInteractive = false,
                onCursorCleared = profileCursor::clear,
                // Lot R3 : un repère « ! » au début de chaque passage difficile du parcours ouvert.
                difficultMarkers = remember(loaded.track) { difficultPassageStarts(loaded.track) },
                modifier = Modifier.fillMaxSize(),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionMenuButton(current = currentSection, onSelect = onSectionSelected)
                MapControls(
                    selectedLayer = selectedLayer,
                    onLayerSelected = viewModel::setSelectedLayer,
                    recenterEnabled = true,
                    onRecenterClick = { recenterSignal++ },
                    nonFreeFeaturesDisabled = nonFreeFeaturesDisabled,
                )
            }
            ThreeStopPlanificationDetail(
                track = loaded.track,
                // loaded.stats is a snapshot from whenever the trace was opened/imported: distance
                // and elevation don't change, but the duration needs to track the *current*
                // calibration for a trace that's still open while it's changed in Réglages (BIV-16
                // recette: this was already handled for segments below, missed here).
                stats = TrackStatsCalculator.recomputeDuration(loaded.stats, activeCalibration),
                cursorIndex = profileCursor.index,
                onCursorDragged = profileCursor::place,
                bivouacPoints = bivouacPoints,
                elevationMarkerPoints = effectiveBivouacPoints,
                segments = segments,
                dirty = dirty,
                isBanked = currentBankedId != null,
                hasRouteAnchors = loaded.track.anchors != null,
                onEditRouteClick = { viewModel.requestEditOpenRoute(onEditOpenRouteClick) },
                onMakeEditableClick = viewModel::requestMakeEditable,
                onEstimateElevationClick = viewModel::estimateElevation,
                onCloseClick = viewModel::requestClose,
                onSaveClick = viewModel::requestSave,
                onRenameClick = viewModel::requestRename,
                onDuplicateClick = viewModel::requestDuplicate,
                onReverseClick = viewModel::reverseOpenTrack,
                onDeleteClick = viewModel::requestDelete,
                onRemovePoint = viewModel::removeBivouacPoint,
                onExportSegment = { index, segment ->
                    // RIC-188 : le nom porte par le GPX exporte est visible, il passe donc par des
                    // ressources et non plus par une concatenation. Lues hors de la lambda (via
                    // stringResource et non context.getString) : c'est la lecture qui suit les
                    // changements de configuration, cf. Lint LocalContextGetResourceValueCall.
                    val baseName = loaded.track.name ?: defaultTrackName
                    val dayName = String.format(Locale.getDefault(), segmentExportNameFormat, baseName, index + 1)
                    // RIC-23 (lot D2) : l'écriture du fichier se fait ici, dans le gestionnaire de
                    // toucher : un échec affiche le message commun, aucune autre app ne s'ouvre.
                    runWriting(EXPORT_LOG_TAG, "Échec de l'export GPX d'un jour") { // i18n-ok : message de journal, jamais affiché
                        GpxExporter.openIntent(context, segment.points, dayName, elevationEstimated = loaded.track.elevationEstimated)
                    }.fold(
                        onSuccess = { intent -> context.startActivity(intent) },
                        onFailure = viewModel::reportWriteFailure,
                    )
                },
                onExportTrack = {
                    val name = loaded.track.name ?: defaultTrackName
                    runWriting(EXPORT_LOG_TAG, "Échec de l'export GPX de la trace entière") { // i18n-ok : message de journal, jamais affiché
                        GpxExporter.openIntent(
                            context,
                            loaded.track.points,
                            name,
                            loaded.track.anchors,
                            loaded.track.elevationEstimated,
                            loaded.track.difficultPassages,
                        )
                    }.fold(
                        onSuccess = { intent -> context.startActivity(intent) },
                        onFailure = viewModel::reportWriteFailure,
                    )
                },
                onWeatherClick = { point ->
                    val url = MeteoblueLink.forCoordinates(point.latitude, point.longitude)
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                },
                nonFreeFeaturesDisabled = nonFreeFeaturesDisabled,
                onSheetTopMeasured = { sheetTopPx = it.toFloat() },
            )
        }
    }

    closeConfirmationReason?.let { reason ->
        CloseConfirmationDialog(
            reason = reason,
            duplicateSourceName = pendingDuplicateName,
            hasPendingReceivedFile = hasPendingReceivedFile,
            onSave = viewModel::saveAndClose,
            onDiscard = viewModel::discardAndClose,
            onDismiss = viewModel::dismissCloseConfirmation,
        )
    }

    nameDialogRequest?.let { request ->
        // remember(request) : le nom proposé n'est relu que pour une nouvelle demande, comme quand
        // le champ vivait ici (voir TrackNameDialog).
        key(request) {
            TrackNameDialog(
                title = stringResource(nameDialogTitleRes(request.purpose)),
                suggestedName = request.suggestedName,
                onConfirm = viewModel::confirmNameDialog,
                onDismiss = viewModel::dismissNameDialog,
            )
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteConfirmation,
            title = { Text(stringResource(R.string.journal_msg_delete_track_title)) },
            text = { Text(stringResource(R.string.messages_delete_confirm_body, target.name)) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDelete) {
                    Text(stringResource(R.string.common_delete_button), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDeleteConfirmation) {
                    Text(stringResource(R.string.common_cancel_button))
                }
            },
        )
    }

    // RIC-23 (lot D2) : message commun d'un échec d'écriture demandée (enregistrer, dupliquer,
    // renommer, modifier un parcours, export GPX).
    writeFailure?.let { failure -> WriteFailureDialog(failure, onDismiss = viewModel::dismissWriteFailure) }

    // RIC-23 (lot F2) : la proposition d'estimer l'altitude d'une trace importée sans altitude.
    // Fermer par l'extérieur ou par le retour système vaut refus (une seule proposition par chargement).
    if (elevationEstimateOffer) {
        AlertDialog(
            onDismissRequest = viewModel::declineElevationEstimate,
            title = { Text(stringResource(R.string.planif_elevation_estimate_dialog_title)) },
            text = { Text(stringResource(R.string.planif_elevation_estimate_dialog_body)) },
            confirmButton = {
                TextButton(onClick = viewModel::estimateElevation) {
                    Text(stringResource(R.string.planif_elevation_estimate_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::declineElevationEstimate) {
                    Text(stringResource(R.string.planif_elevation_estimate_decline))
                }
            },
        )
    }

    // Pendant le calcul (le téléchargement des tuiles peut durer) : un voile modal avec un indicateur
    // indéterminé, sans texte (aucune chaîne de plus que l'inventaire v28). Le retour système
    // l'interrompt : rien ne s'applique.
    if (elevationEstimating) {
        Dialog(onDismissRequest = viewModel::cancelElevationEstimate) {
            CircularProgressIndicator()
        }
    }

    // Même registre que l'échec d'ouverture d'une trace de la banque (bankOpenError ci-dessous) :
    // popup titre + message + « OK ». Le titre est celui de la proposition (pas de chaîne de plus).
    if (elevationEstimateFailed) {
        AlertDialog(
            onDismissRequest = viewModel::dismissElevationEstimateFailure,
            title = { Text(stringResource(R.string.planif_elevation_estimate_dialog_title)) },
            text = { Text(stringResource(R.string.planif_elevation_estimate_failed)) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissElevationEstimateFailure) { Text(stringResource(R.string.common_ok_button)) }
            },
        )
    }

    // RIC-23 (lot G2) : « Rendre la trace modifiable ». Dialogue d'entrée ; fermer par l'extérieur ou
    // par le retour système vaut « Annuler ».
    if (revecIntro) {
        AlertDialog(
            onDismissRequest = viewModel::dismissMakeEditable,
            title = { Text(stringResource(R.string.planif_menu_make_editable)) },
            text = { Text(stringResource(R.string.revec_intro_body)) },
            confirmButton = {
                TextButton(onClick = viewModel::startMakeEditable) { Text(stringResource(R.string.revec_intro_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissMakeEditable) { Text(stringResource(R.string.common_cancel_button)) }
            },
        )
    }

    // Dialogue de progression : essai, tronçon i / N puis affinage j / M, barre déterminée de la
    // phase en cours. Fermer par l'extérieur ou par le retour système vaut « Annuler » : rien ne change.
    revecProgress?.let { progress ->
        AlertDialog(
            onDismissRequest = viewModel::cancelMakeEditable,
            title = { Text(stringResource(R.string.revec_progress_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.revec_progress_trial, progress.attempt))
                    if (progress.showsStepLine) {
                        Text(stringResource(progress.stepLineRes, progress.done, progress.total))
                    }
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::cancelMakeEditable) { Text(stringResource(R.string.common_cancel_button)) }
            },
        )
    }

    // BRouter absent, non liable, pas prêt ou carré manquant : les dialogues du lot B, tels quels.
    revecRefusal?.let { refusal -> brouterDialogKind(refusal) }?.let { kind ->
        BRouterDialog(
            kind = kind,
            onInstall = {
                viewModel.dismissRevecRefusal()
                startActivitySafely(context, BRouterEngine.storeIntent())
            },
            onOpenBRouter = {
                viewModel.dismissRevecRefusal()
                startActivitySafely(context, BRouterEngine.openSilentlyIntent())
            },
            onDismiss = viewModel::dismissRevecRefusal,
        )
    }

    if (revecFailed) {
        AlertDialog(
            onDismissRequest = viewModel::dismissRevecFailure,
            title = { Text(stringResource(R.string.planif_menu_make_editable)) },
            text = { Text(stringResource(R.string.revec_failed_body)) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissRevecFailure) { Text(stringResource(R.string.common_ok_button)) }
            },
        )
    }

    // RIC-127 (suite) : popup plutôt qu'écran plein : voir la kdoc de bankOpenError.
    bankOpenError?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissBankOpenError,
            title = { Text(stringResource(R.string.journal_msg_open_failed_title)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissBankOpenError) { Text(stringResource(R.string.common_ok_button)) }
            },
        )
    }
}

private const val EXPORT_LOG_TAG = "GpxImportScreen"

/** RIC-23 (lot G2) : lance [intent] (magasin, BRouter) sans jamais faire planter l'app. */
private fun startActivitySafely(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Log.w(EXPORT_LOG_TAG, "Aucune activité pour l'intent BRouter", e) // i18n-ok : message de journal, jamais affiché
    } catch (e: SecurityException) {
        Log.w(EXPORT_LOG_TAG, "Intent BRouter refusé", e) // i18n-ok : message de journal, jamais affiché
    }
}

// Marge basse du tiroir : 40 dp seule (Loading, Error), plus la hauteur du bouton flottant (56 dp)
// quand celui de la banque est affiché (Idle).
private val SHEET_BOTTOM_PADDING = 40.dp
private val FAB_HEIGHT = 56.dp
private val SHEET_BOTTOM_PADDING_WITH_FAB = SHEET_BOTTOM_PADDING + FAB_HEIGHT

// Only Idle/Loading/Error: the Loaded state has its own three-stop drawer (BIV-57), see
// ThreeStopPlanificationDetail: GpxImportScreen switches away from this BottomSheetScaffold
// entirely once a track is loaded, so this sheet never needs to represent that state.
@Composable
private fun TrackSheetContent(
    uiState: GpxImportUiState,
    bankedTraces: List<BankedTrackEntity>,
    activeCalibration: SpeedCalibration,
    scrollState: ScrollState,
    onOpenClick: () -> Unit,
    onOpenBankedClick: (String) -> Unit,
    onRenameBankedClick: (id: String, name: String) -> Unit,
    onDeleteBankedClick: (id: String, name: String) -> Unit,
    hasRouteAnchors: suspend (id: String) -> Boolean,
    onEditRouteBankedClick: (id: String) -> Unit,
    onSheetTopMeasured: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(
                top = 4.dp,
                bottom = if (uiState is GpxImportUiState.Idle) SHEET_BOTTOM_PADDING_WITH_FAB else SHEET_BOTTOM_PADDING,
            )
            .onGloballyPositioned { onSheetTopMeasured(it.positionInRoot().y) },
    ) {
        when (uiState) {
            // La banque vide est traitée en amont (GpxImportScreen), plein écran sans carte : ce
            // tiroir n'est jamais composé dans ce cas, bankedTraces est donc garanti non vide
            // ici. Le bouton d'ouverture, lui, a quitté ce flux : il flotte maintenant par-dessus
            // le tiroir (voir GpxImportScreen), ancré au même endroit que celui du Journal.
            is GpxImportUiState.Idle -> {
                bankedTraces.forEach { entry ->
                    HorizontalDivider()
                    BankedTrackRow(
                        entry = entry,
                        activeCalibration = activeCalibration,
                        onClick = { onOpenBankedClick(entry.id) },
                        onRename = { onRenameBankedClick(entry.id, entry.name) },
                        onDelete = { onDeleteBankedClick(entry.id, entry.name) },
                        hasRouteAnchors = hasRouteAnchors,
                        onEditRoute = { onEditRouteBankedClick(entry.id) },
                    )
                }
            }
            is GpxImportUiState.Loading -> {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is GpxImportUiState.Error -> {
                Text(text = uiState.message, color = MaterialTheme.colorScheme.error)
                Spacer(modifier = Modifier.height(8.dp))
                // Même libellé que la FAB "Ouvrir une trace" de l'état Idle (au-dessus de ce
                // tiroir côté GpxImportScreen) : un Button nu, sans icône, tranchait avec elle.
                Button(onClick = onOpenClick, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.gpximport_open_track_button))
                }
            }
            is GpxImportUiState.Loaded -> Unit
        }
    }
}

@Composable
private fun BankedTrackRow(
    entry: BankedTrackEntity,
    activeCalibration: SpeedCalibration,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    hasRouteAnchors: suspend (id: String) -> Boolean,
    onEditRoute: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    // RIC-23 (lot D) : « Modifier le parcours » n'existe que si le fichier porte ses points d'appui,
    // ce que seule la lecture du fichier dit. Une lecture par ouverture de menu (jamais pour toute
    // la liste), retenue tant que l'entrée ne change pas. Le menu ne s'affiche qu'une fois la
    // réponse connue : il n'a ainsi jamais à grandir sous le doigt.
    var routeAnchors by remember(entry.id, entry.savedAt) { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val bivouacCount = entry.bivouacTrackPointIndices.split(",").count { it.isNotBlank() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)) {
                Text(text = entry.name, style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = formatSavedAt(context, entry.savedAt).let { savedAt ->
                            // RIC-188 : le point median et le compte sont un format a trous, pas
                            // une concatenation : le separateur appartient a la langue.
                            if (bivouacCount == 0) {
                                savedAt
                            } else {
                                stringResource(
                                    R.string.gpximport_saved_at_with_bivouac_count_format,
                                    savedAt,
                                    bivouacCount,
                                )
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (bivouacCount > 0) {
                        Image(
                            painter = painterResource(R.drawable.ic_bivouac_badge),
                            contentDescription = pluralStringResource(
                                R.plurals.planification_bivouac_count_description,
                                bivouacCount,
                            ),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
            Box {
                IconButton(
                    onClick = {
                        if (routeAnchors != null) {
                            menuExpanded = true
                        } else {
                            scope.launch {
                                routeAnchors = hasRouteAnchors(entry.id)
                                menuExpanded = true
                            }
                        }
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.journal_detail_menu_description),
                        modifier = Modifier.size(20.dp),
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    for (action in bankRowMenuActions(hasRouteAnchors = routeAnchors == true)) {
                        when (action) {
                            BankRowMenuAction.RENAME -> DropdownMenuItem(
                                text = { Text(stringResource(R.string.journal_detail_menu_rename)) },
                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                onClick = { menuExpanded = false; onRename() },
                            )
                            BankRowMenuAction.EDIT_ROUTE -> DropdownMenuItem(
                                text = { Text(stringResource(R.string.route_edit_menu_item)) },
                                leadingIcon = { Icon(Icons.Default.EditRoad, contentDescription = null) },
                                onClick = { menuExpanded = false; onEditRoute() },
                            )
                            BankRowMenuAction.DELETE -> DropdownMenuItem(
                                text = { Text(stringResource(R.string.common_delete_button)) },
                                leadingIcon = {
                                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                },
                                onClick = { menuExpanded = false; onDelete() },
                            )
                        }
                    }
                }
            }
        }
        StatsRows(TrackStatsCalculator.recomputeDuration(entry.toTrackStats(), activeCalibration))
    }
}

// "aujourd'hui à 14:32" when saved today (the realistic case for several saves the same day:
// disambiguates them without cluttering older entries with a time nobody needs), otherwise just
// the date ("3 août").
//
// RIC-188 (lot 1 i18n) : le prefixe "aujourd'hui a" devient un format a trous
// (gpximport_saved_today_format), et le motif jour+mois passe lui aussi par une ressource
// (gpximport_saved_date_format) au lieu du test sur locale.language pose au lot 0 : c'est le seul
// motif du fichier dont l'ORDRE des champs depend de la langue ("3 aout" en francais, "August 3"
// en anglais), et ofLocalizedDate(FormatStyle) n'a pas de style "jour+mois sans annee" tout fait.
// D'ou le Context : cette fonction n'est pas composable, elle est appelee depuis BankedTrackRow.
//
// RIC-245 : la locale des dates de l'app (AppLocale), et non plus Locale.getDefault() : le motif
// vient des ressources, le nom du mois suit la meme langue.
internal fun formatSavedAt(context: Context, epochMillis: Long): String {
    val zone = ZoneId.systemDefault()
    val instant = Instant.ofEpochMilli(epochMillis)
    val locale = AppLocale.of(context)
    return if (instant.atZone(zone).toLocalDate() == LocalDate.now(zone)) {
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(zone).format(instant)
        context.getString(R.string.gpximport_saved_today_format, time)
    } else {
        val dayMonthPattern = context.getString(R.string.gpximport_saved_date_format)
        DateTimeFormatter.ofPattern(dayMonthPattern, locale).withZone(zone).format(instant)
    }
}
