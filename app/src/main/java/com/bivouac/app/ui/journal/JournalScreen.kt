package com.bivouac.app.ui.journal

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bivouac.app.R
import com.bivouac.app.bilan.JournalOpenRequest
import com.bivouac.app.data.db.DuplicateMatch
import com.bivouac.app.data.db.LoggedTrackDayEntity
import com.bivouac.app.data.db.LoggedTrackEntity
import com.bivouac.app.data.db.LoggedTrackPhotoEntity
import com.bivouac.app.data.db.LoggedTrackPhotoStore
import com.bivouac.app.data.db.PhotoAddReport
import com.bivouac.app.data.db.SystemTag
import com.bivouac.app.data.gpx.RealDurationCalculator
import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.SpeedCalibrationCalculator
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.gpx.TrackStatsCalculator
import com.bivouac.app.data.model.BivouacPoint
import com.bivouac.app.data.model.DayJunctions
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.Segment
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.model.TrekDatesFormatter
import com.bivouac.app.data.model.TrekDayDates
import com.bivouac.app.data.photo.PhotoLibraryPermission
import com.bivouac.app.journal.BivouacReview
import com.bivouac.app.journal.DuplicatePlanRequest
import com.bivouac.app.journal.ImportProgress
import com.bivouac.app.journal.JournalBivouacPoints
import com.bivouac.app.journal.JournalDayInfo
import com.bivouac.app.journal.JournalUiState
import com.bivouac.app.journal.JournalViewModel
import com.bivouac.app.journal.PhotoOperationPhase
import com.bivouac.app.journal.SeparateImportReport
import com.bivouac.app.ui.components.BlockingProgress
import com.bivouac.app.ui.components.BlockingProgressDialog
import com.bivouac.app.ui.components.ChoiceOptionCard
import com.bivouac.app.ui.components.DisplayFigures
import com.bivouac.app.ui.components.DrawerStop
import com.bivouac.app.ui.components.DurationDisplay
import com.bivouac.app.ui.components.DurationIconColor
import com.bivouac.app.ui.components.ElevationMissingBanner
import com.bivouac.app.ui.components.ElevationProfile
import com.bivouac.app.ui.components.FullScreenEmptyState
import com.bivouac.app.ui.components.GainIconColor
import com.bivouac.app.ui.components.InfoText
import com.bivouac.app.ui.components.StatsRows
import com.bivouac.app.ui.components.ThreeStopDrawerHandle
import com.bivouac.app.ui.components.ThreeStopDrawerStopRow
import com.bivouac.app.ui.components.TotalsCapsule
import com.bivouac.app.ui.components.toDisplayFigures
import com.bivouac.app.ui.components.appLocale
import com.bivouac.app.ui.components.toDurationDisplay
import com.bivouac.app.ui.components.formatGroupedInt
import com.bivouac.app.ui.components.WriteFailureDialog
import com.bivouac.app.ui.components.halfWindowHeight
import com.bivouac.app.ui.components.peekHeightAboveNavigationBar
import com.bivouac.app.ui.components.rememberThreeStopDrawerState
import com.bivouac.app.ui.map.ColoredTrack
import com.bivouac.app.ui.map.HikeMapView
import com.bivouac.app.ui.map.statusBarCoverPx
import com.bivouac.app.ui.map.MapControls
import com.bivouac.app.ui.nav.AppScreenHeader
import com.bivouac.app.ui.nav.AppSection
import com.bivouac.app.ui.nav.SectionMenuButton
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * RIC-146 lot 7 (conception 2 section 5.1, brief Partie B) : le choix Carnet/Analyse vaut ce que
 * [current] valait, SAUF en entrant en édition ou en placement photo, qui le ramènent à Carnet
 * ("les deux modes n'ont pas de sens ensemble"). Fonction pure, testée directement par
 * AnalysisModeMemoryTest : c'est elle qui porte toute la logique des deux `LaunchedEffect` de
 * JournalScreen (sur isEditingDetail et sur photoPlacementTarget), qui ne font que lui passer leurs
 * arguments. La mémoire d'une rando à l'autre n'est PAS dans cette fonction : elle tient au fait que
 * `analysisModeActive` (JournalScreen) n'est jamais recréé au changement de trace (`rememberSaveable`
 * sans clé), donc rien n'appelle cette fonction ni aucune autre à ce moment-là.
 */
internal fun analysisModeAfter(current: Boolean, isEditing: Boolean, photoPlacementActive: Boolean): Boolean =
    if (isEditing || photoPlacementActive) false else current

/**
 * RIC-227 (décision de Seb du 15/10) : l'entrée « Détecter les bivouacs » du menu de la vue détail
 * n'apparaît que hors de tout état où une sortie demanderait confirmation ou serait refusée :
 * ni en édition (brouillon de tags, de note ou de photos), ni en placement d'une photo, ni pendant
 * une opération photo. Un découpage recharge la vue détail comme une réouverture, ce qui
 * abandonnerait ces brouillons. Fonction pure, testée par DetectBivouacsMenuEntryTest.
 */
