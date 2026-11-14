package com.bivouac.app.ui.gpximport

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditRoad
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.bivouac.app.R
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.BivouacPoint
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.Segment
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.ui.components.DrawerStop
import com.bivouac.app.ui.components.ElevationMissingBanner
import com.bivouac.app.ui.components.ElevationProfile
import com.bivouac.app.ui.components.GainIconColor
import com.bivouac.app.ui.components.apportionedSegmentStats
import com.bivouac.app.ui.components.formatGroupedInt
import com.bivouac.app.ui.components.InfoText
import com.bivouac.app.ui.components.StatsRows
import com.bivouac.app.ui.components.ThreeStopDrawerHandle
import com.bivouac.app.ui.components.ThreeStopDrawerStopRow
import com.bivouac.app.ui.components.rememberThreeStopDrawerState
import com.bivouac.app.ui.route.DifficultSignalLine
import kotlin.math.roundToInt

// ElevationProfile's own Canvas is a fixed 72dp + its 14dp bottom axis regardless of content
// (see BOTTOM_AXIS_HEIGHT in ElevationProfile.kt), plus the 10dp/2dp top/bottom padding this
// composable wraps it in below (98dp), plus a small margin against label-descender/antialiasing
// overhang right at the block's own bottom edge: see the comment on profileHeightPx below for
// why this is a constant rather than an onGloballyPositioned measurement.
internal val PROFILE_BLOCK_HEIGHT_DP = 106.dp

/**
 * Planification's take on the three-stop drawer (BIV-54): all the drag/anchor/nested-scroll
 * plumbing, the handle and the stop row come from the shared [ThreeStopDrawerState] machinery
 * (RIC-95, also used by Journal's ThreeStopJournalDetail); what stays here is what genuinely
 * differs per screen: the content of each stop (segments + bivouac points, where Journal has
 * tags/notes) and the height/anchor computation. Unlike Journal's, which always reaches
 * fullHeightPx, Planification stays an active context (the map behind the sheet must stay usable
 * for placing/dragging bivouacs), so DETAIL only grows to fullHeightPx when the segments table
 * actually needs it: every stop's height is the real measured size of its own content, capped
 * (never forced) at fullHeightPx; see segmentsMaxHeightPx below for how the segments list itself
 * gets bounded and made to scroll once it would otherwise exceed that cap.
 */
@Composable
internal fun ThreeStopPlanificationDetail(
    track: HikeTrack,
    stats: TrackStats,
    bivouacPoints: List<BivouacPoint>,
    elevationMarkerPoints: List<BivouacPoint>,
    segments: List<Segment>,
    dirty: Boolean,
    isBanked: Boolean,
    // RIC-23 (lot D3) : la trace en mémoire porte des points d'appui (un parcours créé dans Bivouac).
    hasRouteAnchors: Boolean,
    onEditRouteClick: () -> Unit,
    // RIC-23 (lot G2) : « Rendre la trace modifiable » du menu ⋮ (trace sans points d'appui).
    onMakeEditableClick: () -> Unit,
    // RIC-23 (lot F2) : « Estimer l'altitude » du menu ⋮ (trace sans altitude exploitable).
    onEstimateElevationClick: () -> Unit,
    onCloseClick: () -> Unit,
    onSaveClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDuplicateClick: () -> Unit,
    onReverseClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onRemovePoint: (String) -> Unit,
    onExportSegment: (index: Int, segment: Segment) -> Unit,
    // RIC-125 : export de la trace entière, indépendant des segments/bivouacs : seul moyen de
    // sortir une trace mono-jour sans aucun point de bivouac posé (SegmentsList ne s'affiche pas
    // dans ce cas, voir bivouacPoints.isNotEmpty() plus bas).
    onExportTrack: () -> Unit,
    onWeatherClick: (TrackPoint) -> Unit,
    nonFreeFeaturesDisabled: Boolean = false,
    onSheetTopMeasured: (Int) -> Unit,
    // RIC-23 (lot P1) : curseur du profil, partagé avec la carte (voir PlanificationCursor). Rien
    // n'est enregistré : c'est un repère de lecture.
    cursorIndex: Int? = null,
    onCursorDragged: (Int) -> Unit = {},
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current

        val fullHeightPx = with(density) { maxHeight.toPx() }
        var measuredSummaryHeightPx by remember { mutableIntStateOf(0) }
        // Rekeyé quand le bloc segments se démonte (dernier bivouac supprimé) : une mesure
        // figée d'un bloc qui n'existe plus gardait sinon le cran Détails à sa vieille hauteur,
        // avec une grande zone vide à la place de la table (RIC-95 recette, 2e passe).
        // Lot R3 : le contenu de Détails est aussi la liste des passages difficiles ; la mesure est donc reclée
        // sur la présence de l'un OU de l'autre, pour ne pas garder la hauteur figée d'un contenu disparu.
        val hasDetailContent = bivouacPoints.isNotEmpty() || track.difficultPassages.isNotEmpty()
        var measuredSegmentsAdditionPx by remember(hasDetailContent) { mutableIntStateOf(0) }
        val navigationBarHeightPx = WindowInsets.navigationBars.getBottom(density).toFloat()
        val statusBarHeightPx = WindowInsets.statusBars.getTop(density).toFloat()
        // Le calcul des crans vit dans computePlanificationDrawerHeights (RIC-224, testé en JVM),
        // avec les commentaires de ses régressions passées (RIC-95, BIV-57). PROFILE_BLOCK_HEIGHT_DP
        // reste une constante et non une mesure : BIV-57 a montré qu'une mesure en cascade
        // (synthèse, profil, détails) laissait le cran Profil une frame trop court et rognait les
        // libellés de l'axe X au ras de l'écran.
        val heights = computePlanificationDrawerHeights(
            fullHeightPx = fullHeightPx,
            measuredSummaryHeightPx = measuredSummaryHeightPx,
            measuredSegmentsAdditionPx = measuredSegmentsAdditionPx,
            navigationBarHeightPx = navigationBarHeightPx,
            statusBarHeightPx = statusBarHeightPx,
            fallbackSummaryHeightPx = with(density) { 150.dp.toPx() },
            summaryBottomMarginPx = with(density) { 8.dp.toPx() },
            profileBlockHeightPx = with(density) { PROFILE_BLOCK_HEIGHT_DP.toPx() },
            dividerHeightPx = with(density) { 1.dp.toPx() },
        )
        val summaryHeightPx = heights.summaryHeightPx
        val profileHeightPx = heights.profileHeightPx
        val segmentsMaxHeightPx = heights.segmentsMaxHeightPx
        val detailHeightPx = heights.detailHeightPx
        val anchors = remember(fullHeightPx, summaryHeightPx, profileHeightPx, detailHeightPx) {
            mapOf(
                DrawerStop.DETAIL to fullHeightPx - detailHeightPx,
                DrawerStop.PROFILE to fullHeightPx - profileHeightPx,
                DrawerStop.SUMMARY to fullHeightPx - summaryHeightPx,
            )
        }
        // Keyed on the track instance: opening another trace (or duplicating the current one)
        // recreates the drawer state, which lands it back on the PROFILE stop (RIC-95 decision,
        // aligned with Journal; the previous "keep the current stop across traces" behavior of
        // this screen is gone on purpose).
        val drawer = rememberThreeStopDrawerState(
            anchors = anchors,
            trackKey = track,
            // Sans bivouac ni passage difficile, le cran Détails n'a aucun contenu propre : bouton grisé
            // et inerte plutôt qu'une navigation vers un cran vide (RIC-95 recette 2, décision produit ;
            // lot R3 : les passages difficiles sont un contenu).
            detailEnabled = hasDetailContent,
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(density) { detailHeightPx.toDp() })
                .offset { IntOffset(0, drawer.offset.value.roundToInt()) }
                .onGloballyPositioned { onSheetTopMeasured(it.positionInRoot().y.toInt()) },
            shape = if (drawer.offset.value <= 1f) RectangleShape else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            tonalElevation = 3.dp,
            shadowElevation = 10.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier.height(with(density) { drawer.statusBarOverlapPx(statusBarHeightPx).toDp() }),
                )
                Column(
                    modifier = drawer.dragModifier
                        .padding(
                            start = 20.dp,
                            end = 20.dp,
                            bottom = with(density) { navigationBarHeightPx.toDp() } + 8.dp,
                        )
                        .onGloballyPositioned { measuredSummaryHeightPx = it.size.height },
                ) {
                    ThreeStopDrawerHandle(drawer, Modifier.align(Alignment.CenterHorizontally))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = track.name ?: stringResource(R.string.planification_untitled_track_title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        TrackActionsRow(
                            dirty = dirty,
                            isBanked = isBanked,
                            hasRouteAnchors = hasRouteAnchors,
                            pointCount = track.points.size,
                            elevationAvailable = stats.elevationAvailable,
                            nonFreeFeaturesDisabled = nonFreeFeaturesDisabled,
                            onSaveClick = onSaveClick,
                            onRenameClick = onRenameClick,
                            onEditRouteClick = onEditRouteClick,
                            onMakeEditableClick = onMakeEditableClick,
                            onEstimateElevationClick = onEstimateElevationClick,
                            onDuplicateClick = onDuplicateClick,
                            onReverseClick = onReverseClick,
                            onDeleteClick = onDeleteClick,
                            onExportClick = onExportTrack,
                            onCloseClick = onCloseClick,
                        )
                    }
                    // RIC-231 : bandeau permanent d'une trace sans altitude, sous le titre. Dans la
                    // colonne mesurée de la Synthèse : le cran grandit de sa hauteur tout seul.
                    if (!stats.elevationAvailable) {
                        ElevationMissingBanner(modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                    }
                    if (bivouacPoints.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.journal_detail_total_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatsRows(stats, muted = bivouacPoints.isNotEmpty())
                    // Lot R3 : la même ligne de signal qu'en création, sous les chiffres ; elle amène à Détails.
                    if (track.difficultPassages.isNotEmpty()) {
                        DifficultSignalLine(track.difficultPassages.size, onClick = { drawer.animateTo(DrawerStop.DETAIL) })
                    }
                    ThreeStopDrawerStopRow(drawer)
                }

                ElevationProfile(
                    points = track.points,
                    bivouacPoints = elevationMarkerPoints,
                    // Lot R3 : les passages difficiles de la trace ouverte, en indices de ses points.
                    difficultPassages = track.difficultPassages,
                    // RIC-265 : parcours purement géométrique, aucune coupure de série ni jonction de jour :
                    // même distance que le total et les segments affichés au-dessus.
                    cursorIndex = cursorIndex,
                    onCursorDragged = onCursorDragged,
                    cursorOnTap = true,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .padding(top = 10.dp, bottom = 2.dp),
                    elevationAvailable = stats.elevationAvailable,
                )

                // Clôture permanente sous la courbe, puis un espace de la hauteur de la barre de
                // navigation (pendant de profileBottomReservePx), inconditionnel : il garde les
                // libellés de l'axe X au-dessus de la barre système (RIC-95) et, avec des segments,
                // il repousse la table sous le bord bas visible du cran Profil, au lieu de la
                // laisser se dessiner sous une barre opaque à trois boutons (RIC-224). Le
                // séparateur est le premier de la table (qui saute donc le sien).
                HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
                Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))

                if (hasDetailContent) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = with(density) { segmentsMaxHeightPx.toDp() })
                            .nestedScroll(drawer.nestedScrollConnection)
                            .verticalScroll(drawer.detailScrollState)
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp)
                            .onGloballyPositioned { measuredSegmentsAdditionPx = it.size.height },
                    ) {
                        // Lot R3 : la liste des passages difficiles en tête, le tableau des jours dessous.
                        PlanificationDifficultList(track)
                        if (bivouacPoints.isNotEmpty()) {
                            SegmentsList(
                                track = track,
                                segments = segments,
                                totalStats = stats,
                                bivouacPoints = bivouacPoints,
                                onRemovePoint = onRemovePoint,
                                onExportSegment = onExportSegment,
                                onWeatherClick = onWeatherClick,
                                nonFreeFeaturesDisabled = nonFreeFeaturesDisabled,
                                elevationAvailable = stats.elevationAvailable,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** RIC-23 (lot D3) : les entrées du menu ⋮ de la trace ouverte, dans l'ordre d'affichage. */
internal enum class OpenTraceMenuAction { RENAME, EDIT_ROUTE, MAKE_EDITABLE, REVERSE, ESTIMATE_ELEVATION, DUPLICATE, EXPORT, DELETE }

/**
 * « Modifier le parcours » entre Renommer et Dupliquer, seulement si la trace ouverte est une entrée
 * de la banque ([isBanked]) ET porte des points d'appui ([hasRouteAnchors], lus sur la trace en
 * mémoire : aucune lecture de fichier). Un GPX importé, même marqué, ne l'a pas tant qu'il n'est pas
 * enregistré en banque. Sinon, le menu d'avant.
 *
 * Lot F2 : « Estimer l'altitude » vient juste après, tant que la trace ouverte n'a pas d'altitude
 * exploitable ([elevationAvailable] faux, critère de RIC-231) ET que l'interrupteur des fonctions non
 * libres est actif ([nonFreeFeaturesDisabled] faux).
 *
 * Lot G2 : « Rendre la trace modifiable » à la place de « Modifier le parcours » (les deux sont
 * exclusifs), pour une trace SANS points d'appui et d'au moins deux points ([pointCount]), banquée
 * ou non, que BRouter soit installé ou non (c'est la sonde qui le dira).
 *
 * Lot Q : « Inverser le parcours » pour toute trace d'au moins deux points, juste sous « Modifier le
 * parcours » ou « Rendre la trace modifiable » (recette du 12/11), donc avant « Estimer l'altitude » ;
 * sous « Renommer » quand aucune des deux n'est proposée.
 */
internal fun openTraceMenuActions(
    isBanked: Boolean,
    hasRouteAnchors: Boolean,
    elevationAvailable: Boolean,
    nonFreeFeaturesDisabled: Boolean,
    pointCount: Int,
): List<OpenTraceMenuAction> = buildList {
    add(OpenTraceMenuAction.RENAME)
    if (isBanked && hasRouteAnchors) add(OpenTraceMenuAction.EDIT_ROUTE)
    if (!hasRouteAnchors && pointCount >= 2) add(OpenTraceMenuAction.MAKE_EDITABLE)
    // Lot Q : juste sous l'entrée de modification, pour toute trace d'au moins deux points, créée ici ou importée.
    if (pointCount >= 2) add(OpenTraceMenuAction.REVERSE)
    if (!elevationAvailable && !nonFreeFeaturesDisabled) add(OpenTraceMenuAction.ESTIMATE_ELEVATION)
    add(OpenTraceMenuAction.DUPLICATE)
    add(OpenTraceMenuAction.EXPORT)
    add(OpenTraceMenuAction.DELETE)
}

// Trailing icons on the title row of an open trace. Order matters and is deliberate: save, then
// the overflow menu (duplicate/delete), then close last: see CONCEPTION notes. The overflow menu
// never holds save or close, both stay standalone; reused identically on each home screen list row
// (minus save, nothing to save from there) to keep the convention consistent across the app.
@Composable
internal fun TrackActionsRow(
    dirty: Boolean,
    isBanked: Boolean,
    hasRouteAnchors: Boolean,
    pointCount: Int,
    elevationAvailable: Boolean,
    nonFreeFeaturesDisabled: Boolean,
    onSaveClick: () -> Unit,
    onRenameClick: () -> Unit,
    onEditRouteClick: () -> Unit,
    onMakeEditableClick: () -> Unit,
    onEstimateElevationClick: () -> Unit,
    onDuplicateClick: () -> Unit,
    onReverseClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onExportClick: () -> Unit,
    onCloseClick: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row {
        IconButton(onClick = onSaveClick) {
            Icon(
                Icons.Default.Save,
                contentDescription = stringResource(
                    if (dirty) R.string.journal_detail_save_dirty_description else R.string.common_save_button,
                ),
                // Orange (GainIconColor) rather than the error/red role: an unsaved change isn't
                // a critical error, just a state: red is reserved for destructive actions
                // (delete), matching Material 3's role guidance.
                tint = if (dirty) GainIconColor else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.journal_detail_menu_description))
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                for (action in openTraceMenuActions(isBanked, hasRouteAnchors, elevationAvailable, nonFreeFeaturesDisabled, pointCount)) {
                    when (action) {
                        OpenTraceMenuAction.RENAME -> DropdownMenuItem(
                            text = { Text(stringResource(R.string.journal_detail_menu_rename)) },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            enabled = isBanked,
                            onClick = { menuExpanded = false; onRenameClick() },
                        )
                        OpenTraceMenuAction.EDIT_ROUTE -> DropdownMenuItem(
                            text = { Text(stringResource(R.string.route_edit_menu_item)) },
                            leadingIcon = { Icon(Icons.Default.EditRoad, contentDescription = null) },
                            onClick = { menuExpanded = false; onEditRouteClick() },
                        )
                        OpenTraceMenuAction.MAKE_EDITABLE -> DropdownMenuItem(
                            text = { Text(stringResource(R.string.planif_menu_make_editable)) },
                            leadingIcon = { Icon(Icons.Default.Route, contentDescription = null) },
                            onClick = { menuExpanded = false; onMakeEditableClick() },
                        )
                        OpenTraceMenuAction.ESTIMATE_ELEVATION -> DropdownMenuItem(
                            text = { Text(stringResource(R.string.planif_menu_estimate_elevation)) },
                            leadingIcon = { Icon(Icons.Default.Terrain, contentDescription = null) },
                            onClick = { menuExpanded = false; onEstimateElevationClick() },
                        )
                        OpenTraceMenuAction.DUPLICATE -> DropdownMenuItem(
                            text = { Text(stringResource(R.string.planification_menu_duplicate)) },
                            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                            onClick = { menuExpanded = false; onDuplicateClick() },
                        )
                        OpenTraceMenuAction.REVERSE -> DropdownMenuItem(
                            text = { Text(stringResource(R.string.planification_menu_reverse)) },
                            leadingIcon = { Icon(Icons.Default.SwapHoriz, contentDescription = null) },
                            onClick = { menuExpanded = false; onReverseClick() },
                        )
                        OpenTraceMenuAction.EXPORT -> DropdownMenuItem(
                            text = { Text(stringResource(R.string.planification_menu_export)) },
                            leadingIcon = { Icon(Icons.Default.FileDownload, contentDescription = null) },
                            onClick = { menuExpanded = false; onExportClick() },
                        )
                        OpenTraceMenuAction.DELETE -> DropdownMenuItem(
                            text = { Text(stringResource(R.string.common_delete_button)) },
                            leadingIcon = {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            },
                            enabled = isBanked,
                            onClick = { menuExpanded = false; onDeleteClick() },
                        )
                    }
                }
            }
        }
        IconButton(onClick = onCloseClick) {
            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.planification_close_track_description))
        }
    }
}