internal fun detectBivouacsMenuEntryVisible(isEditing: Boolean, photoPlacementActive: Boolean, photoOperationInFlight: Boolean): Boolean =
    !isEditing && !photoPlacementActive && !photoOperationInFlight

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun JournalScreen(
    modifier: Modifier = Modifier,
    currentSection: AppSection,
    onSectionSelected: (AppSection) -> Unit,
    // BIV-16: opened from Réglages ("Choisir les traces") instead of normally, to pick the
    // Sélection calibration's tracks: pre-checks the current choice and swaps the usual
    // "afficher sur la carte" action for a confirm/cancel pair that returns to Réglages.
    calibrationSelectionMode: Boolean = false,
    onCalibrationSelectionDone: () -> Unit = {},
    // RIC-40 : reçoit une demande prête à charger, construite depuis la trace ouverte en vue
    // détail : c'est l'appelant (MainActivity) qui prend en charge le passage vers la
    // Planification, seul endroit où les ViewModels des deux écrans sont atteignables ensemble.
    onDuplicateToPlanification: (DuplicatePlanRequest) -> Unit = {},
    // RIC-104 : même boîte aux lettres que onDuplicateToPlanification ci-dessus, pour les fichiers
    // reçus de l'extérieur une fois « Journal » choisi dans le dialogue d'univers : MainActivity
    // ne peut pas appeler ce ViewModel directement, lui non plus.
    pendingImportUris: List<Uri>? = null,
    onPendingImportUrisConsumed: () -> Unit = {},
    // RIC-19 : même boîte aux lettres que pendingImportUris ci-dessus, pour un clic sur un record
    // du Bilan (autre écran, autre ViewModel) : voir JournalOpenRequest et MainActivity.
    pendingOpenRequest: JournalOpenRequest? = null,
    onPendingOpenRequestConsumed: () -> Unit = {},
    viewModel: JournalViewModel = viewModel(),
) {
    val calibrationSelectionActive by viewModel.calibrationSelectionActive.collectAsStateWithLifecycle()

    LaunchedEffect(calibrationSelectionMode) {
        if (calibrationSelectionMode) viewModel.enterCalibrationSelectionMode()
    }

    LaunchedEffect(pendingImportUris) {
        val uris = pendingImportUris ?: return@LaunchedEffect
        viewModel.importTracks(uris)
        onPendingImportUrisConsumed()
    }

    LaunchedEffect(pendingOpenRequest) {
        val request = pendingOpenRequest ?: return@LaunchedEffect
        viewModel.openTrackById(request.trackId, request.dayIndex)
        onPendingOpenRequestConsumed()
    }
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val tracksLoaded by viewModel.tracksLoaded.collectAsStateWithLifecycle()
    val filteredTracks by viewModel.filteredTracks.collectAsStateWithLifecycle()
    val tagsByTrackId by viewModel.tagsByTrackId.collectAsStateWithLifecycle()
    val dayInfoByTrackId by viewModel.dayInfoByTrackId.collectAsStateWithLifecycle()
    val trackIdsWithPhotos by viewModel.trackIdsWithPhotos.collectAsStateWithLifecycle()
    val selectedFilterTags by viewModel.selectedFilterTags.collectAsStateWithLifecycle()
    val currentTags by viewModel.currentTags.collectAsStateWithLifecycle()
    val currentPhotos by viewModel.currentPhotos.collectAsStateWithLifecycle()
    val missingPhotoIds by viewModel.missingPhotoIds.collectAsStateWithLifecycle()
    val photoDeleteTarget by viewModel.photoDeleteTarget.collectAsStateWithLifecycle()
    val photoAdjustTarget by viewModel.photoAdjustTarget.collectAsStateWithLifecycle()
    val photoCaptionTarget by viewModel.photoCaptionTarget.collectAsStateWithLifecycle()
    val photoPlacementTarget by viewModel.photoPlacementTarget.collectAsStateWithLifecycle()
    val photoError by viewModel.photoError.collectAsStateWithLifecycle()
    val writeFailure by viewModel.writeFailure.collectAsStateWithLifecycle()
    val photoAddReport by viewModel.photoAddReport.collectAsStateWithLifecycle()
    val photosDirty by viewModel.photosDirty.collectAsStateWithLifecycle()
    val photoOperationProgress by viewModel.photoOperationProgress.collectAsStateWithLifecycle()
    val photoPickerCandidates by viewModel.photoPickerCandidates.collectAsStateWithLifecycle()
    val photoPickerLoading by viewModel.photoPickerLoading.collectAsStateWithLifecycle()
    val photoPickerScope by viewModel.photoPickerScope.collectAsStateWithLifecycle()
    val photosEnabled by viewModel.photosEnabled.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val selectedLayer by viewModel.selectedLayer.collectAsStateWithLifecycle()
    val importError by viewModel.importError.collectAsStateWithLifecycle()
    val nonFreeFeaturesDisabled by viewModel.nonFreeFeaturesDisabled.collectAsStateWithLifecycle()
    val activeCalibration by viewModel.activeCalibration.collectAsStateWithLifecycle()
    val duplicateWarning by viewModel.duplicateWarning.collectAsStateWithLifecycle()
    val bivouacQuestion by viewModel.bivouacQuestion.collectAsStateWithLifecycle()
    val bivouacDetectMessage by viewModel.bivouacDetectMessage.collectAsStateWithLifecycle()
    val multiFileImportChoice by viewModel.multiFileImportChoice.collectAsStateWithLifecycle()
    val separateImportReport by viewModel.separateImportReport.collectAsStateWithLifecycle()
    val importProgress by viewModel.importProgress.collectAsStateWithLifecycle()
    val deleteTarget by viewModel.deleteTarget.collectAsStateWithLifecycle()
    val selectionModeActive by viewModel.selectionModeActive.collectAsStateWithLifecycle()
    val selectedTrackIds by viewModel.selectedTrackIds.collectAsStateWithLifecycle()

    var recenterSignal by remember { mutableIntStateOf(0) }
    var mapBoxTopPx by remember { mutableIntStateOf(0) }
    // RIC-102 : hissés ici plutôt que dans JournalPopulatedList, qui se démonte et se remonte à
    // chaque ouverture/fermeture d'une rando (branche « detail != null » ci-dessous) : cette
    // racine, elle, reste composée tant qu'on ne quitte pas l'onglet Journal, donc ces deux états
    // survivent à l'aller-retour vers une trace que RIC-102 rapportait perdu.
    var journalListExpandedYears by remember { mutableStateOf<Set<Int>?>(null) }
    val journalListScrollState = rememberScrollState()
    val detail = uiState as? JournalUiState.Detail
    val multiTrack = uiState as? JournalUiState.MultiTrack
    // Overview list, multi-track view and single-track detail each report their own sheet's top
    // through onSheetTopMeasured into this single shared value, keyed on which of the three is
    // currently showing (and, for detail, which track) so switching between them starts the
    // height fresh at "unknown" instead of leaking the previous sheet's already-measured
    // position into the newly opened one's very first fit (that stale value being smaller than
    // the real one was making tracks open zoomed out far more than the visible area warranted).
    val sheetIdentity = when {
        detail != null -> "detail:${detail.entry.id}"
        multiTrack != null -> "multi"
        else -> "overview"
    }
    var sheetTopPx by remember(sheetIdentity) { mutableIntStateOf(Int.MAX_VALUE) }
    val visibleMapHeightPx = (sheetTopPx - mapBoxTopPx).let { if (it > 0) it else Int.MAX_VALUE }
    // RIC-23, lot N : la barre d'état couvre le haut de la carte (bord à bord).
    val mapTopInsetPx = statusBarCoverPx(WindowInsets.statusBars.getTop(LocalDensity.current), mapBoxTopPx)
    // RIC-41 : sélection multiple autorisée. Ce qu'un lot de plusieurs fichiers signifie (un trek
    // en plusieurs jours ou plusieurs sorties) n'est pas deviné ici, c'est le dialogue de choix
    // plus bas qui tranche : voir JournalViewModel.importTracks.
    val pickGpxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        viewModel.importTracks(uris)
    }
    val journalContext = LocalContext.current
    // RIC-43 : vrai quand la permission galerie a été refusée sur une tentative d'ajout réelle.
    // Le refus n'est plus contourné par un repli sur le Photo Picker système (retiré) : il est
    // raconté, avec la porte de sortie qui va avec (voir le bloc « accès refusé » du bandeau
    // Photos). rememberSaveable pour que l'explication survive à une rotation.
    var photoPermissionDenied by rememberSaveable { mutableStateOf(false) }
    // RIC-43 : refus devenu définitif, c'est-à-dire dont on sait que le système ne réaffichera plus
    // d'invite (voir PhotoLibraryPermission.isPermanentlyDenied). Relancer la demande à ce stade
    // rend la main sans afficher un pixel : c'est le drapeau qui permet de ne pas le faire, et
    // d'expliquer nous-mêmes à la place.
    var photoPermissionPermanentlyDenied by rememberSaveable { mutableStateOf(false) }
    // Le dialogue de cette explication. Un dialogue et non le seul texte du bandeau, parce que le
    // texte, lui, est déjà à l'écran après le premier refus : l'appui suivant ne changeait donc
    // plus rien, ce que l'utilisateur a rapporté comme un bouton mort. Un dialogue, lui, se rouvre
    // à chaque appui, et se voit même quand le bandeau Photos est hors du champ visible du tiroir.
    var photoPermissionBlockedDialog by rememberSaveable { mutableStateOf(false) }
    // Demandée seulement au moment réel où l'utilisateur tape « Ajouter », jamais au démarrage.
    // En bloc (lecture + accès partiel + ACCESS_MEDIA_LOCATION, voir requestedPermissions) : une
    // seule invite système, et le GPS de l'EXIF débloqué du même geste.
    val photoPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        // Le résultat brut ne suffit pas à décider : sur Android 14, choisir « Sélectionner des
        // photos » rend READ_MEDIA_IMAGES refusée alors que l'accès partiel, lui, est bien
        // accordé. C'est isGranted qui tranche, pas la carte de réponses.
        val granted = PhotoLibraryPermission.isGranted(journalContext)
        photoPermissionDenied = !granted
        if (granted) {
            photoPermissionPermanentlyDenied = false
            viewModel.openPhotoPicker()
        } else {
            // Le refus vient d'être opposé : c'est le seul moment où shouldShowRequestPermissionRationale
            // répond sans ambiguïté (voir isPermanentlyDenied). S'il est définitif, le dialogue
            // s'ouvre tout de suite plutôt qu'au prochain appui, qui ne montrerait rien de neuf.
            photoPermissionPermanentlyDenied = PhotoLibraryPermission.isPermanentlyDenied(journalContext)
            if (photoPermissionPermanentlyDenied) photoPermissionBlockedDialog = true
        }
    }
    // Rouvre le dialogue système de re-sélection depuis le sélecteur en accès partiel : redemander
    // la permission est la seule façon de le faire apparaître, aucune API ne l'appelle
    // directement. La liste de photos visibles ayant pu changer, la requête est relancée quel que
    // soit le résultat.
    val selectMorePhotosLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        viewModel.reloadPhotoPicker()
    }
    // RIC-43 : ce que produit un appui sur « Ajouter ». La décision est prise à part (voir
    // addPhotosOutcome, plus bas) parce que sa seule règle qui compte, « aucune issue muette »,
    // mérite d'être vérifiable sans monter un écran.
    val handleAddPhotosClick: () -> Unit = {
        val outcome = addPhotosOutcome(
            photosEnabled = photosEnabled,
            permissionGranted = PhotoLibraryPermission.isGranted(journalContext),
            permanentlyDenied = photoPermissionPermanentlyDenied,
        )
        when (outcome) {
            AddPhotosOutcome.IGNORED -> Unit
            AddPhotosOutcome.OPEN_PICKER -> {
                photoPermissionDenied = false
                photoPermissionPermanentlyDenied = false
                viewModel.openPhotoPicker()
            }
            // Refus définitif : la demande rendrait la main sans rien afficher. On ne la lance donc
            // pas, et le dialogue s'ouvre à la place, à chaque appui.
            AddPhotosOutcome.EXPLAIN_BLOCKED -> photoPermissionBlockedDialog = true
            AddPhotosOutcome.REQUEST_PERMISSION -> {
                // Posé avant le lancement, et pas seulement au retour : l'explication du bandeau
                // est alors à l'écran quoi qu'il advienne de la demande, y compris si le système
                // rendait la main sans invite ET sans rappeler personne. Le retour la lèvera si la
                // permission finit par être accordée.
                photoPermissionDenied = true
                photoPermissionLauncher.launch(PhotoLibraryPermission.requestedPermissions)
            }
        }
    }

    val coloredTracks = remember(multiTrack) { multiTrack?.entries?.let { assignTrackColors(it) }.orEmpty() }
    var highlightedTrackId by remember(multiTrack) { mutableStateOf<String?>(null) }
    val onToggleHighlight = { id: String -> highlightedTrackId = if (highlightedTrackId == id) null else id }
    var renameDialogVisible by remember { mutableStateOf(false) }
    // RIC-43 : hissé ici (plutôt que local à ThreeStopJournalDetail) pour être ouvrable aussi
    // bien depuis le bandeau/la galerie que depuis la bulle du curseur sur la carte, qui vit dans
    // un composable frère (JournalMap).
    //
    // rememberSaveable et non remember, alors même que la rotation ne recrée plus l'Activity (voir
    // configChanges au manifest) : la mort du process en arrière-plan, elle, reste possible, et
    // c'est le même filet. La visionneuse doit tourner avec le téléphone, pas se refermer.
    var viewedPhotoIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    // RIC-19 : seedé depuis detail.initialCursorIndex plutôt que toujours null : une ouverture
    // venue d'un record du Bilan sur un jour précis arrive avec son curseur déjà positionné.
    var cursorIndex by remember(detail?.entry?.id) { mutableStateOf(detail?.initialCursorIndex) }
    // RIC-161/166 : le mode édition de ThreeStopJournalDetail, répercuté ici pour la visionneuse et
    // le mode placement, tous deux hissés au niveau de l'écran (voir ThreeStopJournalDetail.onEditingChanged).
    var isEditingDetail by remember(detail?.entry?.id) { mutableStateOf(false) }
    // RIC-146 lot 7 (conception 2 section 5.1, brief Partie B) : le choix Carnet/Analyse est gardé
    // d'une rando à l'autre tant que l'app reste ouverte (PAS de clé sur detail?.entry?.id, à la
    // différence des autres états ci-dessous) ; Carnet au lancement (valeur initiale). rememberSaveable
    // et non remember : le manifeste ne déclare PAS uiMode dans android:configChanges (seulement
    // orientation/screenSize/screenLayout/smallestScreenSize, voir viewedPhotoIndex plus haut pour
    // ce que ça couvre déjà), donc un changement de thème clair/sombre EN COURS DE SESSION recrée
    // l'Activity (vérifié en vérification visuelle : un simple `remember` y perdait le choix,
    // repassait à Carnet) ; rememberSaveable survit à cette recréation via le Bundle d'état en
    // mémoire, sans jamais toucher au disque, donc sans contredire "rien n'est écrit sur disque".
    var analysisModeActive by rememberSaveable { mutableStateOf(false) }
    var analysisColoring by remember(detail?.entry?.id) { mutableStateOf(com.bivouac.app.ui.map.AnalysisColoring.PACE) }
    // RIC-146 lot 4 (brief §5) : axe du profil en mode Analyse. Même mécanique que analysisColoring
    // ci-dessus : repart à DISTANCE à chaque ouverture d'un détail.
    var analysisAxis by remember(detail?.entry?.id) { mutableStateOf(com.bivouac.app.ui.components.ElevationProfileAxis.DISTANCE) }
    var analysisResult by remember(detail?.entry?.id) { mutableStateOf<com.bivouac.app.journal.JournalAnalysisResult?>(null) }
    var analysisLoading by remember(detail?.entry?.id) { mutableStateOf(false) }
    // Entrer en édition ou en placement photo quitte le mode Analyse et masque le choix (brief
    // Partie B, "les deux modes sont exclusifs").
    LaunchedEffect(isEditingDetail) { analysisModeActive = analysisModeAfter(analysisModeActive, isEditingDetail, photoPlacementTarget != null) }
    LaunchedEffect(photoPlacementTarget) { analysisModeActive = analysisModeAfter(analysisModeActive, isEditingDetail, photoPlacementTarget != null) }
    // Calcul lancé une seule fois par entrée dans le mode (brief §2, "résultat gardé tant que le
    // détail reste ouvert") : le remember(detail?.entry?.id) ci-dessus vide analysisResult à
    // l'ouverture d'un autre détail, mais pas à un simple aller-retour dans le mode.
    LaunchedEffect(detail?.entry?.id, analysisModeActive) {
        val current = detail
        if (analysisModeActive && current != null && analysisResult == null && !analysisLoading) {
            analysisLoading = true
            val computed = viewModel.computeAnalysis(current)
            analysisResult = computed
            analysisLoading = false
            // Brief §5 : trace sans horodatage, seule la coloration Pente est proposée. Le
            // sélecteur (AnalysisColoringSelector) le fait déjà à l'affichage, mais sans ce
            // repli la carte resterait sur l'Allure par défaut (paceClass toujours nul sans
            // horodatage, donc un tracé entièrement neutre) tant que personne n'a tapé Pente.
            if (computed.analysis.totals == null) analysisColoring = com.bivouac.app.ui.map.AnalysisColoring.SLOPE
        }
    }
    // RIC-166 : la position aimantée du glissement en cours, pour que le profil altimétrique suive
    // (voir ThreeStopJournalDetail -> ElevationProfile.cursorIndex). Initialisée à la position déjà
    // connue de la photo dès l'ouverture du mode placement, et non à null : le profil montre alors
    // tout de suite un marqueur au bon endroit, avant même le premier geste.
    var photoPlacementPreviewIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(photoPlacementTarget?.id) {
        photoPlacementPreviewIndex = photoPlacementTarget?.positionPointIndex
    }
    when {
        detail != null -> {
            // Constat E : sur une sortie de plusieurs jours, chaque coupure entre deux fichiers est
            // une nuit passée dehors. La donnée existait déjà, elle ne servait qu'à la duplication
            // vers la Planification (RIC-40) : la carte et le profil recevaient une liste vide.
            //
            // Identifiants dérivés du rang et non tirés au hasard : rien ici n'est enregistré, et un
            // identifiant stable évite de recréer les marqueurs à chaque recomposition.
            val journalBivouacs = remember(detail.daySegments) {
                DayJunctions.bivouacTrackPointIndices(detail.daySegments.map { it.points.size })
                    .mapIndexed { index, pointIndex ->
                        BivouacPoint(id = "jonction-$index", trackPointIndex = pointIndex)
                    }
            }
            // RIC-227 : sur la carte seulement, un marqueur de bivouac aussi pour chaque nuit restée à
            // l'intérieur d'un jour, comme pour une jonction. Le profil, le Carnet et les coupures du
            // tracé gardent journalBivouacs (jonctions seules) : une nuit interne n'y est pas une
            // borne de jour, et ses coupures suivent la règle des 50 m (bivouacStopIndices).
            val journalMapBivouacs = remember(detail.daySegments, detail.bivouacStopIndices) {
                JournalBivouacPoints.trackPointIndices(detail.daySegments.map { it.points.size }, detail.bivouacStopIndices)
                    .mapIndexed { index, pointIndex -> BivouacPoint(id = "bivouac-$index", trackPointIndex = pointIndex) }
            }
            // RIC-184 : Terminé et Annuler partagent ce geste, la seule différence étant l'appel
            // ViewModel derrière (exitPhotoPlacement / cancelPhotoPlacement, RIC-183). La cible est
            // capturée AVANT de sortir du mode : le ViewModel l'efface dans cet appel, il n'y a donc
            // plus rien à lire après pour savoir quelle photo rouvrir. Partagé avec
            // ThreeStopJournalDetail (retour arrière aligné sur Annuler, RIC-183) : c'est cette vue
            // écran, et non le tiroir, qui sait rouvrir la visionneuse.
            val handlePhotoPlacementDone = {
                val target = photoPlacementTarget
                viewModel.exitPhotoPlacement()
                viewedPhotoIndex = target?.let { photoIndexToReopenAfterPlacement(it.id, currentPhotos) }
            }
            val handlePhotoPlacementCancel = {
                val target = photoPlacementTarget
                viewModel.cancelPhotoPlacement()
                viewedPhotoIndex = target?.let { photoIndexToReopenAfterPlacement(it.id, currentPhotos) }
            }
            // RIC-146 lot 3 : ce que la carte a besoin de savoir du résultat de l'Analyse (brief §3),
            // reconstruit seulement quand le résultat ou la coloration choisie change.
            val analysisMapData = remember(analysisResult, analysisColoring) {
                analysisResult?.let { result ->
                    com.bivouac.app.ui.map.AnalysisMapData(
                        daySegments = result.analysis.days.map { it.segments },
                        dayPauses = result.analysis.days.map { it.pauses },
                        dayPointCounts = detail.daySegments.map { it.points.size },
                        coloring = analysisColoring,
                    )
                }
            }
            Box(modifier = modifier.fillMaxSize()) {
                JournalMap(
                    track = detail.track,
                    bivouacPoints = journalMapBivouacs,
                    // RIC-226 : les nuits détectées à l'intérieur d'un jour comptent comme des
                    // jonctions pour le tracé (pointillé au-delà de 50 m, DayJunctions.recordingGaps).
                    dayBoundaryIndices = journalBivouacs.map { it.trackPointIndex } + detail.bivouacStopIndices,
                    // RIC-114 : mêmes coupures que le profil (toutes les jonctions de jours) : la
                    // distance de la bulle est celle de l'axe, somme des jours stockés. RIC-226 : plus
                    // les nuits à l'intérieur d'un jour, selon la règle des 50 m.
                    seriesBreaks = remember(journalBivouacs, detail.bivouacStopIndices) {
                        DayJunctions.journalSeriesBreaks(
                            journalBivouacs.map { it.trackPointIndex },
                            detail.track.points,
                            detail.bivouacStopIndices,
                        )
                    },
                    selectedLayer = selectedLayer,
                    recenterSignal = recenterSignal,
                    visibleMapHeightPx = visibleMapHeightPx,
                    mapTopInsetPx = mapTopInsetPx,
                    currentSection = currentSection,
                    onSectionSelected = onSectionSelected,
                    onLayerSelected = viewModel::setSelectedLayer,
                    onRecenter = { recenterSignal++ },
                    onMapTopMeasured = { mapBoxTopPx = it },
                    cursorIndex = cursorIndex,
                    onCursorChanged = { cursorIndex = it },
                    // RIC-43 : la croix de la bulle retire le curseur lui-même, pas seulement la
                    // bulle : c'est le curseur qui la fait exister, une bulle fermée sur un curseur
                    // resté planté reviendrait au moindre déplacement de la carte.
                    onCursorCleared = { cursorIndex = null },
                    photos = currentPhotos,
                    missingPhotoIds = missingPhotoIds,
                    onPhotoBubbleClick = { file ->
                        val index = currentPhotos.indexOfFirst {
                            LoggedTrackPhotoStore.resolve(journalContext, it.filePath) == file
                        }
                        if (index >= 0) viewedPhotoIndex = index
                    },
                    photoPlacementTarget = photoPlacementTarget,
                    onPhotoPlacementDrag = { pointIndex ->
                        photoPlacementTarget?.let { viewModel.updatePhotoPlacementPosition(it.id, pointIndex) }
                        photoPlacementPreviewIndex = pointIndex
                    },
                    onPhotoPlacementDone = handlePhotoPlacementDone,
                    onPhotoPlacementCancel = handlePhotoPlacementCancel,
                    nonFreeFeaturesDisabled = nonFreeFeaturesDisabled,
                    analysisModeActive = analysisModeActive,
                    analysisData = analysisMapData,
                )
                // RIC-146 lot 7 (brief Partie B/E) : le bouton rond de la carte et la légende
                // flottante du lot 3 disparaissent tous les deux avec cette conception 2 : le choix
                // Carnet/Analyse migre dans le tiroir (JournalViewModeSelector, sous le titre) et la
                // légende migre dans la ligne coloration/axe du contenu Analyse (AnalysisLegendAxisRow) ;
                // "plus de légende sur la carte" (brief Partie E).
                ThreeStopJournalDetail(
                    entry = detail.entry,
                    track = detail.track,
                    daySegments = detail.daySegments,
                    days = detail.days,
                    bivouacPoints = journalBivouacs,
                    bivouacStopIndices = detail.bivouacStopIndices,
                    activeCalibration = activeCalibration,
                    onCloseClick = viewModel::closeTrack,
                    onDeleteClick = viewModel::requestDelete,
                    onDuplicateClick = { viewModel.buildDuplicateForPlanification()?.let(onDuplicateToPlanification) },
                    onDetectBivouacsClick = viewModel::detectBivouacsOnCurrentTrack,
                    onSheetTopMeasured = { sheetTopPx = it },
                    // RIC-166 : le profil suit la position en cours de glissement pendant le mode
                    // placement ; hors de ce mode, il retrouve le curseur normal.
                    cursorIndex = photoPlacementPreviewIndex ?: cursorIndex,
                    onCursorDragged = { cursorIndex = it },
                    currentTags = currentTags,
                    tagsByTrackId = tagsByTrackId,
                    onSaveDetails = viewModel::saveDetails,
                    onRenameClick = { renameDialogVisible = true },
                    currentPhotos = currentPhotos,
                    // RIC-149 : dernier verrou de la sortie d'écran. Le dialogue bloquant couvre
                    // déjà la croix et le retour arrière par construction (c'est une fenêtre
                    // par-dessus tout l'écran) ; ce drapeau est ce qui tient si jamais un chemin
                    // lui échappait, la perte de photos n'étant pas rattrapable.
                    photoOperationInFlight = photoOperationProgress != null,
                    onAddPhotosClick = handleAddPhotosClick,
                    onDeletePhotoClick = viewModel::requestDeletePhoto,
                    onAdjustPhotoClick = viewModel::requestAdjustPhoto,
                    onPhotoClick = { index -> viewedPhotoIndex = index },
                    photosDirty = photosDirty,
                    onDiscardPhotoEdits = viewModel::discardPhotoEdits,
                    photosEnabled = photosEnabled,
                    photoPermissionDenied = photoPermissionDenied,
                    onOpenAppSettingsClick = { journalContext.openAppSettings() },
                    onEditingChanged = { isEditingDetail = it },
                    // RIC-183 : pour que le retour arrière (BackHandler plus bas) se comporte
                    // comme Annuler pendant le mode placement.
                    // RIC-184 : le même passage rouvre aussi la visionneuse et rend le tiroir à son
                    // cran d'avant (voir le LaunchedEffect sur drawer, plus bas).
                    photoPlacementActive = photoPlacementTarget != null,
                    onPhotoPlacementCancel = handlePhotoPlacementCancel,
                    // RIC-146 lot 3 : contenu des trois crans en mode Analyse (brief §4).
                    analysisModeActive = analysisModeActive,
                    onAnalysisModeChanged = { analysisModeActive = it },
                    analysisLoading = analysisLoading,
                    analysisResult = analysisResult,
                    analysisColoring = analysisColoring,
                    onAnalysisColoringChanged = { analysisColoring = it },
                    analysisAxis = analysisAxis,
                    onAnalysisAxisChanged = { analysisAxis = it },
                )
            }
        }
        // RIC-65 : la vue « plusieurs traces sur la carte » (BIV-48) et le chargement qui y mène ou
        // qui mène au détail restent sur le patron carte + tiroir : seul l'accueil liste (branche
        // else ci-dessous) quitte ce patron, la carte n'a jamais quitté son rôle ici.
        multiTrack != null || uiState is JournalUiState.Loading -> {
            // RIC-237 : le cran bas se mesure depuis le bord de la fenêtre, barre de navigation
            // comprise ; à trois boutons (opaque, 48 dp) le titre et la croix passaient dessous.
            // Même correction que la banque de Planification (RIC-224). Le
            // navigationBarsPadding() du contenu reste : la hauteur utile redevient 150 dp.
            val navigationBarHeight =
                with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
            BottomSheetScaffold(
                modifier = modifier,
                sheetPeekHeight = peekHeightAboveNavigationBar(navigationBarHeight, halfWindowHeight()),
                sheetContent = {
                    // Loading est émis par openTrack() comme par showOnMap() : sans ce rendu, taper
                    // une trace ne donnait aucun retour visuel le temps du parsing (RIC-95), et une
                    // trace illisible semblait juste ne rien faire (l'état Error est rendu en dialogue
                    // plus bas, la liste restant visible derrière).
                    if (uiState is JournalUiState.Loading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(vertical = 40.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    } else if (multiTrack != null) {
                        JournalMultiTrackContent(
                            entries = multiTrack.entries,
                            coloredTracks = coloredTracks,
                            highlightedTrackId = highlightedTrackId,
                            onHighlightToggle = onToggleHighlight,
                            onCloseClick = viewModel::closeMultiTrack,
                            onSheetTopMeasured = { sheetTopPx = it },
                        )
                    }
                },
            ) {
                JournalMap(
                    track = null,
                    selectedLayer = selectedLayer,
                    recenterSignal = recenterSignal,
                    visibleMapHeightPx = visibleMapHeightPx,
                    mapTopInsetPx = mapTopInsetPx,
                    currentSection = currentSection,
                    onSectionSelected = onSectionSelected,
                    onLayerSelected = viewModel::setSelectedLayer,
                    onRecenter = { recenterSignal++ },
                    onMapTopMeasured = { mapBoxTopPx = it },
                    cursorIndex = null,
                    onCursorChanged = {},
                    multiTracks = coloredTracks,
                    highlightedTrackId = highlightedTrackId,
                    onTraceTapped = onToggleHighlight,
                    nonFreeFeaturesDisabled = nonFreeFeaturesDisabled,
                )
            }
        }
        else -> {
            JournalHomeScreen(
                modifier = modifier,
                tracks = tracks,
                tracksLoaded = tracksLoaded,
                filteredTracks = filteredTracks,
                activeCalibration = activeCalibration,
                tagsByTrackId = tagsByTrackId,
                dayInfoByTrackId = dayInfoByTrackId,
                trackIdsWithPhotos = trackIdsWithPhotos,
                selectedFilterTags = selectedFilterTags,
                onToggleFilterTag = viewModel::toggleFilterTag,
                onImportClick = { pickGpxLauncher.launch(arrayOf("*/*")) },
                onTrackClick = viewModel::openTrack,
                selectionModeActive = selectionModeActive,
                selectedTrackIds = selectedTrackIds,
                onEnterSelectionMode = viewModel::enterSelectionMode,
                onExitSelectionMode = {
                    viewModel.exitSelectionMode()
                    if (calibrationSelectionActive) onCalibrationSelectionDone()
                },
                onToggleSelection = viewModel::toggleTrackSelection,
                onToggleYearSelection = viewModel::toggleYearSelection,
                onShowOnMap = viewModel::showOnMap,
                calibrationSelectionActive = calibrationSelectionActive,
                onConfirmCalibrationSelection = {
                    viewModel.confirmCalibrationSelection()
                    onCalibrationSelectionDone()
                },
                currentSection = currentSection,
                onSectionSelected = onSectionSelected,
                expandedYears = journalListExpandedYears,
                onExpandedYearsChanged = { journalListExpandedYears = it },
                listScrollState = journalListScrollState,
            )
        }
    }

    if (renameDialogVisible && detail != null) {
        var name by remember(detail.entry.id) { mutableStateOf(detail.entry.name) }
        AlertDialog(
            onDismissRequest = { renameDialogVisible = false },
            title = { Text(stringResource(R.string.journal_detail_rename_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    // RIC-176 : majuscule automatique en début de phrase, comme le champ de note ;
                    // un nom de trace est du texte libre, pas un identifiant.
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameCurrentTrack(name)
                    renameDialogVisible = false
                }) { Text(stringResource(R.string.common_save_button)) }
            },
            dismissButton = {
                TextButton(onClick = { renameDialogVisible = false }) {
                    Text(stringResource(R.string.common_cancel_button))
                }
            },
        )
    }

    if (importError != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissImportError,
            title = { Text(stringResource(R.string.journal_msg_import_failed_title)) },
            text = { Text(importError ?: "") },
            confirmButton = {
                TextButton(onClick = viewModel::dismissImportError) {
                    Text(stringResource(R.string.common_ok_button))
                }
            },
        )
    }

    // Échec d'ouverture d'une trace déjà dans le journal (fichier stocké illisible, trace
    // introuvable...) : fermer le dialogue ramène à la liste, déjà affichée derrière.
    (uiState as? JournalUiState.Error)?.let { error ->
        AlertDialog(
            onDismissRequest = viewModel::closeTrack,
            title = { Text(stringResource(R.string.journal_msg_open_failed_title)) },
            text = { Text(error.message) },
            confirmButton = {
                TextButton(onClick = viewModel::closeTrack) { Text(stringResource(R.string.common_ok_button)) }
            },
        )
    }

    multiFileImportChoice?.let { choice ->
        MultiFileImportChoiceDialog(
            fileCount = choice.fileCount,
            onMultiDay = viewModel::chooseMultiDayImport,
            onSeparate = viewModel::chooseSeparateImports,
            onCancel = viewModel::cancelMultiFileImport,
        )
    }

    importProgress?.let { progress -> ImportProgressDialog(progress) }

    separateImportReport?.let { report ->
        AlertDialog(
            onDismissRequest = viewModel::dismissSeparateImportReport,
            title = { Text(stringResource(R.string.journal_msg_separate_import_report_title)) },
            text = { Text(formatSeparateImportReport(report)) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissSeparateImportReport) {
                    Text(stringResource(R.string.common_ok_button))
                }
            },
        )
    }

    duplicateWarning?.let { warning ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDuplicateWarning,
            title = {
                Text(
                    when (warning) {
                        is DuplicateMatch.SharedDay -> stringResource(R.string.journal_msg_duplicate_day_title)
                        else -> stringResource(R.string.journal_msg_duplicate_track_title)
                    },
                )
            },
            text = { Text(formatDuplicateWarning(warning)) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmImportAnyway) {
                    Text(stringResource(R.string.journal_msg_import_anyway_button))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDuplicateWarning) {
                    Text(stringResource(R.string.common_cancel_button))
                }
            },
        )
    }

    // RIC-227 : une question par bivouac détecté, à l'import (après la décision sur le doublon,
    // avant l'enregistrement) et par l'action de menu « Détecter les bivouacs ».
    bivouacQuestion?.let { question ->
        BivouacDetectedDialog(
            question = question,
            onSplit = { viewModel.answerBivouacQuestion(BivouacReview.Answer.SPLIT) },
            onPause = { viewModel.answerBivouacQuestion(BivouacReview.Answer.PAUSE) },
        )
    }

    // RIC-227 : l'action de menu n'a rien à demander (aucun bivouac, ou tous déjà des fins de
    // journée) : un dialogue d'information à un bouton, « OK » comme les autres de l'écran.
    bivouacDetectMessage?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissBivouacDetectMessage,
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissBivouacDetectMessage) {
                    Text(stringResource(R.string.common_ok_button))
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteConfirmation,
            title = { Text(stringResource(R.string.journal_msg_delete_track_title)) },
            text = { Text(stringResource(R.string.journal_msg_delete_track_body, target.name)) },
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

    // RIC-43 : confirmation par dialogue plutôt qu'un simple snackbar (décidé en séance de
    // conception) : jamais un lot de plus de quelques photos à la fois, la friction reste
    // acceptable. Ne touche jamais l'original côté galerie système, seulement la copie locale.
    photoDeleteTarget?.let {
        AlertDialog(
            onDismissRequest = viewModel::dismissPhotoDeleteConfirmation,
            title = { Text(stringResource(R.string.journal_msg_delete_photo_title)) },
            text = { Text(stringResource(R.string.journal_msg_delete_photo_body)) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDeletePhoto) {
                    Text(stringResource(R.string.common_delete_button), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissPhotoDeleteConfirmation) {
                    Text(stringResource(R.string.common_cancel_button))
                }
            },
        )
    }

    // RIC-43 : l'accès à la galerie a été refusé pour de bon. Le seul retour possible à ce
    // stade, puisque le système ne redemandera plus rien et que l'application ne peut pas rouvrir
    // son invite. Il porte la seule action qui débloque vraiment la situation.
    if (photoPermissionBlockedDialog) {
        AlertDialog(
            onDismissRequest = { photoPermissionBlockedDialog = false },
            title = { Text(stringResource(R.string.journal_msg_photo_access_denied_title)) },
            text = { Text(stringResource(R.string.journal_msg_photo_access_denied_body)) },
            confirmButton = {
                TextButton(onClick = {
                    photoPermissionBlockedDialog = false
                    journalContext.openAppSettings()
                }) { Text(stringResource(R.string.journal_msg_open_settings_button)) }
            },
            dismissButton = {
                TextButton(onClick = { photoPermissionBlockedDialog = false }) {
                    Text(stringResource(R.string.common_cancel_button))
                }
            },
        )
    }

    // RIC-149 : les opérations photo longues, tant qu'elles durent. Bloquant et sans porte de
    // sortie, sur le patron du rattrapage de base au démarrage (voir ElevationBackfillGate) : la
    // sortie de l'écran attend déjà la fin de l'écriture (voir JournalViewModel.saveDetails), ce
    // dialogue est ce qui donne son sens à cette attente au lieu d'une app qui semble figée.
    //
    // Un seul dialogue pour l'import et pour l'enregistrement, et non deux composants voisins :
    // c'est la même attente vue par l'utilisateur, seul le titre change. La recette a montré que
    // c'est l'import qui la fait vraiment vivre (il lit et recopie chaque fichier, quand
    // l'enregistrement se contente d'un renommage suivi d'un insert), alors qu'il n'avait qu'un
    // indicateur circulaire en marge du bandeau, sans compteur, et laissait la croix de l'écran
    // cliquable pendant tout ce temps.
    //
    // Rendu ici, au niveau de l'écran, et non dans la vue détail : il couvre tous les chemins
    // (validation du sélecteur, disquette, bouton « Enregistrer » du dialogue de sortie) du seul
    // fait qu'il suit l'état du ViewModel, sans qu'aucun n'ait à y penser.
    //
    // RIC-156 : le dialogue lui-même est passé dans ui/components, partagé avec la sauvegarde et la
    // restauration des Réglages, et gagne au passage l'anti-flash : un enregistrement ne portant
    // que sur une photo ou deux se boucle en quelques dizaines de millisecondes (~43 ms mesurées en
    // recette) et faisait apparaître puis disparaître ce dialogue dans la même respiration. Le
    // drapeau qui verrouille l'écran (photoOperationInFlight plus haut) reste, lui, branché sur
    // l'état brut : rien de ce qui protège les données ne passe par l'anti-flash.
    BlockingProgressDialog(
        progress = photoOperationProgress?.let { progress ->
            BlockingProgress(
                title = when (progress.phase) {
                    PhotoOperationPhase.IMPORT -> stringResource(R.string.journal_msg_photo_import_progress_title)
                    PhotoOperationPhase.COMMIT -> stringResource(R.string.journal_msg_photo_commit_progress_title)
                },
                done = progress.done,
                total = progress.total,
            )
        },
    )

    // RIC-43 : échec d'une action photo (ajout, suppression, repositionnement, ouverture du
    // sélecteur filtré). Même traitement que importError ci-dessus : un dialogue à simple
    // acquittement, la vue détail restant utilisable derrière.
    photoError?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPhotoError,
            title = { Text(stringResource(R.string.journal_msg_photo_error_title)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissPhotoError) {
                    Text(stringResource(R.string.common_ok_button))
                }
            },
        )
    }

    // RIC-23 (lot D2) : message commun d'un échec d'écriture demandée (renommer, étiquettes et note).
    writeFailure?.let { failure -> WriteFailureDialog(failure, onDismiss = viewModel::dismissWriteFailure) }

    photoAddReport?.let { report ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPhotoAddReport,
            title = { Text(stringResource(R.string.journal_msg_photo_add_report_title)) },
            text = { Text(formatPhotoAddReport(report)) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissPhotoAddReport) {
                    Text(stringResource(R.string.common_ok_button))
                }
            },
        )
    }

    // currentPhotos.isNotEmpty() en garde : l'index survit à une rotation (rememberSaveable) et
    // la liste peut être devenue vide entre-temps, notamment parce que la fonctionnalité photos
    // vient d'être désactivée dans les Réglages (RIC-152). Une visionneuse sur zéro photo n'a
    // rien à montrer.
    viewedPhotoIndex?.takeIf { currentPhotos.isNotEmpty() }?.let { index ->
        PhotoViewerDialog(
            photos = currentPhotos,
            initialIndex = index.coerceIn(currentPhotos.indices),
            onDismiss = { viewedPhotoIndex = null },
            // RIC-157 : la montée en qualité de la photo affichée. Passée en paramètre plutôt que
            // le ViewModel entier : la visionneuse n'a besoin que de ça, et ça la garde montable
            // sans lui.
            resolveOriginal = viewModel::resolveOriginalUri,
            // RIC-161 : la barre d'actions ne montre qu'en mode édition (voir ThreeStopJournalDetail).
            editing = isEditingDetail,
            onAdjustClick = viewModel::requestAdjustPhoto,
            onDeleteClick = viewModel::requestDeletePhoto,
            // RIC-166 : ferme la visionneuse ET bascule la carte en mode placement, dans cet ordre :
            // c'est cette fonction qui porte les deux gestes que la visionneuse elle-même ne connaît
            // pas l'un de l'autre.
            onRepositionClick = { photo ->
                viewedPhotoIndex = null
                viewModel.requestPhotoPlacement(photo)
            },
            // RIC-178 : la trace ouverte, pour que la visionneuse puisse rejouer
            // PhotoPositionCorrelator sur la photo affichée (voir PhotoViewerDialog.autoPositionMenuEntry).
            trackPoints = detail?.track?.points.orEmpty(),
            onRestoreAutoPositionClick = viewModel::restorePhotoAutoPosition,
            onToggleShownOnMap = viewModel::togglePhotoShownOnMap,
            onCaptionClick = viewModel::requestPhotoCaptionEdit,
        )
    }

    // RIC-143/144 : l'éditeur « Ajuster ». Hissé ici, au niveau de l'écran, comme la visionneuse et
    // pour la même raison : c'est un plein écran, il n'a rien à faire à l'intérieur du tiroir de la
    // vue détail. La photo vient de currentPhotos, donc avec les ajustements en attente déjà
    // superposés : rouvrir l'éditeur reprend le brouillon en cours.
    photoAdjustTarget?.let { target ->
        PhotoAdjustDialog(
            photo = currentPhotos.find { it.id == target.id } ?: target,
            onCancel = viewModel::dismissPhotoAdjust,
            onConfirm = { adjustments -> viewModel.applyPhotoAdjustments(target.id, adjustments) },
        )
    }

    // RIC-170 : la saisie de légende, hissée ici pour la même raison que l'éditeur « Ajuster »
    // ci-dessus (elle peut s'ouvrir depuis la visionneuse, qui est elle-même hissée). La photo vient
    // de currentPhotos, comme photoAdjustTarget : rouvrir la saisie reprend la légende du brouillon
    // en cours, y compris avant d'avoir enregistré.
    photoCaptionTarget?.let { target ->
        PhotoCaptionDialog(
            photo = currentPhotos.find { it.id == target.id } ?: target,
            onCancel = viewModel::dismissPhotoCaptionEdit,
            onConfirm = { caption -> viewModel.applyPhotoCaption(target.id, caption) },
        )
    }

    // Le dialogue s'ouvre dès le début de la requête MediaStore, pas seulement quand elle a
    // abouti : sur une pellicule fournie elle prend une seconde ou deux, pendant lesquelles
    // l'appui sur « Ajouter » ne donnait aucun retour. C'est aussi ce qui rend enfin atteignable
    // le CircularProgressIndicator du dialogue, jusqu'ici du code mort.
    if (photoPickerLoading || photoPickerCandidates != null) {
        PhotoPickerDialog(
            candidates = photoPickerCandidates.orEmpty(),
            loading = photoPickerLoading,
            scope = photoPickerScope,
            // Relu à chaque recomposition et non mémorisé : le dialogue système de re-sélection
            // peut faire passer l'app d'un accès partiel à un accès complet pendant que ce
            // sélecteur est ouvert, auquel cas le bandeau doit disparaître de lui-même.
            partialAccess = PhotoLibraryPermission.isPartialAccess(journalContext),
            onScopeChange = viewModel::setPhotoPickerScope,
            onSelectMorePhotos = { selectMorePhotosLauncher.launch(PhotoLibraryPermission.requestedPermissions) },
            onOpenAppSettings = { journalContext.openAppSettings() },
            onConfirm = viewModel::confirmPhotoSelection,
            onDismiss = viewModel::closePhotoPicker,
        )
    }
}