@Composable
private fun SegmentsList(
    track: HikeTrack,
    segments: List<Segment>,
    // RIC-234 : le total affiché au-dessus ; les chiffres des segments sont répartis au plus grand
    // reste pour que leur somme affichée tombe dessus (les segments exportés gardent leurs valeurs
    // réelles : seul l'affichage change).
    totalStats: TrackStats,
    bivouacPoints: List<BivouacPoint>,
    onRemovePoint: (String) -> Unit,
    onExportSegment: (index: Int, segment: Segment) -> Unit,
    onWeatherClick: (TrackPoint) -> Unit,
    nonFreeFeaturesDisabled: Boolean,
    elevationAvailable: Boolean = true,
) {
    val displayedStats = remember(totalStats, segments) {
        apportionedSegmentStats(totalStats, segments.map { it.stats })
    }
    Column(modifier = Modifier.padding(top = 12.dp)) {
        segments.forEachIndexed { index, segment ->
            // Pas de séparateur de tête : la clôture permanente sous la courbe le fournit déjà.
            if (index > 0) HorizontalDivider()
            Column(modifier = Modifier.padding(vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.journal_detail_day_fallback_label, index + 1),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    IconButton(onClick = { onExportSegment(index, segment) }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.FileDownload,
                            contentDescription = stringResource(R.string.planification_segment_export_description),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                StatsRows(displayedStats[index])
            }

            if (index < bivouacPoints.size) {
                HorizontalDivider()
                val bivouac = bivouacPoints[index]
                val trackPoint = track.points[bivouac.trackPointIndex]
                BivouacRow(
                    trackPoint = trackPoint,
                    onWeatherClick = { onWeatherClick(trackPoint) },
                    onRemove = { onRemovePoint(bivouac.id) },
                    showWeather = !nonFreeFeaturesDisabled,
                    showElevation = elevationAvailable,
                )
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun BivouacRow(
    trackPoint: TrackPoint,
    onWeatherClick: () -> Unit,
    onRemove: () -> Unit,
    showWeather: Boolean = true,
    // RIC-231 : l'altitude d'un bivouac n'a pas de sens sur une trace sans altitude exploitable
    // (absente, ou la même partout : un 0 m n'est pas une mesure).
    showElevation: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_bivouac_badge),
            contentDescription = stringResource(R.string.planification_bivouac_point_description),
            modifier = Modifier.size(24.dp),
        )
        val elevation = trackPoint.elevationMeters
        if (elevation != null && showElevation) {
            InfoText(
                text = stringResource(R.string.format_elevation_meters, formatGroupedInt(elevation.roundToInt())),
                icon = Icons.Default.Terrain,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        if (showWeather) ComposedWeatherIconButton(onClick = onWeatherClick)
        IconButton(onClick = onRemove, modifier = Modifier.padding(start = 6.dp)) {
            Icon(
                Icons.Default.Delete,
                contentDescription = stringResource(R.string.planification_bivouac_remove_description),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

// No native "partly cloudy" glyph in the Material icon set used, so the classic sun-behind-cloud
// pictogram is composed from the two separate icons instead.
@Composable
private fun ComposedWeatherIconButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Box(modifier = Modifier.size(22.dp)) {
            Icon(
                Icons.Default.Cloud,
                contentDescription = stringResource(R.string.planification_bivouac_weather_description),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(16.dp)
                    .align(Alignment.BottomStart),
            )
            Icon(
                Icons.Default.WbSunny,
                contentDescription = null,
                tint = GainIconColor,
                modifier = Modifier
                    .size(12.dp)
                    .align(Alignment.TopEnd),
            )
        }
    }
}