/**
 * RIC-43 : ce que le bilan de fin de lot dit, quand il a quelque chose à dire (voir
 * JournalViewModel.addPhotos). Les doublons et les échecs sont les deux lignes qui comptent : la
 * première explique pourquoi la sélection ne se retrouve pas entièrement dans le bandeau, la
 * seconde qu'il reste quelque chose à refaire.
 */
@Composable
private fun formatPhotoAddReport(report: PhotoAddReport): String {
    val lines = mutableListOf<String>()
    // RIC-149 : « en attente d'enregistrement » et non « ajoutée » tout court : à ce stade les
    // photos sont en transit, visibles dans le bandeau mais pas encore dans le Journal. Le
    // bilan reste rendu au moment de la sélection, seul instant où l'on sait ce qui a été
    // écarté ou n'a pas pu être lu ; le décaler à la sauvegarde reviendrait à annoncer un
    // doublon plusieurs minutes après le geste qui l'a produit.
    //
    // RIC-189 (lot 2 i18n) : la branche 0 reste du code et ne devient pas une quantité `zero` du
    // plurals : Android n'honore cette quantité ni en français ni en anglais (règle CLDR), elle
    // serait écrite pour rien et ne sortirait jamais.
    lines += if (report.added == 0) {
        stringResource(R.string.journal_msg_no_photos_added)
    } else {
        pluralStringResource(R.plurals.journal_msg_photos_added_count, report.added, report.added)
    }
    if (report.duplicatesSkipped > 0) {
        lines += pluralStringResource(
            R.plurals.journal_msg_photos_duplicates_skipped_count,
            report.duplicatesSkipped,
            report.duplicatesSkipped,
        )
    }
    if (report.failed > 0) {
        lines += pluralStringResource(R.plurals.journal_msg_photos_failed_count, report.failed, report.failed)
    }
    return lines.joinToString("\n")
}

/**
 * RIC-65 écran 4 : dès que le sélecteur renvoie plus d'un fichier. Les deux interprétations
 * possibles sont proposées telles quelles, sans détection automatique : « Un seul trek » est mis
 * en avant comme cas jugé le plus fréquent, « Abandonner » reste une porte de sortie explicite
 * quand le lot est un mélange des deux.
 *
 * Même habillage que le choix d'univers de RIC-104, via [ChoiceOptionCard] : les deux dialogues
 * posent la même sorte de question et se suivent parfois dans la même seconde, quand un lot arrive
 * de l'extérieur.
 */
@Composable
private fun MultiFileImportChoiceDialog(
    fileCount: Int,
    onMultiDay: () -> Unit,
    onSeparate: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.journal_msg_multi_import_choice_title, fileCount)) },
        // Les deux choix vivent dans le corps du dialogue plutôt que dans ses slots d'action :
        // c'est ce qui permet de les empiler pleine largeur et de hiérarchiser visuellement le
        // trek multi-jours. Ne reste dans les actions que la porte de sortie.
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Conservé de RIC-41 : importer un lot a l'air irréversible, et savoir que rien
                // n'est encore écrit est ce qui permet d'ouvrir ce dialogue sans crainte.
                Text(stringResource(R.string.journal_msg_multi_import_nothing_yet))
                ChoiceOptionCard(
                    icon = Icons.Default.ContentCopy,
                    title = stringResource(R.string.journal_msg_multi_import_separate_title),
                    subtitle = stringResource(R.string.journal_msg_multi_import_separate_subtitle, fileCount),
                    onClick = onSeparate,
                )
                ChoiceOptionCard(
                    icon = Icons.Default.Terrain,
                    title = stringResource(R.string.journal_msg_multi_import_multiday_title),
                    subtitle = stringResource(R.string.journal_msg_multi_import_multiday_subtitle),
                    onClick = onMultiDay,
                    recommended = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.journal_msg_multi_import_cancel_button))
            }
        },
    )
}

/**
 * Attente d'import : volontairement sans aucune porte de sortie, ni bouton, ni retour arrière, ni
 * clic à côté. Un import écrit en base fichier par fichier ; laisser l'écran manipulable pendant
 * ce temps, c'est laisser ouvrir une trace dont l'import n'est pas fini, ou en relancer un second
 * par-dessus le premier. L'annuler proprement supposerait de savoir défaire un lot à moitié
 * écrit, ce qui n'existe pas ici.
 */
@Composable
private fun ImportProgressDialog(progress: ImportProgress) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.journal_msg_import_progress_title)) },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                Text(
                    when (progress) {
                        // La calibration Auto reparse tout le journal : sur une banque fournie
                        // c'est l'étape la plus longue, et la nommer évite de croire à un blocage.
                        ImportProgress.Calibrating -> stringResource(R.string.journal_msg_import_calibrating)
                        is ImportProgress.Reading -> when {
                            progress.total == 1 -> stringResource(R.string.journal_msg_import_reading_single)
                            progress.done == 0 && progress.total > 1 -> stringResource(
                                R.string.journal_msg_import_reading_start,
                                progress.total,
                            )
                            else -> stringResource(
                                R.string.journal_msg_import_reading_progress,
                                progress.done + 1,
                                progress.total,
                            )
                        }
                    },
                )
            }
        },
        confirmButton = {},
    )
}

/**
 * Deux ressemblances de nature différente, donc deux formulations. Le doublon probable relève de
 * l'indice (même date, distance voisine), le jour partagé relève du fait établi : le fichier est
 * identique à l'octet près. La question posée reste la même dans les deux cas, parce que
 * l'intention, elle, n'est certaine ni dans un cas ni dans l'autre.
 */
@Composable
private fun formatDuplicateWarning(warning: DuplicateMatch): String {
    val existingName = warning.existing.name
    val existingDate = formatStartedAtWithTime(warning.existing.startedAt, appLocale())
    // RIC-189 (lot 2 i18n) : trois phrases entières et non plus un sujet variable collé à un
    // suffixe commun. La composition marchait en français, où le complément suit toujours le
    // sujet ; elle ne survit pas à une langue qui range ses mots autrement, et elle prive le
    // traducteur de la phrase qu'il doit traduire.
    return when (warning) {
        is DuplicateMatch.SharedDay -> when {
            warning.incomingDays == 1 -> stringResource(
                R.string.journal_msg_duplicate_single_day_body,
                existingName,
                existingDate,
            )
            warning.sharedDays == 1 -> stringResource(
                R.string.journal_msg_duplicate_one_shared_day_body,
                existingName,
                existingDate,
            )
            else -> stringResource(
                R.string.journal_msg_duplicate_multi_shared_days_body,
                warning.sharedDays,
                existingName,
                existingDate,
            )
        }
        else -> stringResource(R.string.journal_msg_duplicate_track_body, existingName, existingDate)
    }
}

private const val MaxReportedProbableDuplicates = 5

@Composable
private fun formatSeparateImportReport(report: SeparateImportReport): String {
    val lines = mutableListOf<String>()
    // RIC-189 (lot 2 i18n) : branche 0 gardée dans le code, quantité `zero` d'Android non honorée
    // en français ni en anglais. Même raison que formatPhotoAddReport.
    lines += if (report.imported == 0) {
        stringResource(R.string.journal_msg_no_tracks_imported)
    } else {
        pluralStringResource(R.plurals.journal_msg_tracks_imported_count, report.imported, report.imported)
    }
    if (report.duplicatesSkipped > 0) {
        lines += pluralStringResource(
            R.plurals.journal_msg_files_duplicates_skipped_count,
            report.duplicatesSkipped,
            report.duplicatesSkipped,
        )
    }
    if (report.failed > 0) {
        lines += pluralStringResource(R.plurals.journal_msg_files_failed_count, report.failed, report.failed)
    }
    // Le signalement des doublons probables tient dans ce bilan plutôt que dans un popup par
    // fichier : le bilan est déjà l'écran à simple acquittement de fin de lot, et multiplier les
    // popups sur un import de masse reviendrait à réintroduire l'interruption qu'on vient
    // justement de supprimer. En dernier, c'est la seule ligne qui appelle une vérification.
    if (report.probableDuplicateNames.isNotEmpty()) {
        // Plafonné : le corps d'un AlertDialog ne défile pas, une liste de 20 noms déborderait de
        // l'écran. Le reste est compté, jamais escamoté en silence.
        val shown = report.probableDuplicateNames.take(MaxReportedProbableDuplicates)
        val hidden = report.probableDuplicateNames.size - shown.size
        // Le motif de la puce est lu une fois hors de joinToString : cette dernière n'est pas une
        // fonction inline, une lecture de ressource ne peut donc pas vivre dans sa lambda.
        val bullet = stringResource(R.string.journal_msg_probable_duplicate_bullet)
        val more = if (hidden > 0) {
            "\n" + pluralStringResource(R.plurals.journal_msg_probable_duplicate_more, hidden, hidden)
        } else {
            ""
        }
        val names = shown.joinToString("\n") { String.format(bullet, it) } + more
        // Le saut de ligne d'ouverture reste ici : il sépare ce bloc du reste du bilan, il ne fait
        // pas partie de la phrase et n'a rien à faire dans la ressource.
        lines += "\n" + if (report.probableDuplicateNames.size == 1) {
            stringResource(R.string.journal_msg_probable_duplicate_single, names)
        } else {
            stringResource(R.string.journal_msg_probable_duplicate_multi, names)
        }
    }
    return lines.joinToString("\n")
}

@Composable
private fun JournalMap(
    track: HikeTrack?,
    bivouacPoints: List<BivouacPoint> = emptyList(),
    dayBoundaryIndices: List<Int> = emptyList(),
    seriesBreaks: Set<Int> = emptySet(),
    selectedLayer: com.bivouac.app.ui.map.MapLayer,
    recenterSignal: Int,
    visibleMapHeightPx: Int,
    mapTopInsetPx: Int,
    currentSection: AppSection,
    onSectionSelected: (AppSection) -> Unit,
    onLayerSelected: (com.bivouac.app.ui.map.MapLayer) -> Unit,
    onRecenter: () -> Unit,
    onMapTopMeasured: (Int) -> Unit,
    cursorIndex: Int?,
    onCursorChanged: (Int) -> Unit,
    onCursorCleared: () -> Unit = {},
    photos: List<LoggedTrackPhotoEntity> = emptyList(),
    missingPhotoIds: Set<Long> = emptySet(),
    onPhotoBubbleClick: (File) -> Unit = {},
    // RIC-166 : voir HikeMapView. Null hors mode placement, ce qui est le cas partout ailleurs que
    // dans le détail Journal en édition.
    photoPlacementTarget: LoggedTrackPhotoEntity? = null,
    onPhotoPlacementDrag: (Int) -> Unit = {},
    onPhotoPlacementDone: () -> Unit = {},
    onPhotoPlacementCancel: () -> Unit = {},
    multiTracks: List<ColoredTrack> = emptyList(),
    highlightedTrackId: String? = null,
    onTraceTapped: (String) -> Unit = {},
    nonFreeFeaturesDisabled: Boolean = false,
    // RIC-146 lot 3 : `false`/`null` partout ailleurs (accueil, vue multi-traces), qui n'appellent
    // pas ces deux paramètres. Lot 7 (brief Partie B) : le bouton rond du mode a disparu, le choix
    // vit désormais dans le tiroir (JournalViewModeSelector) ; ces deux paramètres ne servent plus
    // qu'à faire suivre la coloration à la carte.
    analysisModeActive: Boolean = false,
    analysisData: com.bivouac.app.ui.map.AnalysisMapData? = null,
) {
    Box(
        modifier = Modifier.fillMaxSize().onGloballyPositioned {
            onMapTopMeasured(it.positionInRoot().y.toInt())
        },
    ) {
        HikeMapView(
            track = track,
            bivouacPoints = bivouacPoints,
            selectedLayer = selectedLayer,
            recenterSignal = recenterSignal,
            visibleHeightPx = visibleMapHeightPx,
            topInsetPx = mapTopInsetPx,
            onTrackTapped = onCursorChanged,
            onBivouacMoved = { _, _ -> },
            onBivouacDragPreview = { _, _ -> },
            bivouacsReadOnly = true,
            dayBoundaryIndices = dayBoundaryIndices,
            seriesBreaks = seriesBreaks,
            cursorIndex = cursorIndex,
            onCursorChanged = onCursorChanged,
            onCursorCleared = onCursorCleared,
            photos = photos,
            missingPhotoIds = missingPhotoIds,
            onPhotoBubbleClick = onPhotoBubbleClick,
            photoPlacementTarget = photoPlacementTarget,
            onPhotoPlacementDrag = onPhotoPlacementDrag,
            multiTracks = multiTracks,
            highlightedTrackId = highlightedTrackId,
            onTraceTapped = onTraceTapped,
            analysisData = if (analysisModeActive) analysisData else null,
            modifier = Modifier.fillMaxSize(),
        )
        Column(
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionMenuButton(current = currentSection, onSelect = onSectionSelected)
            MapControls(
                selectedLayer = selectedLayer,
                onLayerSelected = onLayerSelected,
                recenterEnabled = track != null || multiTracks.isNotEmpty(),
                onRecenterClick = onRecenter,
                nonFreeFeaturesDisabled = nonFreeFeaturesDisabled,
            )
        }
        // RIC-43 : la bannière « Fais glisser le repère sur la carte » vivait ici. Elle est revenue
        // avec RIC-166, sous une autre forme (bandeau + bouton « Terminé », écran 4 de la maquette
        // validée le 2026-09-16) : voir PhotoPlacementBanner ci-dessous.
        if (photoPlacementTarget != null) {
            PhotoPlacementBanner(
                onDone = onPhotoPlacementDone,
                onCancel = onPhotoPlacementCancel,
                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(16.dp),
            )
        }
    }
}

/**
 * RIC-166 : le bandeau du mode placement, écran 4 de la maquette validée le 2026-09-16. TopStart et
 * non TopCenter : les contrôles de couche/section occupent déjà tout le TopEnd (voir ci-dessus), et
 * la note Esri du satellite le TopStart en fond de carte, jamais visible ici puisque le mode
 * placement est propre au détail Journal, qui n'affiche pas cette attribution.
 *
 * RIC-183 : « Annuler » à gauche de « Terminé », seule façon de quitter le mode sans garder le
 * déplacement (auparavant il fallait abandonner toute l'édition). Texte d'aide raccourci pour
 * laisser la place aux deux boutons sur une ligne à 360 dp, la plus étroite des largeurs visées.
 */
@Composable
private fun PhotoPlacementBanner(onDone: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFFEBEBE2),
        tonalElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(R.string.journal_photos_placement_banner_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF1A1C19),
                modifier = Modifier.weight(1f, fill = false),
            )
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.common_cancel_button))
            }
            Button(
                onClick = onDone,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Text(stringResource(R.string.common_done_button))
            }
        }
    }
}

/**
 * RIC-65 : accueil du Journal, écran plein natif (Scaffold + FAB) : plus de tiroir ni de carte
 * ici, la carte reste réservée à la vue trois crans d'une rando ouverte. Deux contenus possibles
 * selon qu'une trace a *déjà* été importée un jour ou non : [neverImported] est le seul cas qui
 * garde un CTA plein écran, un filtre à zéro résultat retombe sur le FAB comme l'état peuplé.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JournalHomeScreen(
    modifier: Modifier = Modifier,
    tracks: List<LoggedTrackEntity>,
    // Distinct de tracks.isEmpty() : tant que la toute première lecture de la base n'a pas abouti,
    // tracks vaut emptyList() par construction : sans ce drapeau, un démarrage à froid sur le
    // Journal avec une base bien remplie affichait une bouffée de l'écran vide avant la liste
    // réelle. Voir JournalViewModel.tracksLoaded.
    tracksLoaded: Boolean,
    filteredTracks: List<LoggedTrackEntity>,
    activeCalibration: SpeedCalibration,
    tagsByTrackId: Map<String, List<String>>,
    dayInfoByTrackId: Map<String, JournalDayInfo>,
    // RIC-141 : les traces qui ont au moins une photo, pour le picto de la ligne. Un set et non un
    // compte : la ligne ne dit que « il y en a », jamais combien.
    trackIdsWithPhotos: Set<String>,
    selectedFilterTags: Set<String>,
    onToggleFilterTag: (String) -> Unit,
    onImportClick: () -> Unit,
    onTrackClick: (LoggedTrackEntity) -> Unit,
    selectionModeActive: Boolean,
    selectedTrackIds: Set<String>,
    onEnterSelectionMode: (String) -> Unit,
    onExitSelectionMode: () -> Unit,
    onToggleSelection: (String) -> Unit,
    onToggleYearSelection: (List<String>) -> Unit,
    onShowOnMap: () -> Unit,
    calibrationSelectionActive: Boolean,
    onConfirmCalibrationSelection: () -> Unit,
    currentSection: AppSection,
    onSectionSelected: (AppSection) -> Unit,
    // RIC-102 : hissés par l'appelant (JournalScreen), qui seul reste composé pendant l'aller-retour
    // vers une rando ouverte : voir le commentaire là-bas.
    expandedYears: Set<Int>?,
    onExpandedYearsChanged: (Set<Int>?) -> Unit,
    listScrollState: ScrollState,
) {
    val neverImported = tracks.isEmpty()
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AppScreenHeader(
                title = stringResource(R.string.journal_list_screen_title),
                currentSection = currentSection,
                onSectionSelected = onSectionSelected,
            )
        },
        floatingActionButton = {
            // Le CTA plein écran de l'état vraiment vide (ci-dessous) est la seule action possible
            // de cet écran : un FAB par-dessus ferait doublon. Masqué aussi tant que le chargement
            // n'a pas abouti : pas d'action tant qu'on ne sait pas encore laquelle est de mise.
            if (tracksLoaded && !neverImported) {
                // Patron Material : le FAB étendu se replie en carré arrondi quand le contenu
                // prend le dessus. Déclenché par la position de défilement et non par la longueur
                // de la liste : c'est ce que documente M3, et ça garde le libellé tant qu'il y a
                // la place de le lire. derivedStateOf pour ne recomposer qu'au basculement, pas à
                // chaque pixel défilé.
                val expanded by remember(listScrollState) {
                    derivedStateOf { listScrollState.value == 0 }
                }
                ExtendedFloatingActionButton(
                    onClick = onImportClick,
                    expanded = expanded,
                    // Une fois replié, l'icône est tout ce qui reste à annoncer ; étendu, le
                    // libellé s'en charge déjà et le répéter ferait doublon à la lecture d'écran.
                    icon = {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = if (expanded) {
                                null
                            } else {
                                stringResource(R.string.journal_list_add_track_button)
                            },
                        )
                    },
                    text = { Text(stringResource(R.string.journal_list_add_track_button)) },
                )
            }
        },
    ) { paddingValues ->
        if (!tracksLoaded) {
            // Fenêtre habituellement très courte (lecture Room locale) mais bien réelle sur une
            // base conséquente ou un appareil lent : un indicateur plutôt qu'un écran blanc, sans
            // se prononcer sur vide ou peuplé avant de le savoir vraiment.
            Box(
                modifier = Modifier.padding(paddingValues).fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else if (neverImported) {
            FullScreenEmptyState(
                icon = Icons.Default.Terrain,
                title = stringResource(R.string.journal_list_empty_title),
                subtitle = stringResource(R.string.journal_list_empty_subtitle),
                buttonText = stringResource(R.string.journal_list_add_track_button),
                onButtonClick = onImportClick,
                modifier = Modifier.padding(paddingValues).fillMaxSize(),
            )
        } else {
            JournalPopulatedList(
                tracks = tracks,
                filteredTracks = filteredTracks,
                activeCalibration = activeCalibration,
                tagsByTrackId = tagsByTrackId,
                dayInfoByTrackId = dayInfoByTrackId,
                trackIdsWithPhotos = trackIdsWithPhotos,
                selectedFilterTags = selectedFilterTags,
                onToggleFilterTag = onToggleFilterTag,
                onTrackClick = onTrackClick,
                selectionModeActive = selectionModeActive,
                selectedTrackIds = selectedTrackIds,
                onEnterSelectionMode = onEnterSelectionMode,
                onExitSelectionMode = onExitSelectionMode,
                onToggleSelection = onToggleSelection,
                onToggleYearSelection = onToggleYearSelection,
                onShowOnMap = onShowOnMap,
                calibrationSelectionActive = calibrationSelectionActive,
                onConfirmCalibrationSelection = onConfirmCalibrationSelection,
                onOpenBilan = { onSectionSelected(AppSection.BILAN) },
                expandedYears = expandedYears,
                onExpandedYearsChanged = onExpandedYearsChanged,
                scrollState = listScrollState,
                modifier = Modifier.padding(paddingValues).fillMaxSize(),
            )
        }
    }
}

/**
 * RIC-65 écran 2 : résumé global, non couplé aux filtres/chips actifs : les croisements par
 * filtre relèvent de l'écran Bilan lui-même (RIC-19), pas de cette carte.
 *
 * RIC-19 : fine enveloppe autour de [TotalsCapsule], désormais partagé avec l'écran Bilan : voir sa
 * kdoc pour le design (fond neutre, grille d'icônes colorées) qui remplace l'ancien fond
 * `secondaryContainer` plein propre à cette carte. [onClick] ouvre l'écran Bilan complet.
 */
@Composable
private fun JournalBilanCard(
    total: Int,
    stats: AggregatedStats,
    bivouacCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TotalsCapsule(
        // RIC-192 : le total porte le séparateur de milliers de la locale, l'entier choisissant
        // toujours la forme plurielle.
        totalLabel = pluralStringResource(
            R.plurals.journal_list_total_hikes_count,
            total,
            formatGroupedInt(total),
        ),
        stats = stats.stats,
        bivouacCount = bivouacCount,
        modifier = modifier,
        onClick = onClick,
        // RIC-209 (brief Partie B) : durée réelle agrégée.
        duration = stats.duration.toDurationDisplay(),
    )
}

/**
 * RIC-65 écrans 2 et 3 : la liste peuplée, avec le Bilan et les chips toujours affichés : un
 * filtre à zéro résultat (écran 3) n'en masque que le contenu de la liste, pas ces deux-là.
 */
@Composable
private fun JournalPopulatedList(
    tracks: List<LoggedTrackEntity>,
    filteredTracks: List<LoggedTrackEntity>,
    activeCalibration: SpeedCalibration,
    tagsByTrackId: Map<String, List<String>>,
    dayInfoByTrackId: Map<String, JournalDayInfo>,
    // RIC-141 : les traces qui ont au moins une photo, pour le picto de la ligne. Un set et non un
    // compte : la ligne ne dit que « il y en a », jamais combien.
    trackIdsWithPhotos: Set<String>,
    selectedFilterTags: Set<String>,
    onToggleFilterTag: (String) -> Unit,
    onTrackClick: (LoggedTrackEntity) -> Unit,
    selectionModeActive: Boolean,
    selectedTrackIds: Set<String>,
    onEnterSelectionMode: (String) -> Unit,
    onExitSelectionMode: () -> Unit,
    onToggleSelection: (String) -> Unit,
    onToggleYearSelection: (List<String>) -> Unit,
    onShowOnMap: () -> Unit,
    calibrationSelectionActive: Boolean,
    onConfirmCalibrationSelection: () -> Unit,
    onOpenBilan: () -> Unit,
    // RIC-102 : hissés par l'appelant (JournalScreen) pour survivre à l'aller-retour vers une
    // rando ouverte, ce composable-ci se démontant et se remontant à chaque fois : voir le
    // commentaire sur JournalScreen. null (et non un set vide) veut dire « aucun choix manuel
    // encore » : c'est seulement dans ce cas que l'année la plus récente s'ouvre par défaut.
    expandedYears: Set<Int>?,
    onExpandedYearsChanged: (Set<Int>?) -> Unit,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
) {
    val groups = remember(filteredTracks, activeCalibration, dayInfoByTrackId) {
        groupByYear(filteredTracks, activeCalibration, dayInfoByTrackId)
    }
    val resolvedExpandedYears = expandedYears ?: setOfNotNull(groups.firstOrNull()?.year)
    // Sur `tracks` et non `filteredTracks` : le Bilan reste global, un filtre actif n'en retire
    // rien (RIC-65 écran 3).
    val bilanStats = remember(tracks, activeCalibration, dayInfoByTrackId) {
        aggregateStats(tracks, activeCalibration, dayInfoByTrackId)
    }
    // RIC-234 : chiffres d'affichage répartis au plus grand reste, capsule, années, randos. Calculés
    // ici et non dans le remember de `groups` : il faut la capsule (`tracks`) ET les années
    // (`filteredTracks`), qui ne se rejoignent qu'à cet endroit. `groups` garde les valeurs réelles.
    // Les années ne sont ajustées contre la capsule que si elles couvrent tout le Journal (aucun
    // filtre n'en retire) : sinon la capsule n'est pas leur somme, et forcer l'égalité serait faux.
    val displayList = remember(groups, bilanStats, tracks, filteredTracks) {
        displayJournalList(
            groups = groups,
            capsule = if (filteredTracks.size == tracks.size) bilanStats.stats.toDisplayFigures() else null,
        )
    }
    // RIC-19 : bivouacCount découle de dayCount, toujours connu (contrairement aux dates, qui
    // dépendent d'un horodatage GPX exploitable) : voir JournalDayInfo.bivouacCount.
    val bilanBivouacCount = remember(tracks, dayInfoByTrackId) {
        tracks.sumOf { dayInfoByTrackId[it.id]?.bivouacCount ?: 0 }
    }

    // System tags always offered (even before ever used) so the filter is discoverable; free tags
    // only once at least one track actually has them.
    val allFilterTags = remember(tagsByTrackId) {
        (SystemTag.entries.map { it.value } + tagsByTrackId.values.flatten()).distinct()
    }

    Column(
        modifier = modifier
            .verticalScroll(scrollState)
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = 96.dp),
    ) {
        JournalBilanCard(total = tracks.size, stats = bilanStats, bivouacCount = bilanBivouacCount, onClick = onOpenBilan)
        // RIC-197 : le cartouche compte TOUJOURS tout le Journal, jamais la liste filtrée
        // ci-dessous (voir le commentaire de JournalBilanCard) ; ce trait les sépare visuellement
        // pour ne pas laisser croire, filtre actif, que le total suit le filtre. Placé avant les
        // chips : elles filtrent la liste, elles en font partie, pas du cartouche.
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
        if (allFilterTags.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                allFilterTags.forEach { tag ->
                    FilterChip(
                        selected = tag in selectedFilterTags,
                        onClick = { onToggleFilterTag(tag) },
                        label = { Text(tagLabel(tag)) },
                    )
                }
            }
        }
        if (filteredTracks.isEmpty()) {
            // RIC-65 écran 3 : les traces existent, seul le filtre actif n'en retient aucune :
            // registre visuel proche de l'écran 1 mais sans CTA, rien à importer ici.
            Box(modifier = Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Terrain,
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.journal_list_filter_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.journal_list_filter_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@Column
        }
        // RIC-113 : plus de "tout afficher" sans rien choisir : sur un grand Journal (des
        // dizaines de traces) ça revenait à reparser et superposer tout le Journal d'un coup,
        // lent et illisible. La ligne n'existe donc plus dans ce cas, pas juste désactivée
        // ("libérer l'espace"). Elle reste pour une sélection manuelle d'au moins 2 traces
        // (0 ou 1 se consulte déjà en tapant dessus, pas besoin d'un bouton dédié), et pour le cas
        // filtre-actif-sans-sélection : un tag filtré donne en pratique un petit sous-ensemble
        // (2 à 8 traces sur un vrai Journal de 103), le problème de départ ne s'y pose pas.
        val filterActive = selectedFilterTags.isNotEmpty()
        val showMapRow = calibrationSelectionActive ||
            selectedTrackIds.size >= 2 ||
            (selectedTrackIds.isEmpty() && filterActive)
        if (showMapRow) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = if (calibrationSelectionActive) onConfirmCalibrationSelection else onShowOnMap,
                    // A calibration fit needs at least 2 traces (see MIN_TRACKS_FOR_CALIBRATION); the
                    // ordinary "show on map" action has no such floor, 0 or 1 is a perfectly normal
                    // selection there.
                    enabled = !calibrationSelectionActive ||
                        selectedTrackIds.size >= SpeedCalibrationCalculator.MIN_TRACKS_FOR_CALIBRATION,
                    modifier = Modifier.weight(1f),
                ) {
                    // RIC-192 : les trois libellés de ce même bouton portent le séparateur de
                    // milliers de la locale, sinon le compte changerait de forme selon la branche.
                    Text(
                        when {
                            calibrationSelectionActive -> stringResource(
                                R.string.journal_list_confirm_selection_button,
                                formatGroupedInt(selectedTrackIds.size),
                            )
                            selectedTrackIds.isEmpty() -> pluralStringResource(
                                R.plurals.journal_list_show_results_on_map_button,
                                filteredTracks.size,
                                formatGroupedInt(filteredTracks.size),
                            )
                            else -> stringResource(
                                R.string.journal_list_show_selection_on_map_button,
                                formatGroupedInt(selectedTrackIds.size),
                            )
                        },
                    )
                }
                if (selectionModeActive) {
                    IconButton(onClick = onExitSelectionMode) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.journal_list_cancel_selection_description),
                        )
                    }
                }
            }
        }
        if (calibrationSelectionActive && selectedTrackIds.size < SpeedCalibrationCalculator.MIN_TRACKS_FOR_CALIBRATION) {
            Text(
                stringResource(R.string.journal_list_min_selection_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        displayList.groups.forEach { group ->
            HorizontalDivider()
            YearHeader(
                group = group,
                expanded = group.year in resolvedExpandedYears,
                selectionModeActive = selectionModeActive,
                selectionState = when {
                    group.entries.none { it.id in selectedTrackIds } -> ToggleableState.Off
                    group.entries.all { it.id in selectedTrackIds } -> ToggleableState.On
                    else -> ToggleableState.Indeterminate
                },
                onToggle = {
                    onExpandedYearsChanged(
                        if (group.year in resolvedExpandedYears) {
                            resolvedExpandedYears - group.year
                        } else {
                            resolvedExpandedYears + group.year
                        },
                    )
                },
                onToggleSelection = { onToggleYearSelection(group.entries.map { it.id }) },
            )
            if (group.year in resolvedExpandedYears) {
                group.entries.forEach { entry ->
                    HorizontalDivider()
                    JournalTrackRow(
                        entry = entry,
                        displayFigures = displayList.rowFigures[entry.id],
                        dayInfo = dayInfoByTrackId[entry.id],
                        hasPhotos = entry.id in trackIdsWithPhotos,
                        activeCalibration = activeCalibration,
                        selectionModeActive = selectionModeActive,
                        selected = entry.id in selectedTrackIds,
                        onClick = { onTrackClick(entry) },
                        onToggleSelection = { onToggleSelection(entry.id) },
                        onLongClick = {
                            if (selectionModeActive) onToggleSelection(entry.id) else onEnterSelectionMode(entry.id)
                        },
                    )
                }
            }
        }
        HorizontalDivider()
    }
}

// RIC-209 (brief Partie B) : durée réelle si RealDurationCalculator en a trouvé une pour cette
// rando/ce jour, repli sur l'estimation (calibration active) avec le préfixe "≈" sinon (brief
// §Règles, "rando sans horodatage"). Un seul endroit pour ce repli, réutilisé par la ligne de
// liste, le total du détail et chaque jour du détail.
//
// RIC-209 (brief Partie C, lot 9) : walkingSharePercent suit le même repli -- `null` d'office pour
// une rando estimée (pas de part de marche sans horodatage, brief §Règles), sinon celui de `real`
// (déjà `null` si ce jour n'a pas encore `pausedSeconds`, voir RealDuration.walkingSharePercent).
private fun resolvedDuration(real: RealDurationCalculator.RealDuration?, estimatedMinutes: Int): DurationDisplay =
    real?.let { DurationDisplay.Resolved(it.elapsedSeconds, isEstimated = false, walkingSharePercent = it.walkingSharePercent) }
        ?: DurationDisplay.Resolved(estimatedMinutes * 60L, isEstimated = true)

// RIC-209 : stats (distance/D+/D-, inchangées) et durée agrégée (brief Partie B) d'un ensemble de
// randos, produites ensemble pour que le total de l'écran et la somme de ses sections tombent
// juste l'un par rapport à l'autre (même raison d'être que l'ancien TrackStats seul, RIC-65).
private data class AggregatedStats(val stats: TrackStats, val duration: RealDurationCalculator.AggregatedDuration)

private data class YearGroup(
    val year: Int,
    val entries: List<LoggedTrackEntity>,
    val total: AggregatedStats,
)

// Distance/D+/D- sont recalculés depuis la somme des jours sous la calibration ACTUELLE plutôt que
// sommés depuis l'estimation stockée de chaque entrée : celle-ci est figée à la calibration active
// au moment de l'import de chaque rando, sommer des entrées reviendrait à mélanger des calibrations
// (BIV-16 feedback : la Planification avait le même défaut de fraîcheur, corrigé pareil ; voir
// TrackStatsCalculator.recomputeDuration).
//
// RIC-209 (brief Partie B) : la DURÉE affichée, elle, ne vient plus de ce recalcul (qui reste posé
// ci-dessous mais dont estimatedDurationMinutes n'est plus lu que comme repli individuel, rando par
// rando) : brief §Règles, "un total additionne les durées réelles des randos horodatées et les
// estimations des autres", jamais une estimation recalculée sur la distance/D+ CUMULÉS du groupe
// (un nombre différent). Voir RealDurationCalculator.aggregate : réelle si dayInfoByTrackId en
// connaît une pour cette rando, estimation individuelle (même calibration) sinon.
//
// Partagé entre les en-têtes d'année et la carte Bilan (RIC-65) : le total de l'écran et la somme
// de ses sections doivent tomber juste l'un par rapport à l'autre, ce que deux calculs séparés ne
// garantiraient plus dès qu'un seul des deux évoluerait.
private fun aggregateStats(
    tracks: List<LoggedTrackEntity>,
    activeCalibration: SpeedCalibration,
    dayInfoByTrackId: Map<String, JournalDayInfo>,
): AggregatedStats {
    val stats = TrackStatsCalculator.recomputeDuration(
        TrackStats(
            distanceMeters = tracks.sumOf { it.distanceMeters },
            elevationGainMeters = tracks.sumOf { it.elevationGainMeters },
            elevationLossMeters = tracks.sumOf { it.elevationLossMeters },
            estimatedDurationMinutes = 0,
            // RIC-231 : les totaux stockés d'une rando sans altitude valent 0 (un jour sans altitude
            // n'ajoute rien, voir LoggedTrackDayEntity.elevationAvailable) : la somme reste juste pour
            // celles qui en ont. « Indisponible » seulement quand aucune des randos comptées n'a
            // d'altitude : un 0 m cumulé serait alors un faux.
            elevationAvailable = tracks.isEmpty() || tracks.any { dayInfoByTrackId[it.id]?.elevationAvailable != false },
        ),
        activeCalibration,
    )
    val duration = RealDurationCalculator.aggregate(
        tracks.map { entry ->
            val real = dayInfoByTrackId[entry.id]?.realDuration
            val estimatedSeconds = TrackStatsCalculator.recomputeDuration(entry.toTrackStats(), activeCalibration)
                .estimatedDurationMinutes * 60L
            real to estimatedSeconds
        },
    )
    return AggregatedStats(stats, duration)
}

// RIC-234 : la liste du Journal telle qu'on l'affiche. [groups] porte, par année, le total aux
// chiffres répartis ; [rowFigures] les chiffres répartis de chaque rando, par identifiant.
private data class JournalListDisplay(
    val groups: List<YearGroup>,
    val rowFigures: Map<String, DisplayFigures>,
)

// RIC-234 : voir apportionJournalFigures. [capsule] null : années non ajustées (filtre actif).
private fun displayJournalList(groups: List<YearGroup>, capsule: DisplayFigures?): JournalListDisplay {
    val shown = apportionJournalFigures(
        capsule = capsule,
        years = groups.map { group ->
            JournalYearFigures(
                total = group.total.stats.toDisplayFigures(),
                rows = group.entries.map { it.toTrackStats().toDisplayFigures() },
            )
        },
    )
    val rowFigures = mutableMapOf<String, DisplayFigures>()
    val displayGroups = groups.mapIndexed { i, group ->
        group.entries.forEachIndexed { j, entry -> rowFigures[entry.id] = shown[i].rows[j] }
        val total = shown[i].total
        group.copy(
            total = group.total.copy(
                stats = group.total.stats.copy(
                    distanceMeters = total.distanceMeters,
                    elevationGainMeters = total.elevationGainMeters,
                    elevationLossMeters = total.elevationLossMeters,
                ),
            ),
        )
    }
    return JournalListDisplay(displayGroups, rowFigures)
}

private fun groupByYear(
    tracks: List<LoggedTrackEntity>,
    activeCalibration: SpeedCalibration,
    dayInfoByTrackId: Map<String, JournalDayInfo>,
): List<YearGroup> {
    val zone = ZoneId.systemDefault()
    return tracks
        .groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).year }
        .toSortedMap(compareByDescending { it })
        .map { (year, entries) ->
            YearGroup(
                year = year,
                entries = entries,
                total = aggregateStats(entries, activeCalibration, dayInfoByTrackId),
            )
        }
}

// Muted, like Planification's own "Total" row once a trace has several segments (StatsRows with
// muted = true there too): color is reserved for a single hike's own stats, not a roll-up of
// several, so the two read as visually distinct levels rather than blurring together.
@Composable
private fun YearHeader(
    group: YearGroup,
    expanded: Boolean,
    selectionModeActive: Boolean,
    selectionState: ToggleableState,
    onToggle: () -> Unit,
    onToggleSelection: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(top = 20.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // A dedicated checkbox rather than making the whole header row selectable (unlike
            // individual entries below): the header already owns the expand/collapse tap zone.
            // Tri-state: some-but-not-all of the year's entries selected shows as indeterminate,
            // rather than snapping to either extreme.
            if (selectionModeActive) {
                TriStateCheckbox(
                    state = selectionState,
                    onClick = onToggleSelection,
                    modifier = Modifier.size(24.dp),
                )
            }
            Icon(
                if (expanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                // RIC-192 : seul le compte de randos est groupé. L'année reste un entier brut,
                // « 2 026 » n'aurait aucun sens.
                text = pluralStringResource(
                    R.plurals.journal_list_year_header_count,
                    group.entries.size,
                    group.year,
                    formatGroupedInt(group.entries.size),
                ),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Column(modifier = Modifier.padding(start = 24.dp, top = 2.dp)) {
            StatsRows(group.total.stats, muted = true, duration = group.total.duration.toDurationDisplay())
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun JournalTrackRow(
    entry: LoggedTrackEntity,
    // RIC-234 : distance, D+ et D- répartis au plus grand reste, pour que les lignes d'une année
    // somment à l'année affichée ; null (aperçu, test) : valeurs réelles.
    displayFigures: DisplayFigures?,
    dayInfo: JournalDayInfo?,
    // RIC-141 : voir le commentaire des deux pictos plus bas.
    hasPhotos: Boolean,
    activeCalibration: SpeedCalibration,
    selectionModeActive: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onToggleSelection: () -> Unit,
    onLongClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { if (selectionModeActive) onToggleSelection() else onClick() },
                onLongClick = onLongClick,
            )
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (selectionModeActive) {
            Checkbox(checked = selected, onCheckedChange = { onToggleSelection() }, modifier = Modifier.padding(top = 2.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = entry.name, style = MaterialTheme.typography.titleSmall)
            // Une sortie de plusieurs jours affiche ses dates réelles plutôt que son seul jour de
            // départ, sans quoi rien ne la distingue d'une sortie d'un jour dans cette liste.
            // Retombe sur la date de départ seule quand les dates des jours sont inconnues : GPX
            // sans horodatage, ou trace pas encore rattrapée après la migration 8 vers 9.
            //
            // Le nombre de nuits et son badge reprennent trait pour trait la ligne de la liste de
            // Planification (BankedTrackRow), pour que la même information se lise pareil des deux
            // côtés, même si ici elle se déduit du nombre de jours.
            val bivouacCount = dayInfo?.bivouacCount ?: 0
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = (
                        TrekDatesFormatter.format(LocalContext.current, dayInfo?.dates.orEmpty(), appLocale())
                            ?: formatStartedAt(entry.startedAt, appLocale())
                        ) +
                        if (bivouacCount > 0) " · $bivouacCount" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (bivouacCount > 0) {
                    Image(
                        painter = painterResource(R.drawable.ic_bivouac_badge),
                        contentDescription = pluralStringResource(
                            R.plurals.journal_list_bivouac_nights_description,
                            bivouacCount,
                        ),
                        modifier = Modifier.size(14.dp),
                    )
                }
                // RIC-141 : ce que la ligne ne disait pas, et qu'il fallait ouvrir chaque sortie
                // pour savoir : elle porte une note, elle porte des photos. Posés sur la ligne de
                // date plutôt qu'après le titre : c'est déjà la ligne des à-côtés (dates, nuits de
                // bivouac), et un titre long y aurait repoussé les pictos hors de l'écran.
                //
                // Muets par construction : même taille que le badge bivouac voisin, teinte
                // onSurfaceVariant comme le texte de cette ligne. Ils signalent une présence, ils
                // ne comptent rien : ni le nombre de photos, ni la longueur de la note.
                //
                // RIC-141 (retouche) : le bloc date/bivouacs précède toujours ces pictos et n'est
                // jamais vide, donc chacun des deux, quand il est affiché, porte SON PROPRE
                // séparateur juste avant lui, sans se soucier de la présence de l'autre. Avant, le
                // séparateur ne s'affichait qu'entre les deux pictos : une sortie sans note mais
                // avec photos passait directement du bloc bivouacs au picto photos, sans "·".
                if (entry.note.isNotBlank()) {
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.Notes,
                        contentDescription = stringResource(R.string.journal_list_note_icon_description),
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (hasPhotos) {
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = stringResource(R.string.journal_list_photos_icon_description),
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            // RIC-209 (brief Partie B) : durée réelle si dayInfo en connaît une pour cette rando,
            // repli sur l'estimation avec préfixe "≈" sinon.
            // RIC-231 : « D+ indisponible » si un jour au moins de la rando n'a pas d'altitude.
            val rowStats = TrackStatsCalculator.recomputeDuration(entry.toTrackStats(), activeCalibration)
                .copy(elevationAvailable = dayInfo?.elevationAvailable != false)
                .let { stats ->
                    if (displayFigures == null) {
                        stats
                    } else {
                        stats.copy(
                            distanceMeters = displayFigures.distanceMeters,
                            elevationGainMeters = displayFigures.elevationGainMeters,
                            elevationLossMeters = displayFigures.elevationLossMeters,
                        )
                    }
                }
            StatsRows(rowStats, duration = resolvedDuration(dayInfo?.realDuration, rowStats.estimatedDurationMinutes))
        }
    }
}

// BIV-48: rotates per *selection* (first picked = first color), not hashed like tag colors:
// a trace has no fixed identity color here, it just gets "the next one" among whatever else is
// shown alongside it this time. Deliberately a separate palette from tags (see tagColor below):
// tag colors must stay stable across views, these don't need to and shouldn't imply one.
private val MultiTracePalette = listOf(
    Color(0xFF4A7FBF), Color(0xFFC2588E), Color(0xFF5A8F3C), Color(0xFFB8860B),
    Color(0xFF8A6A4B), Color(0xFF00838F), Color(0xFF7E57C2), Color(0xFFD84315),
)

// Matches marker_tail_neutral (colors.xml): same "no per-item meaning" neutral used once there
// are too many traces for a legend to stay readable.
private val MultiTraceNeutralColor = Color(0xFF616161)

private fun assignTrackColors(entries: List<Pair<LoggedTrackEntity, HikeTrack>>): List<ColoredTrack> =
    if (entries.size <= MultiTracePalette.size) {
        entries.mapIndexed { i, (entry, track) -> ColoredTrack(entry.id, track, MultiTracePalette[i]) }
    } else {
        entries.map { (entry, track) -> ColoredTrack(entry.id, track, MultiTraceNeutralColor) }
    }

@Composable
private fun JournalMultiTrackContent(
    entries: List<Pair<LoggedTrackEntity, HikeTrack>>,
    coloredTracks: List<ColoredTrack>,
    highlightedTrackId: String?,
    onHighlightToggle: (String) -> Unit,
    onCloseClick: () -> Unit,
    onSheetTopMeasured: (Int) -> Unit,
) {
    val showLegend = entries.size <= MultiTracePalette.size
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = 40.dp)
            .onGloballyPositioned { onSheetTopMeasured(it.positionInRoot().y.toInt()) },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = pluralStringResource(
                    R.plurals.journal_list_multitrack_header_count,
                    entries.size,
                    formatGroupedInt(entries.size),
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            IconButton(onClick = onCloseClick) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close_description))
            }
        }
        if (showLegend) {
            Column(modifier = Modifier.padding(top = 8.dp)) {
                entries.forEachIndexed { i, (entry, _) ->
                    val color = coloredTracks[i].color
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onHighlightToggle(entry.id) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .background(color, RoundedCornerShape(50)),
                        )
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (highlightedTrackId == entry.id) color else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        } else {
            Text(
                text = stringResource(R.string.journal_list_multitrack_no_legend),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/**
 * La nuit passée entre deux jours d'une sortie du Journal, dans la ventilation par jour. Reprend
 * la ligne de bivouac de la Planification, badge et altitude compris, moins tout ce qui agit :
 * ni suppression ni météo, la trace est immuable et la nuit a déjà eu lieu.
 *
 * [arrival] est le dernier point du jour qui s'achève, [departure] le premier du lendemain. Leurs
 * heures encadrent la nuit ; la flèche suffit à les qualifier, sans libellé. Les deux ou aucune :
 * une heure d'arrivée orpheline se lirait mal et n'apprendrait pas grand-chose.
 */
@Composable
private fun ReadOnlyBivouacRow(arrival: TrackPoint?, departure: TrackPoint?, showElevation: Boolean = true) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_bivouac_badge),
            contentDescription = stringResource(R.string.journal_detail_bivouac_night_description),
            modifier = Modifier.size(24.dp),
        )
        val elevation = arrival?.elevationMeters
        if (elevation != null && showElevation) {
            InfoText(
                text = stringResource(R.string.format_elevation_meters, formatGroupedInt(elevation.roundToInt())),
                icon = Icons.Default.Terrain,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val arrivedAt = arrival?.time
        val leftAt = departure?.time
        if (arrivedAt != null && leftAt != null) {
            InfoText(
                text = stringResource(
                    R.string.format_bivouac_arrival_departure,
                    formatTimeOfDay(arrivedAt, appLocale()),
                    formatTimeOfDay(leftAt, appLocale()),
                ),
                icon = Icons.Default.Snooze,
                iconTint = DurationIconColor,
            )
        }
    }
}

// RIC-184 : cran cible pendant le mode placement (carte + profil altimétrique, qui suit le
// glissement, voir cursorIndex plus haut) : nommé pour repasser à SUMMARY sans avoir à le
// rechercher dans le corps de ThreeStopJournalDetail.
private val PhotoPlacementDrawerStop = DrawerStop.PROFILE

// internal rather than private: exercised directly by BivouacDatabaseMigrationTest's sibling,
// ThreeStopJournalDetailDirtyIndicatorTest (androidTest), to test the isDirty save-icon states
// without driving the whole Journal screen through a real ViewModel.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ThreeStopJournalDetail(
    entry: LoggedTrackEntity,
    track: HikeTrack,
    // RIC-41 : un élément par jour importé, dans l'ordre : la ventilation ne s'affiche qu'au-delà
    // d'un jour, même convention que les segments de Planification.
    daySegments: List<Segment> = emptyList(),
    // RIC-209 (brief Partie B) : mêmes jours que daySegments (même ordre/taille), pour la durée
    // réelle (elapsedSeconds/pausedSeconds) : voir LoggedTrackRepository.LoggedTrackDetail. Vide
    // par défaut comme daySegments (Planification n'appelle jamais ce composable).
    days: List<LoggedTrackDayEntity> = emptyList(),
    // Constat E : un point par jonction entre deux jours, en lecture seule : le profil les trace
    // comme la Planification, mais rien ici ne se déplace ni ne se supprime.
    bivouacPoints: List<BivouacPoint> = emptyList(),
    // RIC-226 : arrêts des nuits détectées à l'intérieur d'un jour, en index de [track] (voir
    // LoggedTrackRepository.LoggedTrackDetail.bivouacStopIndices) : coupures de la série et bornes
    // du tracé, comme les jonctions de jours. Leur marqueur de bivouac est posé sur la carte par
    // l'écran (RIC-227, journalMapBivouacs), pas ici.
    bivouacStopIndices: List<Int> = emptyList(),
    activeCalibration: SpeedCalibration = SpeedCalibration.DEFAULT,
    onCloseClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onDuplicateClick: () -> Unit = {},
    // RIC-227 : action de menu « Détecter les bivouacs ».
    onDetectBivouacsClick: () -> Unit = {},
    onSheetTopMeasured: (Int) -> Unit,
    cursorIndex: Int?,
    onCursorDragged: (Int) -> Unit,
    currentTags: List<String>,
    tagsByTrackId: Map<String, List<String>>,
    // RIC-149 : le troisième paramètre est appelé une fois tout écrit, photos comprises. C'est ce
    // qui permet à une sortie d'écran d'attendre la fin de l'enregistrement au lieu de partir
    // pendant, voir JournalViewModel.saveDetails et le dialogue de sortie plus bas.
    onSaveDetails: (Set<String>, String, () -> Unit) -> Unit,
    currentPhotos: List<LoggedTrackPhotoEntity> = emptyList(),
    // RIC-149 : un import ou un enregistrement de photos est en cours. Le dialogue bloquant de
    // JournalScreen est déjà par-dessus l'écran à cet instant, donc ni la croix ni le retour
    // arrière ne sont atteignables ; ce drapeau ferme quand même les deux, pour que la garantie
    // « on ne quitte pas pendant une opération photo » ne repose pas sur le seul fait qu'une
    // fenêtre est affichée par-dessus.
    photoOperationInFlight: Boolean = false,
    onAddPhotosClick: () -> Unit = {},
    onDeletePhotoClick: (LoggedTrackPhotoEntity) -> Unit = {},
    // RIC-143/144 : « Ajuster » dans le menu d'une vignette. L'éditeur lui-même est monté au niveau
    // de l'écran, comme la visionneuse : la vue détail ne fait que signaler la demande.
    onAdjustPhotoClick: (LoggedTrackPhotoEntity) -> Unit = {},
    // RIC-149 : les ajouts en transit et les suppressions en attente vivent dans le ViewModel (ce
    // sont des fichiers, pas un état de composition), mais ils font partie du même brouillon que les
    // tags et la note ci-dessus. Ces deux paramètres sont ce qui les y raccroche : le premier
    // alimente isDirty, le second est appelé sur les mêmes sorties que l'abandon d'un brouillon.
    photosDirty: Boolean = false,
    onDiscardPhotoEdits: () -> Unit = {},
    // RIC-152 : faux quand la fonctionnalité photos est débrayée dans les Réglages. Le bandeau
    // entier disparaît alors, plutôt que d'afficher un bloc vide avec un bouton d'ajout inerte.
    photosEnabled: Boolean = true,
    photoPermissionDenied: Boolean = false,
    onOpenAppSettingsClick: () -> Unit = {},
    // Index dans currentPhotos : le tap peut venir du bandeau ou de la galerie plate, les deux
    // ouvrent la même visionneuse hissée au niveau de l'écran (voir plus bas), pas ici.
    onPhotoClick: (Int) -> Unit = {},
    // RIC-161/166 : le mode édition est un état local à cette vue détail (isEditing plus bas), mais
    // la visionneuse et le mode placement sur la carte sont hissés au niveau de l'écran, comme
    // PhotoViewerDialog et PhotoAdjustDialog. Ce callback est ce qui leur fait suivre l'édition sans
    // dupliquer l'état : appelé partout où isEditing change ci-dessous.
    onEditingChanged: (Boolean) -> Unit = {},
    // RIC-183 : true pendant le mode placement (photoPlacementTarget non nul côté écran). Sert ici
    // à aligner le retour arrière (voir BackHandler plus bas) sur Annuler pendant le mode.
    // RIC-184 : pilote aussi le cran du tiroir (voir drawer plus bas, qui vit dans cette vue
    // détail et donc pas hissé).
    photoPlacementActive: Boolean = false,
    onPhotoPlacementCancel: () -> Unit = {},
    // RIC-146 lot 3 : le mode Analyse (brief §1/§4). analysisResult reste `null` pendant le calcul
    // (analysisLoading) et une fois qu'il a fini si la trace a moins de deux points exploitables ;
    // voir AnalysisHeadlineHeader pour le repli "trace sans horodatage" (JournalAnalysisContent.kt).
    analysisModeActive: Boolean = false,
    // RIC-146 lot 7 (brief Partie A) : le choix Carnet/Analyse est rendu ici (JournalViewModeSelector),
    // mais l'état lui-même reste hissé dans JournalScreen (persistance d'une rando à l'autre) : ce
    // callback est ce qui l'y ramène.
    onAnalysisModeChanged: (Boolean) -> Unit = {},
    analysisLoading: Boolean = false,
    analysisResult: com.bivouac.app.journal.JournalAnalysisResult? = null,
    analysisColoring: com.bivouac.app.ui.map.AnalysisColoring = com.bivouac.app.ui.map.AnalysisColoring.PACE,
    onAnalysisColoringChanged: (com.bivouac.app.ui.map.AnalysisColoring) -> Unit = {},
    // RIC-146 lot 4 (brief §5) : axe du profil (distance/durée), même mécanique que analysisColoring.
    analysisAxis: com.bivouac.app.ui.components.ElevationProfileAxis = com.bivouac.app.ui.components.ElevationProfileAxis.DISTANCE,
    onAnalysisAxisChanged: (com.bivouac.app.ui.components.ElevationProfileAxis) -> Unit = {},
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val zone = remember { ZoneId.systemDefault() }
        // Dates de chaque jour, tirées directement des points déjà chargés. Les jours sans
        // horodatage sont écartés plutôt qu'inventés, comme dans la liste. RIC-233 : la date du
        // premier ET celle du dernier point horodaté de chaque jour (TrekDayDates), pour qu'un jour
        // qui finit le lendemain porte ses deux dates.
        val trekDayDates = remember(daySegments, zone) {
            TrekDayDates.of(daySegments.map { it.points }, zone)
        }
        // RIC-231 : la trace a-t-elle une altitude exploitable ? Lu sur les stats de chaque jour, que
        // la vue détail vient de calculer sur les points chargés (TrackStats.elevationAvailable) :
        // un jour sans altitude suffit à rendre D+, profil et pente « indisponibles » pour toute la
        // rando, on n'affiche pas un partiel.
        val trackElevationAvailable = remember(daySegments) { daySegments.all { it.stats.elevationAvailable } }
        var isEditing by remember(entry.id) { mutableStateOf(false) }
        var draftTags by remember(entry.id) { mutableStateOf(currentTags.toSet()) }
        // TextFieldValue et non String : le suivi du curseur pendant la frappe (RIC-100) a
        // besoin de sa position, que seule cette forme porte.
        var draftNote by remember(entry.id) { mutableStateOf(TextFieldValue(entry.note)) }
        // Déclaré ici et non dans la section notes : le focus du champ pilote aussi le repli de
        // l'en-tête et du profil (RIC-100, décision 3.2), qui se joue bien plus haut dans l'arbre.
        var noteFocused by remember(entry.id) { mutableStateOf(false) }
        var newTagText by remember(entry.id) { mutableStateOf("") }
        var pendingExit by remember(entry.id) { mutableStateOf<(() -> Unit)?>(null) }
        val knownFreeTags = remember(tagsByTrackId) {
            tagsByTrackId.values.flatten()
                .filterNot { tag -> SystemTag.entries.any { it.value == tag } }
                .distinct()
        }
        // RIC-149 : les photos sont un terme de plus dans le même brouillon. Une édition qui n'a
        // touché que des photos allume donc l'icône de sauvegarde et déclenche l'avertissement de
        // sortie, exactement comme une note modifiée.
        val isDirty = draftTags != currentTags.toSet() || draftNote.text != entry.note || photosDirty

        fun beginEditing() {
            draftTags = currentTags.toSet()
            // Curseur en fin de texte : reprendre une note, c'est presque toujours la compléter.
            draftNote = TextFieldValue(entry.note, TextRange(entry.note.length))
            // Le champ renaît sans focus ; l'état hissé repart de même, sans quoi un focus jamais
            // relâché à la sortie précédente replierait l'en-tête avant le premier tap.
            noteFocused = false
            isEditing = true
            onEditingChanged(true)
        }

        // RIC-149 : l'abandon des photos est appelé explicitement sur chaque sortie qui n'enregistre
        // pas, et non sur un effet observant isEditing comme le faisait le repositionnement. Un
        // effet se déclencherait aussi sur la sortie par la disquette, en concurrence avec
        // l'enregistrement qu'elle vient de lancer : course perdue d'avance sur des fichiers.
        fun abandonEditing() {
            isEditing = false
            onEditingChanged(false)
            onDiscardPhotoEdits()
        }

        // Toutes les sorties de l'écran détail passent par ici : la croix, le retour arrière, et
        // le dialogue « modifications non enregistrées » qu'elles ouvrent le cas échéant.
        fun requestExit(exit: () -> Unit) {
            // RIC-149 : une opération photo en vol interdit la sortie, y compris la sortie
            // « propre » qui abandonnerait le brouillon : abandonEditing efface les fichiers de
            // transit, et les effacer pendant qu'on est en train de les écrire est exactement la
            // perte de photos que ce lot ferme. Rien n'est proposé à la place (pas de dialogue,
            // pas de message) : l'attente dure quelques secondes et le dialogue bloquant la
            // raconte déjà.
            if (photoOperationInFlight) return
            if (isEditing && isDirty) pendingExit = exit else {
                abandonEditing()
                exit()
            }
        }

        // [onFinished] n'est appelé qu'une fois l'enregistrement réellement terminé, jamais au
        // retour de cet appel : la disquette n'en a pas l'usage (elle reste sur l'écran), le
        // dialogue de sortie y met sa fermeture. Le cas « rien à enregistrer » l'appelle tout de
        // suite, sinon une sortie propre resterait à quai faute d'écriture à attendre.
        fun saveAndStopEditing(onFinished: () -> Unit = {}) {
            isEditing = false
            onEditingChanged(false)
            if (isDirty) onSaveDetails(draftTags, draftNote.text, onFinished) else onFinished()
        }

        fun toggleSystemDraftTag(systemTag: SystemTag) {
            // Les deux tags système restants s'excluent mutuellement : activer l'un retire l'autre.
            val exclusiveWith = when (systemTag) {
                SystemTag.SOLO -> SystemTag.GROUPE
                SystemTag.GROUPE -> SystemTag.SOLO
            }
            val activating = systemTag.value !in draftTags
            draftTags = if (activating) {
                (draftTags - exclusiveWith.value) + systemTag.value
            } else {
                draftTags - systemTag.value
            }
        }

        // RIC-183 : pendant le mode placement, le retour arrière se comporte comme le bouton
        // Annuler du bandeau et non comme la sortie de l'écran : sans cette branche, un appui
        // pendant le mode fermait tout le détail (voire toute la trace) au lieu de simplement
        // défaire le glissement en cours.
        BackHandler { if (photoPlacementActive) onPhotoPlacementCancel() else requestExit(onCloseClick) }
        val fullHeightPx = with(density) { maxHeight.toPx() }
        var measuredSummaryHeightPx by remember(entry.id) { mutableIntStateOf(0) }
        val fallbackSummaryHeightPx = with(density) { 150.dp.toPx() }
        val navigationBarHeightPx = WindowInsets.navigationBars.getBottom(density).toFloat()
        val summaryHeightPx = (if (measuredSummaryHeightPx > 0) {
            measuredSummaryHeightPx.toFloat() + navigationBarHeightPx + with(density) { 8.dp.toPx() }
        } else {
            fallbackSummaryHeightPx + navigationBarHeightPx
        }).coerceAtMost(fullHeightPx * 0.46f)
        // RIC-146 lot 7 (conception 2 section 5.1, brief Partie C) : trois hauteurs en mode Analyse
        // - basse (titre, choix, chiffre de tête = summaryHeightPx ci-dessus, mesurée comme en
        //   Carnet), moyenne (LA MOITIÉ DE L'ÉCRAN, fixe, remplace le calcul mesuré du lot 5 : tout
        //   le contenu de la coloration au profil défile désormais dans le cran Détails, il n'y a
        //   plus de bloc "profil" à taille variable au-dessus), haute (celle du cran Détails,
        //   inchangée). En Carnet, le cran Profil garde sa formule d'origine (lot 5, brief "les
        //   hauteurs ne changent pas en mode normal").
        val profileHeightPx = if (analysisModeActive) {
            (fullHeightPx * 0.5f).coerceIn(summaryHeightPx, fullHeightPx * 0.92f)
        } else {
            maxOf(
                summaryHeightPx + with(density) { 102.dp.toPx() },
                fullHeightPx * 0.39f,
            )
                .coerceIn(summaryHeightPx, fullHeightPx * 0.67f)
        }
        val detailHeightPx = fullHeightPx
        val anchors = remember(fullHeightPx, summaryHeightPx, profileHeightPx, detailHeightPx) {
            mapOf(
                DrawerStop.DETAIL to fullHeightPx - detailHeightPx,
                DrawerStop.PROFILE to fullHeightPx - profileHeightPx,
                DrawerStop.SUMMARY to fullHeightPx - summaryHeightPx,
            )
        }
        val drawer = rememberThreeStopDrawerState(anchors, entry.id)
        // RIC-146 lot 5 (brief Partie A.6, anomalie signalée par le lot 4 non reproduite alors) :
        // detailScrollState (ThreeStopDrawerState, partagé entre Journal et Planification) n'est
        // recréé qu'au changement de trace (remember(trackKey) dans rememberThreeStopDrawerState),
        // jamais à l'entrée ou à la sortie du mode Analyse : le contenu du cran Détails change
        // pourtant complètement (liste des jours/tags/notes/photos <-> quatre sections d'Analyse,
        // bien plus courtes). Sans remise à zéro, un cran Détails scrollé avant de changer de mode
        // restait au même offset sur le nouveau contenu : sur les sections d'Analyse, ça ne
        // laissait qu'une ligne du tableau d'allure visible, le titre de section étant scrollé
        // au-dessus de l'écran (symptôme du lot 4 : "une seule ligne, sans titre" plutôt qu'un
        // écran vide, cohérent avec un scroll trop bas sur un contenu devenu plus court).
        LaunchedEffect(analysisModeActive) { drawer.detailScrollState.scrollTo(0) }
        // RIC-184 : le tiroir descend sur PhotoPlacementDrawerStop à l'entrée du mode placement
        // (carte visible pour le glissement), et revient au cran qu'il avait avant une fois le
        // mode quitté par Terminé ou Annuler. remember (pas rememberSaveable) suffit : la rotation
        // ne recrée pas l'Activity (voir viewedPhotoIndex plus haut, même contrainte manifeste),
        // seul le tiroir change ici, pas le process.
        //
        // « L'édition continue » (isEditing) est ce qui distingue Terminé/Annuler de la disquette
        // et de l'abandon : ces deux derniers coupent isEditing AVANT de fermer le mode placement
        // (voir saveAndStopEditing, abandonEditing), et ne doivent RIEN au tiroir ni à la
        // visionneuse, contrairement à Terminé/Annuler (spec RIC-184 §3).
        var placementReturnStop by remember(entry.id) { mutableStateOf<DrawerStop?>(null) }
        LaunchedEffect(photoPlacementActive) {
            if (photoPlacementActive) {
                if (placementReturnStop == null) placementReturnStop = drawer.stop
                drawer.animateTo(PhotoPlacementDrawerStop)
            } else if (isEditing) {
                placementReturnStop?.let { drawer.animateTo(it) }
                placementReturnStop = null
            } else {
                placementReturnStop = null
            }
        }
        val statusBarHeightPx = WindowInsets.statusBars.getTop(density).toFloat()
        // RIC-100, décision 3.2 : clavier ouvert, la fenêtre de saisie des notes se réduit à
        // trois lignes environ. L'en-tête et le profil occupent le haut du tiroir sans rien
        // apporter à la frappe : ils se replient pendant qu'on tape une note, et rendent leur
        // hauteur à la saisie. Chaque terme borne le repli à ce seul moment :
        // - noteFocused et non isEditing : l'édition des tags garde tout son contexte, elle
        //   n'a pas ce problème de place ;
        // - clavier visible : le refermer au retour arrière laisse le focus au champ, et sans
        //   clavier le repli ne rend aucune place, il ne ferait que cacher l'en-tête sans
        //   porte de sortie évidente ;
        // - cran Détails, le seul où l'on tape : la poignée et la rangée de crans restent
        //   actives pendant la frappe, et un cran Profil doit montrer sa courbe, une
        //   Synthèse son titre ;
        // - isEditing : quitter l'édition défait toujours le repli, même si le champ
        //   disparaît sans avoir signalé la perte de son focus.
        val imeVisible = WindowInsets.ime.getBottom(density) > 0
        val noteTakesAllSpace =
            isEditing && noteFocused && imeVisible && drawer.stop == DrawerStop.DETAIL

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(density) { detailHeightPx.toDp() })
                .offset { IntOffset(0, drawer.offset.value.roundToInt()) }
                .onGloballyPositioned { onSheetTopMeasured(it.positionInRoot().y.toInt()) },
            shape = if (drawer.offset.value <= 1f) {
                RectangleShape
            } else {
                RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            },
            tonalElevation = 3.dp,
            shadowElevation = 10.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Spacer(
                    modifier = Modifier.height(
                        with(density) { drawer.statusBarOverlapPx(statusBarHeightPx).toDp() },
                    ),
                )
                Column(
                    modifier = drawer.dragModifier
                        .padding(
                            start = 20.dp,
                            end = 20.dp,
                            // RIC-146 lot 5 (brief Partie A.5) : ce padding se retrouve une seconde
                            // fois dans summaryHeightPx plus haut (measuredSummaryHeightPx + navBar +
                            // 8dp), qui mesure pourtant CE Column, padding bas compris : la vraie
                            // marge sous la Synthèse valait donc le double de navigationBarHeightPx.
                            // Invisible en mode normal (elle finit sous le pli, au bord du cran
                            // Synthèse), elle devenait un vide d'une centaine de pixels bien visible
                            // en mode Analyse une fois le tiroir tiré au cran Profil : le sélecteur
                            // de coloration semblait détaché de la ligne des crans (défaut
                            // cap02/cap09, brief Partie A.5). Correction ciblée au mode Analyse
                            // seulement (brief "en mode normal et en Planification, les hauteurs ne
                            // changent pas") : l'espacement habituel du tiroir (8.dp, comme
                            // Arrangement.spacedBy(8.dp) plus bas) suffit, le dégagement sous la
                            // barre de navigation restant assuré une fois par l'ajout externe déjà
                            // présent dans summaryHeightPx.
                            bottom = if (analysisModeActive) {
                                8.dp
                            } else {
                                with(density) { navigationBarHeightPx.toDp() } + 8.dp
                            },
                        )
                        .onGloballyPositioned { measuredSummaryHeightPx = it.size.height },
                ) {
                    ThreeStopDrawerHandle(drawer, Modifier.align(Alignment.CenterHorizontally))
                    // La rangée entière se replie, actions comprises : renommer, dupliquer ou
                    // fermer ne se font pas en pleine frappe, et le retour arrière couvre la
                    // sortie. Ne replier que les textes laisserait la hauteur des boutons.
                    AnimatedVisibility(visible = !noteTakesAllSpace) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                // RIC-146 lot 7 (brief Partie B) : l'étiquette "Analyse" à côté du
                                // titre disparaît avec cette conception (le choix Carnet/Analyse,
                                // juste en dessous, dit déjà le mode) : plus de défaut de largeur à
                                // 360 points à gérer ici (l'ancien titre d'exemple mentionné dans le
                                // commentaire retiré ne s'applique plus).
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                // Même plage de dates que dans la liste : une sortie ouverte ne
                                // doit pas en dire moins qu'une sortie survolée. Les dates
                                // viennent ici des points déjà chargés, pas des colonnes
                                // dénormalisées, la trace étant de toute façon parsée pour être
                                // affichée. RIC-233 : même règle des deux côtés (TrekDayDates, date
                                // du premier et du dernier point de chaque jour) ; la liste dérive
                                // la fin de startedAtMillis + elapsedSeconds, voir le cas limite
                                // documenté sur TrekDayDates.ofStartAndElapsed.
                                Text(
                                    text = TrekDatesFormatter.format(LocalContext.current, trekDayDates, appLocale())
                                        ?: formatStartedAt(entry.startedAt, appLocale()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            JournalDetailMenu(
                                onRenameClick = onRenameClick,
                                onDuplicateClick = onDuplicateClick,
                                onDetectBivouacsClick = onDetectBivouacsClick,
                                showDetectBivouacs = detectBivouacsMenuEntryVisible(isEditing, photoPlacementActive, photoOperationInFlight),
                                onDeleteClick = onDeleteClick,
                            )
                            IconButton(onClick = { requestExit(onCloseClick) }) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(R.string.common_close_description),
                                )
                            }
                        }
                    }
                    // RIC-231 : bandeau permanent d'une trace sans altitude, sous le titre, dans les deux
                    // modes (Carnet et Analyse). Replié avec la rangée du titre quand la note prend
                    // toute la place.
                    AnimatedVisibility(visible = !noteTakesAllSpace && !trackElevationAvailable) {
                        ElevationMissingBanner(modifier = Modifier.padding(top = 4.dp))
                    }
                    // RIC-146 lot 7 (conception 2 section 5.1, brief Partie A/B) : choix Carnet |
                    // Analyse, à la même place dans les deux modes, sous le titre et la date. Masqué
                    // en édition et pendant le mode placement photo, comme le reste de cette rangée
                    // (les deux modes n'ont pas de sens ensemble).
                    AnimatedVisibility(visible = !noteTakesAllSpace && !isEditing && !photoPlacementActive) {
                        JournalViewModeSelector(
                            analysisActive = analysisModeActive,
                            onModeChanged = onAnalysisModeChanged,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    if (analysisModeActive) {
                        // RIC-146 lot 7 (brief Partie D.1) : durée réelle, part de marche et écart à
                        // l'estimation, quel que soit le cran (même mécanique que le reste de cet
                        // en-tête : toujours dans l'arbre, seule la hauteur du tiroir décide de ce
                        // qui reste visible).
                        AnalysisHeadlineHeader(
                            result = analysisResult,
                            loading = analysisLoading,
                            modifier = Modifier.padding(top = 8.dp),
                            elevationAvailable = trackElevationAvailable,
                            hasTimedPoint = remember(track) { track.points.any { it.time != null } },
                        )
                    } else {
                        // Sur une sortie de plusieurs jours, la ligne agrégée devient un « Total »
                        // en retrait : c'est la ventilation par jour, au cran Détails, qui porte
                        // l'information utile, même hiérarchie visuelle qu'en Planification.
                        if (daySegments.size > 1) {
                            Text(
                                text = stringResource(R.string.journal_detail_total_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // RIC-209 (brief Partie B) : durée réelle (somme des jours horodatés) si
                        // disponible, repli sur l'estimation avec préfixe "≈" sinon (brief §Règles,
                        // "rando sans horodatage").
                        val totalStats = TrackStatsCalculator.recomputeDuration(entry.toTrackStats(), activeCalibration)
                            .copy(elevationAvailable = trackElevationAvailable)
                        val totalReal = remember(days) { RealDurationCalculator.forDays(days) }
                        StatsRows(
                            totalStats,
                            muted = daySegments.size > 1,
                            duration = resolvedDuration(totalReal, totalStats.estimatedDurationMinutes),
                        )
                    }
                    // RIC-146 lot 7 (brief Partie C) : "pas de signets" en mode Analyse, un seul
                    // contenu qui défile (voir plus bas) ; la rangée Synthèse/Profil/Détails reste
                    // propre au Carnet et à la Planification.
                    if (!analysisModeActive) ThreeStopDrawerStopRow(drawer)
                }

                // RIC-146 lot 7 (brief Partie C/D) : hoistés ici (au lieu de l'ancien bloc "Profil"
                // fixe) car le profil coloré et la ligne de lecture font maintenant partie du
                // contenu qui défile, au même titre que "Forme du jour" et "Chiffres" (voir la
                // Column défilante plus bas). seriesBreaks reste utile aux deux modes (le Carnet
                // garde son ElevationProfile non colorée juste en dessous).
                val seriesBreaks = remember(bivouacPoints, bivouacStopIndices) {
                    DayJunctions.journalSeriesBreaks(bivouacPoints.map { it.trackPointIndex }, track.points, bivouacStopIndices)
                }
                // RIC-146 lot 4 (brief §4/§6) : coloration du profil et pauses, dérivées du même
                // résultat d'Analyse que la carte (com.bivouac.app.ui.map.HikeMapView,
                // classOf/colorGroups) mais résolues ici en Color plutôt qu'en argb osmdroid.
                val analysisProfileData = remember(analysisResult, analysisColoring) {
                    analysisResult?.let { result ->
                        val dayPointCounts = daySegments.map { it.points.size }
                        val dayOffsets = com.bivouac.app.data.gpx.TrackAnalysisMapMapping.dayOffsets(dayPointCounts)
                        val classOf: (com.bivouac.app.data.gpx.AnalyzedSegment) -> Int? = when (analysisColoring) {
                            com.bivouac.app.ui.map.AnalysisColoring.PACE -> { s -> s.paceClass }
                            com.bivouac.app.ui.map.AnalysisColoring.SLOPE -> { s -> s.slopeClass }
                            com.bivouac.app.ui.map.AnalysisColoring.SPEED -> { s -> s.speedClass }
                        }
                        val colorRanges = result.analysis.days.flatMapIndexed { dayIndex, day ->
                            com.bivouac.app.data.gpx.TrackAnalysisMapMapping.colorGroups(day.segments, dayOffsets, dayIndex, classOf)
                                .map { group ->
                                    com.bivouac.app.ui.components.ProfileColorRange(
                                        startIndex = group.startScreenIndex,
                                        endIndex = group.endScreenIndex,
                                        color = com.bivouac.app.ui.map.AnalysisColors.colorFor(analysisColoring, group.colorClass),
                                    )
                                }
                        }
                        val pauses = result.analysis.days.flatMapIndexed { dayIndex, day ->
                            day.pauses.map { pause ->
                                com.bivouac.app.ui.components.ProfilePause(
                                    startIndex = com.bivouac.app.data.gpx.TrackAnalysisMapMapping.toScreenIndex(
                                        dayOffsets, dayIndex, pause.startIndex,
                                    ),
                                    endIndex = com.bivouac.app.data.gpx.TrackAnalysisMapMapping.toScreenIndex(
                                        dayOffsets, dayIndex, pause.endIndex,
                                    ),
                                    seconds = pause.seconds,
                                )
                            }
                        }
                        colorRanges to pauses
                    }
                }
                // RIC-146 lot 7 : en Carnet (et en Planification, qui n'appelle jamais ce composable
                // en mode Analyse), le profil reste un bloc fixe au-dessus du cran Détails, comme
                // avant ce lot. En Analyse, il n'existe plus ici : il fait partie du contenu qui
                // défile, voir plus bas.
                if (!analysisModeActive) {
                    AnimatedVisibility(visible = !noteTakesAllSpace) {
                        ElevationProfile(
                            points = track.points,
                            bivouacPoints = bivouacPoints,
                            dayBoundaryIndices = bivouacPoints.map { it.trackPointIndex } + bivouacStopIndices,
                            // RIC-114 : le lissage ne traverse plus les jonctions de jours, et le
                            // pas de jonction n'est plus compté : la série affichée est la
                            // concaténation des séries par jour, celles qui ont produit les
                            // chiffres stockés.
                            seriesBreaks = seriesBreaks,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            cursorIndex = cursorIndex,
                            onCursorDragged = onCursorDragged,
                            // RIC-23 (lot Q) : un toucher sur la courbe pose le curseur, comme en Planification.
                            cursorOnTap = true,
                            elevationAvailable = trackElevationAvailable,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .nestedScroll(drawer.nestedScrollConnection)
                        // Avant verticalScroll, et l'ordre est décisif : placé ici, l'inset rogne
                        // la zone de défilement elle-même, qui s'arrête au-dessus du clavier.
                        // Placé après, il s'appliquerait au contenu qui défile, la zone garderait
                        // toute la hauteur du tiroir, clavier compris, et Compose jugerait le
                        // curseur déjà visible sans jamais défiler.
                        //
                        // Le tiroir a une hauteur fixe et l'app est en edge-to-edge : la fenêtre
                        // ne se redimensionne pas à l'ouverture du clavier, personne d'autre ne
                        // fera ce travail.
                        //
                        // union et non deux paddings enchaînés : les insets se cumuleraient, alors
                        // que l'inset du clavier englobe déjà la barre de navigation.
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                        .verticalScroll(drawer.detailScrollState)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // RIC-146 lot 7 (conception 2 section 5.2, brief Partie C/D) : en mode Analyse,
                    // ce même Column défilant porte DÉSORMAIS tout le contenu de haut en bas
                    // (coloration, légende/axe, profil, ligne de lecture, "Forme du jour",
                    // "Chiffres", "Meilleurs passages", "Records") : plus de séparation entre un bloc
                    // "Profil" fixe et un cran "Détails" distinct (défaut du lot 3/4, signalé alors :
                    // écran trop dense, corrigé ici en aérant tout dans un seul défilement, brief
                    // "un seul contenu qui défile"). Le contenu normal (jours, tags, notes, photos)
                    // est masqué, pas seulement repoussé sous lui : entrer en édition quitte de toute
                    // façon le mode Analyse (voir plus haut), donc rien de ce bloc normal n'est
                    // jamais éditable pendant que l'Analyse est visible.
                    // RIC-239 : sans heures ni altitude, l'en-tête (AnalysisHeadlineHeader) dit tout et
                    // rien ne se compose dessous (ni sélecteur, ni phrase de pente, ni section). Même
                    // entrée que l'en-tête (au moins un point horodaté) et non `totals != null` : une
                    // trace horodatée sans altitude n'a pas de totaux mais garde son contenu (RIC-231).
                    val trackHasTimedPoint = remember(track) { track.points.any { it.time != null } }
                    if (analysisModeActive && analysisResult != null &&
                        analysisBodyAvailable(hasTimestamps = trackHasTimedPoint, elevationAvailable = trackElevationAvailable)
                    ) {
                        val hasTimestamps = analysisResult.analysis.totals != null
                        // Brief §4.2 : choix de la coloration, sur toute la largeur.
                        AnalysisColoringSelector(
                            coloring = analysisColoring,
                            onColoringChanged = onAnalysisColoringChanged,
                            hasTimestamps = hasTimestamps,
                        )
                        // RIC-231 : sans altitude, la pente n'existe pas. L'onglet Pente (la seule coloration
                        // proposée sur une trace sans horodatage) le dit à la place de la légende, du
                        // profil et de la ligne de lecture, au lieu de les laisser vides.
                        if (!trackElevationAvailable && analysisColoring == com.bivouac.app.ui.map.AnalysisColoring.SLOPE) {
                            Text(
                                text = stringResource(R.string.analysis_slope_unavailable),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            // Brief §4.3 : légende compacte à gauche, choix de l'axe à droite.
                            AnalysisLegendAxisRow(
                                coloring = analysisColoring,
                                hasTimestamps = hasTimestamps,
                                axis = analysisAxis,
                                onAxisChanged = onAnalysisAxisChanged,
                            )
                            // Brief §4.4 : le profil coloré, puis la ligne de lecture.
                            ElevationProfile(
                                points = track.points,
                                bivouacPoints = bivouacPoints,
                                dayBoundaryIndices = bivouacPoints.map { it.trackPointIndex } + bivouacStopIndices,
                                seriesBreaks = seriesBreaks,
                                cursorIndex = cursorIndex,
                                onCursorDragged = onCursorDragged,
                                cursorOnTap = true,
                                axis = analysisAxis,
                                colorRanges = analysisProfileData?.first.orEmpty(),
                                pauses = analysisProfileData?.second.orEmpty(),
                                elevationAvailable = trackElevationAvailable,
                            )
                            AnalysisReadoutLine(
                                cursorIndex = cursorIndex,
                                result = analysisResult,
                                points = track.points,
                                dayPointCounts = daySegments.map { it.points.size },
                                seriesBreaks = seriesBreaks,
                            )
                        }
                        val totals = analysisResult.analysis.totals
                        val estimate = analysisResult.analysis.estimate
                        // Brief §4.5 : "Forme du jour" (tableau réel/estimé/écart puis résumé par
                        // nature de terrain), absente sans horodatage (rien à comparer à une
                        // estimation).
                        if (totals != null && estimate != null) {
                            AnalysisFormSection(totals, estimate, analysisResult.timeline.terrainSummary)
                        }
                        // RIC-146 lot 8 (brief Partie A) : "Déroulé", la frise chronologique, entre
                        // "Forme du jour" et "Chiffres". `days` est `null` sur une trace sans
                        // horodatage (brief, note finale de la partie A) : pas de section du tout
                        // dans ce cas, comme "Forme du jour" ci-dessus.
                        analysisResult.timeline.days?.let { days ->
                            AnalysisTimelineSection(
                                days = days,
                                daySegments = daySegments,
                                onElementSelected = onCursorDragged,
                            )
                        }
                        // Brief §4.6 : "Chiffres", réduite aux altitudes et pentes sans horodatage
                        // (AnalysisFiguresSection gère elle-même ce repli, totals pouvant être `null`).
                        AnalysisFiguresSection(totals, analysisResult.timeline.figures, elevationAvailable = trackElevationAvailable)
                        // Brief §4.7/§4.8 : seulement s'ils existent.
                        analysisResult.analysis.bestPassages?.let { best ->
                            if (best.climbMetersPerHour != null || best.flatSpeedKmh != null) BestPassagesSection(best)
                        }
                        if (analysisResult.records.isNotEmpty()) RecordsSection(analysisResult.records)
                    } else if (!analysisModeActive) {
                        // RIC-41 : uniquement pour un import de plusieurs jours : sur un seul jour, la
                        // ligne « Total » ci-dessus dit déjà tout, une ventilation à une entrée ne
                        // serait que du bruit.
                        if (daySegments.size > 1) {
                            Text(
                                stringResource(R.string.journal_detail_days_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Column {
                                daySegments.forEachIndexed { index, segment ->
                                    HorizontalDivider()
                                    Column(modifier = Modifier.padding(vertical = 10.dp)) {
                                        // RIC-112 : jour de semaine + quantième réels plutôt qu'un ordinal,
                                        // tirés du même horodatage GPX que trekDayDates ci-dessus. Repli sur
                                        // "Jour N" si ce jour précis n'a pas d'horodatage exploitable : un
                                        // trou isolé ne doit pas casser la ventilation des autres jours.
                                        val dayLabel = segment.points.firstOrNull()?.time
                                            ?.let { formatDayLabel(it, appLocale()) }
                                            ?: stringResource(R.string.journal_detail_day_fallback_label, index + 1)
                                        Text(text = dayLabel, style = MaterialTheme.typography.labelLarge)
                                        // RIC-209 (brief Partie B) : durée réelle DE CE JOUR (pas de
                                        // la rando entière), voir RealDurationCalculator.forDays.
                                        val dayStats = TrackStatsCalculator.recomputeDuration(segment.stats, activeCalibration)
                                        val dayReal = days.getOrNull(index)?.let { RealDurationCalculator.forDays(listOf(it)) }
                                        StatsRows(dayStats, duration = resolvedDuration(dayReal, dayStats.estimatedDurationMinutes))
                                    }
                                    // La nuit s'intercale entre deux jours, exactement comme la
                                    // Planification l'intercale entre deux segments : c'est la même
                                    // lecture d'un même itinéraire, seulement figée. Sans action
                                    // possible ici, ni suppression ni météo : la trace est immuable et
                                    // la nuit a déjà eu lieu.
                                    val bivouac = bivouacPoints.getOrNull(index)
                                    if (bivouac != null) {
                                        HorizontalDivider()
                                        ReadOnlyBivouacRow(
                                            arrival = track.points.getOrNull(bivouac.trackPointIndex),
                                            departure = track.points.getOrNull(bivouac.trackPointIndex + 1),
                                            showElevation = trackElevationAvailable,
                                        )
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.journal_detail_tags_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            if (isEditing) {
                                IconButton(onClick = { saveAndStopEditing() }) {
                                    Icon(
                                        Icons.Default.Save,
                                        contentDescription = if (isDirty) {
                                            stringResource(R.string.journal_detail_save_dirty_description)
                                        } else {
                                            stringResource(R.string.common_save_button)
                                        },
                                        tint = if (isDirty) GainIconColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                IconButton(onClick = { beginEditing() }) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = stringResource(R.string.journal_detail_edit_description),
                                    )
                                }
                            }
                        }
                        if (isEditing) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SystemTag.entries.forEach { systemTag ->
                                    val color = tagColor(systemTag.value)
                                    FilterChip(
                                        selected = systemTag.value in draftTags,
                                        onClick = { toggleSystemDraftTag(systemTag) },
                                        label = { Text(stringResource(systemTag.labelRes)) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = color.copy(alpha = 0.14f),
                                            selectedLabelColor = color,
                                        ),
                                    )
                                }
                            }
                            val freeTags = draftTags.filterNot { tag -> SystemTag.entries.any { it.value == tag } }
                            if (freeTags.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    freeTags.forEach { tag ->
                                        FilterChip(
                                            selected = true,
                                            onClick = { draftTags = draftTags - tag },
                                            label = { Text(tag) },
                                        )
                                    }
                                }
                            }
                            // Ajouter un tag insère une ligne de chips juste au-dessus de cette
                            // ligne-ci, qui descend donc d'autant et finit sous le clavier. Le champ
                            // garde le focus et rien ne déclencherait de défilement : c'est la mise en
                            // page qui a bougé, pas le curseur. D'où ce rappel explicite à chaque
                            // changement du nombre de tags.
                            val tagFieldVisibility = remember { BringIntoViewRequester() }
                            var tagFieldFocused by remember { mutableStateOf(false) }
                            LaunchedEffect(draftTags.size, tagFieldFocused) {
                                if (tagFieldFocused) tagFieldVisibility.bringIntoView()
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewRequester(tagFieldVisibility),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TextField(
                                    value = newTagText,
                                    onValueChange = { newTagText = it },
                                    placeholder = { Text(stringResource(R.string.journal_detail_add_tag_placeholder)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    modifier = Modifier
                                        .weight(1f)
                                        .onFocusChanged { tagFieldFocused = it.isFocused },
                                )
                                TextButton(
                                    onClick = {
                                        val trimmed = newTagText.trim()
                                        if (trimmed.isNotEmpty()) draftTags = draftTags + trimmed
                                        newTagText = ""
                                    },
                                    enabled = newTagText.isNotBlank(),
                                ) { Text(stringResource(R.string.common_add_button)) }
                            }
                            val suggestedTags = knownFreeTags.filterNot { it in draftTags }
                            if (suggestedTags.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    suggestedTags.forEach { tag ->
                                        FilterChip(
                                            selected = false,
                                            onClick = { draftTags = draftTags + tag },
                                            label = { Text(tag) },
                                        )
                                    }
                                }
                            }
                        } else if (currentTags.isEmpty()) {
                            NotebookEmptyHint()
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                currentTags.forEach { tag -> ReadOnlyTagChip(tagLabel(tag), tagColor(tag)) }
                            }
                        }
                        // RIC-152 : tout le bandeau Photos, d'un bloc. Débrayée, la
                        // fonctionnalité ne laisse rien derrière elle ici, pas même un titre de
                        // section vide, et la carte n'a pas non plus de marqueur ni de bulle
                        // photo, currentPhotos étant déjà vide en amont (voir JournalViewModel).
                        if (photosEnabled) {
                            // RIC-149 : le séparateur qui marquait ici la frontière entre deux régimes
                            // (Tags sous le crayon, Photos écrivant toujours immédiatement) n'a plus
                            // d'objet, les deux blocs obéissant désormais au même mode édition. Retiré :
                            // c'était un pansement sur une incohérence, pas un élément de mise en page.
                            //
                            // rememberSaveable, pas remember : même filet que viewedPhotoIndex plus
                            // haut, pour la galerie ouverte : la rotation ne recrée plus l'Activity
                            // (voir configChanges au manifest), la mort du process en arrière-plan
                            // reste possible.
                            var galleryOpen by rememberSaveable { mutableStateOf(false) }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        stringResource(R.string.journal_photos_section_title),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    if (currentPhotos.isNotEmpty()) {
                                        Text(
                                            stringResource(R.string.journal_photos_view_all_link),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.clickable { galleryOpen = true },
                                        )
                                    }
                                }
                                // RIC-149 : l'ajout n'existe qu'en mode édition, comme les tags et la
                                // note. Le bouton reste dans l'en-tête de la section plutôt que de
                                // devenir une tuile « + » en fin de bandeau : le bandeau disparaît
                                // quand il n'y a aucune photo (« Aucune photo pour l'instant »), une
                                // tuile aurait donc eu besoin d'un second point d'entrée pour ce
                                // cas-là, et l'en-tête porte déjà l'autre action de la section
                                // (« tout voir »).
                                //
                                // RIC-149 : l'indicateur circulaire qui prenait la place du bouton
                                // pendant un import a été retiré, le dialogue bloquant le remplace.
                                // Il ne disait que « quelque chose tourne », sans dire quoi ni
                                // combien il en restait, et il était en marge d'un écran qui, lui,
                                // restait entièrement manipulable, croix comprise.
                                if (isEditing) {
                                    TextButton(onClick = onAddPhotosClick) {
                                        Text(stringResource(R.string.common_add_button))
                                    }
                                }
                            }
                            // RIC-43 : accès galerie refusé sur une tentative d'ajout réelle. Le WIP
                            // retombait ici sur le Photo Picker système, qui ne demandait rien mais
                            // rendait des photos sans GPS : le repli est retiré, l'état est expliqué, et
                            // il porte sa propre sortie de secours vers les réglages système de l'app,
                            // seul endroit où un refus définitif se défait.
                            if (photoPermissionDenied && isEditing) {
                                Text(
                                    stringResource(R.string.journal_photos_permission_required_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                TextButton(
                                    onClick = onOpenAppSettingsClick,
                                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                                ) {
                                    Text(stringResource(R.string.journal_photos_open_app_settings_button))
                                }
                            }
                            if (currentPhotos.isEmpty()) {
                                Text(
                                    stringResource(R.string.journal_photos_empty_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else if (currentPhotos.isNotEmpty()) {
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    itemsIndexed(currentPhotos, key = { _, photo -> photo.id }) { index, photo ->
                                        PhotoThumbnail(
                                            photo = photo,
                                            editing = isEditing,
                                            onClick = { onPhotoClick(index) },
                                            onAdjustClick = { onAdjustPhotoClick(photo) },
                                            onDeleteClick = { onDeletePhotoClick(photo) },
                                        )
                                    }
                                }
                                if (galleryOpen) {
                                    PhotoGalleryDialog(
                                        photos = currentPhotos,
                                        onPhotoClick = { index -> galleryOpen = false; onPhotoClick(index) },
                                        onDismiss = { galleryOpen = false },
                                    )
                                }
                            }
                        }
                        Text(
                            stringResource(R.string.journal_detail_notes_title),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        if (isEditing) {
                            // RIC-100. La note n'a pas de plafond de hauteur, donc le champ peut
                            // dépasser la fenêtre de saisie ; le défilement que Compose déclenche de
                            // lui-même vise le champ entier, et faute de pouvoir le contenir il en
                            // aligne le haut : le bas déborde sous le clavier, curseur compris.
                            //
                            // On demande donc à voir le bas du champ, là où atterrit le curseur quand
                            // on complète une note, avec une marge pour que la ligne suivante respire.
                            // Le TextField de Material3 n'expose pas son TextLayoutResult, donc viser
                            // le rectangle exact du curseur supposerait de repasser par
                            // BasicTextField et de reconstruire tout le décor : hors de proportion
                            // tant que ce repli suffit. Conséquence assumée : une frappe insérée au
                            // milieu d'une note longue n'est pas suivie, seule la fin de texte l'est.
                            val noteVisibility = remember { BringIntoViewRequester() }
                            var noteHeightPx by remember(entry.id) { mutableIntStateOf(0) }
                            val cursorBandPx = with(density) { 56.dp.toPx() }
                            LaunchedEffect(draftNote, noteFocused, noteHeightPx) {
                                if (!noteFocused) return@LaunchedEffect
                                if (noteHeightPx == 0) return@LaunchedEffect
                                // trimEnd et non length : une note qui se termine par un retour à la
                                // ligne ou une espace laisse le curseur juste avant sa toute fin, et
                                // une comparaison stricte cesserait alors de suivre la frappe sans
                                // raison.
                                if (draftNote.selection.end < draftNote.text.trimEnd().length) return@LaunchedEffect
                                val bottom = noteHeightPx.toFloat()
                                noteVisibility.bringIntoView(
                                    Rect(0f, (bottom - cursorBandPx).coerceAtLeast(0f), 1f, bottom),
                                )
                            }
                            TextField(
                                value = draftNote,
                                onValueChange = { draftNote = it },
                                visualTransformation = BulletVisualTransformation,
                                placeholder = { Text(stringResource(R.string.journal_detail_note_placeholder)) },
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                // Volontairement sans hauteur maximale : c'est un journal, la note
                                // doit se lire d'un bloc, en consultation comme en édition.
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 120.dp)
                                    .bringIntoViewRequester(noteVisibility)
                                    .onFocusChanged { noteFocused = it.isFocused }
                                    .onGloballyPositioned { coordinates -> noteHeightPx = coordinates.size.height },
                            )
                        } else if (entry.note.isBlank()) {
                            NotebookEmptyHint()
                        } else {
                            Text(withBullets(entry.note), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Spacer(Modifier.height(36.dp))
                }
            }
        }

        pendingExit?.let { exit ->
            AlertDialog(
                onDismissRequest = { pendingExit = null },
                title = { Text(stringResource(R.string.journal_msg_unsaved_changes_title)) },
                // RIC-149 : les photos sont citées avec les tags et la note : depuis qu'elles
                // obéissent au même mode édition, « ne pas enregistrer » jette aussi les photos
                // ajoutées et rend celles qu'on venait de supprimer.
                text = { Text(stringResource(R.string.journal_msg_unsaved_changes_body)) },
                confirmButton = {
                    TextButton(onClick = {
                        pendingExit = null
                        // RIC-149 : la sortie est passée en rappel de fin d'enregistrement. Elle
                        // était appelée dans la foulée de la sauvegarde, et closeTrack effaçait
                        // alors les fichiers de transit que l'enregistrement était en train de
                        // déplacer : une partie des photos ajoutées se perdait, ce que la
                        // disquette, qui ne quitte pas l'écran, ne faisait jamais. L'attente est
                        // couverte par le dialogue bloquant de JournalScreen.
                        saveAndStopEditing { exit() }
                    }) { Text(stringResource(R.string.common_save_button)) }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { pendingExit = null }) {
                            Text(stringResource(R.string.common_cancel_button))
                        }
                        TextButton(onClick = {
                            abandonEditing()
                            pendingExit = null
                            exit()
                        }) {
                            Text(
                                stringResource(R.string.journal_msg_discard_button),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
            )
        }
    }
}

/**
 * RIC-43 : ce qu'un appui sur « Ajouter » (bandeau Photos) doit produire.
 *
 * Signalé en recette : après un premier refus de la permission galerie, l'appui ne produisait plus
 * rien, ni sélecteur, ni invite système, ni explication. Le code relançait pourtant bien la demande
 * à chaque fois, en pariant sur le retour immédiat d'Android (une demande refusée définitivement
 * rend la main sans afficher un pixel) pour rallumer l'état expliqué. Le pari tenait mal : cet état
 * était déjà allumé depuis le premier refus, donc le rallumer ne changeait rien à l'écran, et c'est
 * une ligne discrète dans un tiroir qui défile, pas forcément sous les yeux au moment de l'appui.
 * Un état qui ne change pas ne se voit pas : ce qu'il fallait, c'était un événement.
 *
 * D'où [EXPLAIN_BLOCKED][AddPhotosOutcome.EXPLAIN_BLOCKED], qui ouvre un dialogue au lieu de
 * relancer une demande qui ne dessinera rien. Et d'où cette fonction, extraite du composable pour
 * que la règle qui compte se vérifie sans monter d'écran : hors fonctionnalité débrayée, aucune
 * issue n'est muette.
 */
internal enum class AddPhotosOutcome {
    // RIC-152 : photos débrayées dans les Réglages. Seule issue silencieuse, et elle est
    // inatteignable en pratique, le bouton n'étant pas affiché dans ce cas : c'est une garde de
    // dernier recours, pour que la règle « aucune demande de permission possible » soit tenue par
    // le code qui déclenche la demande et pas seulement par celui qui affiche le bouton.
    IGNORED,
    OPEN_PICKER,
    REQUEST_PERMISSION,
    EXPLAIN_BLOCKED,
}

internal fun addPhotosOutcome(
    photosEnabled: Boolean,
    permissionGranted: Boolean,
    permanentlyDenied: Boolean,
): AddPhotosOutcome = when {
    !photosEnabled -> AddPhotosOutcome.IGNORED
    permissionGranted -> AddPhotosOutcome.OPEN_PICKER
    permanentlyDenied -> AddPhotosOutcome.EXPLAIN_BLOCKED
    else -> AddPhotosOutcome.REQUEST_PERMISSION
}

/**
 * RIC-184 : l'index où rouvrir la visionneuse à la sortie du mode placement (Terminé, Annuler).
 * Recherche par identifiant et non par l'index d'avant le mode : le glissement peut avoir fait
 * franchir à la photo un point qui change son rang dans [photos] (currentPhotos les trie par
 * position sur la trace). Fonction pure, extraite comme [pagerIndexAfterRemoval]
 * (PhotoViewerDialog) : pas de Compose ni de Robolectric nécessaires pour la vérifier.
 *
 * Rend null si la photo a disparu de la liste pendant le mode (suppression) : rien à rouvrir.
 */
internal fun photoIndexToReopenAfterPlacement(
    photoId: Long,
    photos: List<LoggedTrackPhotoEntity>,
): Int? = photos.indexOfFirst { it.id == photoId }.takeIf { it >= 0 }

/**
 * RIC-43 : la page « informations sur l'application » du système, seul endroit où se défait un
 * refus de permission devenu définitif : Android ne réaffiche plus d'invite à ce stade, et rien
 * dans l'app ne peut la rouvrir.
 *
 * runCatching parce qu'un Context sans activité pour l'accueillir (constructeur ROM exotique,
 * profil restreint) ferait remonter une ActivityNotFoundException : ne pas ouvrir les réglages est
 * un échec acceptable, planter en tentant de les ouvrir ne l'est pas.
 */
private fun Context.openAppSettings() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private val SoloColor = Color(0xFF7C6FCC)
private val GroupeColor = Color(0xFF4FA8A0)
private val FreeTagPalette = listOf(
    Color(0xFF4A7FBF), Color(0xFFB8860B), Color(0xFFC2588E), Color(0xFF5A8F3C), Color(0xFF8A6A4B),
)

private fun tagColor(tag: String): Color = when (tag) {
    SystemTag.SOLO.value -> SoloColor
    SystemTag.GROUPE.value -> GroupeColor
    // RIC-145 : "extreme" n'est plus un tag système ; les lignes déjà en base retombent donc ici,
    // dans la palette des tags libres, sans traitement particulier.
    else -> FreeTagPalette[(tag.hashCode() and 0x7fffffff) % FreeTagPalette.size]
}

// RIC-191 (lot 4 i18n) : un tag système s'affiche traduit, un tag libre s'affiche tel que
// l'utilisateur l'a écrit. La valeur stockée en base ne change pas, c'est toujours SystemTag.value.
@Composable
private fun tagLabel(value: String): String =
    SystemTag.entries.find { it.value == value }?.let { stringResource(it.labelRes) } ?: value

@Composable
private fun ReadOnlyTagChip(label: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(50))
            .border(1.dp, color, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, color = color, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun NotebookEmptyHint() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
        Text(
            stringResource(R.string.journal_detail_empty_notebook_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun withBullets(text: String): String = text.lines().joinToString("\n") { line ->
    val trimmed = line.trimStart(' ', '\t')
    if (trimmed.startsWith("-")) " • ${trimmed.removePrefix("-").trimStart(' ', '\t')}" else line
}

@Composable
private fun JournalDetailMenu(
    onRenameClick: () -> Unit,
    onDuplicateClick: () -> Unit,
    onDetectBivouacsClick: () -> Unit,
    showDetectBivouacs: Boolean,
    onDeleteClick: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.journal_detail_menu_description))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.journal_detail_menu_rename)) },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = { expanded = false; onRenameClick() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.journal_detail_menu_duplicate)) },
                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                onClick = { expanded = false; onDuplicateClick() },
            )
            // RIC-227 (conception RIC-222 §3.2) : revenir sur le crible des bivouacs, par exemple
            // après avoir répondu « Pause » trop vite (RIC-229 : les nuits refusées sont reproposées). Absente en édition, voir
            // detectBivouacsMenuEntryVisible.
            if (showDetectBivouacs) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.journal_detail_menu_detect_bivouacs)) },
                    leadingIcon = { Icon(Icons.Default.NightsStay, contentDescription = null) },
                    onClick = { expanded = false; onDetectBivouacsClick() },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.common_delete_button)) },
                leadingIcon = {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                },
                onClick = { expanded = false; onDeleteClick() },
            )
        }
    }
}

// RIC-187 (lot 0 i18n) : les quatre formateurs ci-dessous étaient figés sur Locale.FRANCE, avec un
// motif de date en dur ("d MMMM yyyy", 'à' littéral) qui ne veut plus rien dire en anglais.
// Remplacés par des styles localisés (DateTimeFormatter.ofLocalizedDate/DateTime) plutôt que des
// motifs écrits à la main : FormatStyle.LONG pour la date (mois en toutes lettres dans les deux
// langues, "14 avril 2026" / "April 14, 2026") et FormatStyle.SHORT pour l'heure (respecte le 24h
// français / 12h AM-PM anglais). internal (pas private) : testé directement par
// JournalDateFormattingLocaleTest.
//
// RIC-245 : la locale est un PARAMÈTRE explicite, et non plus Locale.getDefault() : c'est la
// locale des dates de l'app (AppLocale), que tous les appelants, composables, lisent par
// appLocale(). Un paramètre plutôt qu'un Context : les quatre fonctions restent pures et leur test
// reste un test JVM sans Robolectric, qui fixe la locale à l'appel au lieu de la poser sur la JVM.
internal fun formatTimeOfDay(instant: Instant, locale: Locale): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        .withLocale(locale)
        .withZone(ZoneId.systemDefault())
        .format(instant)

// RIC-112 : jour de semaine + quantième d'un jour de trek, ex. "Lundi 12" / "Monday 12". Motif
// "EEEE d" gardé tel quel (deux champs sans mois, pas d'ambiguïté d'ordre entre locales) ; seule la
// locale du nom de jour et de la majuscule change.
internal fun formatDayLabel(instant: Instant, locale: Locale): String =
    DateTimeFormatter.ofPattern("EEEE d", locale)
        .withZone(ZoneId.systemDefault())
        .format(instant)
        .replaceFirstChar { it.titlecase(locale) }

internal fun formatStartedAt(epochMillis: Long, locale: Locale): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)
        .withLocale(locale)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(epochMillis))

internal fun formatStartedAtWithTime(epochMillis: Long, locale: Locale): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT)
        .withLocale(locale)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(epochMillis))
