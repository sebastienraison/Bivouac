package com.bivouac.app.ui.route

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddLocation
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.bivouac.app.R
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.RevecLevelChoice
import com.bivouac.app.route.revec.RevecLevel
import com.bivouac.app.ui.components.DrawerStop
import com.bivouac.app.ui.components.ElevationProfile
import com.bivouac.app.ui.components.GainIconColor
import com.bivouac.app.ui.components.StatsRows
import com.bivouac.app.ui.components.formatGroupedInt
import com.bivouac.app.ui.components.ThreeStopDrawerHandle
import com.bivouac.app.ui.components.ThreeStopDrawerStopRow
import com.bivouac.app.ui.components.rememberThreeStopDrawerState
import com.bivouac.app.ui.gpximport.PROFILE_BLOCK_HEIGHT_DP
import com.bivouac.app.ui.gpximport.computePlanificationDrawerHeights
import kotlin.math.roundToInt

/**
 * Lot L : le panneau du bas de l'écran de création, à la forme du tiroir de la Planification (couleur,
 * coins hauts de 28 dp, ombre vers le haut). Il remplace la carte de titre, le cartouche inversé et
 * le bouton « Parcours terminé ».
 *
 * RIC-23 (lot P2) : c'est le tiroir à crans partagé (poignée, rangée Synthèse / Profil / Détails,
 * [rememberThreeStopDrawerState]), avec les hauteurs de la Planification
 * ([computePlanificationDrawerHeights], sans table de segments). Il s'ouvre sur Synthèse à chaque
 * ouverture de l'écran (aucun cran mémorisé). « Détails » est grisé et inerte : rien à y montrer.
 *
 * Cran Synthèse : poignée, ligne de titre (titre, disquette, annuler, croix), sous-titre (nombre de
 * points), données du parcours ([StatsRows], puis la mention « D+ partiel »), séparateur et une seule
 * ligne de contexte ([contextLine]), puis la rangée des crans. Cran Profil : la même chose, plus le
 * profil d'altitude de [profilePoints] dessous (un bloc vide de la même hauteur tant qu'il est nul :
 * avant le deuxième point, ou tant qu'aucun tronçon n'a été calculé).
 * [stats] nul : ni sous-titre ni données. [onTopMeasured] reçoit l'ordonnée du haut du tiroir dans la
 * fenêtre, à son cran du moment : le cadrage de la carte s'en sert.
 */
@Composable
internal fun RouteCreationPanel(
    @StringRes title: Int,
    stats: TrackStats?,
    missingElevationLegs: Int,
    pointCount: Int,
    isLoop: Boolean,
    save: SaveIconState,
    undoEnabled: Boolean,
    context: ContextLine,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onQuit: () -> Unit,
    onCancelMode: () -> Unit,
    onSelectLevel: (RevecLevel) -> Unit,
    onTopMeasured: (Int) -> Unit,
    modifier: Modifier = Modifier,
    profilePoints: List<TrackPoint>? = null,
    cursorIndex: Int? = null,
    onCursorDragged: (Int) -> Unit = {},
    // RIC-258 (lot R2) : l'itinéraire en cours (nommé dans le sous-titre ; null : sous-titre d'avant) et les
    // lignes d'avertissement des passages difficiles, sous les statistiques.
    variant: RouteVariant? = null,
    warnings: List<DifficultWarning> = emptyList(),
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val fullHeightPx = with(density) { maxHeight.toPx() }
        var measuredSummaryHeightPx by remember { mutableIntStateOf(0) }
        val navigationBarHeightPx = WindowInsets.navigationBars.getBottom(density).toFloat()
        // Les hauteurs de la Planification, sans table de segments : le cran Détails a la hauteur du
        // cran Profil (il est de toute façon inerte). Aucun séparateur sous la courbe ici.
        val heights = computePlanificationDrawerHeights(
            fullHeightPx = fullHeightPx,
            measuredSummaryHeightPx = measuredSummaryHeightPx,
            measuredSegmentsAdditionPx = 0,
            navigationBarHeightPx = navigationBarHeightPx,
            statusBarHeightPx = 0f,
            fallbackSummaryHeightPx = with(density) { 150.dp.toPx() },
            summaryBottomMarginPx = with(density) { 8.dp.toPx() },
            profileBlockHeightPx = with(density) { PROFILE_BLOCK_HEIGHT_DP.toPx() },
            dividerHeightPx = 0f,
        )
        val anchors = remember(fullHeightPx, heights.summaryHeightPx, heights.profileHeightPx, heights.detailHeightPx) {
            mapOf(
                DrawerStop.DETAIL to fullHeightPx - heights.detailHeightPx,
                DrawerStop.PROFILE to fullHeightPx - heights.profileHeightPx,
                DrawerStop.SUMMARY to fullHeightPx - heights.summaryHeightPx,
            )
        }
        val drawer = rememberThreeStopDrawerState(
            anchors = anchors,
            trackKey = Unit,
            detailEnabled = false,
            initialStop = DrawerStop.SUMMARY,
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(density) { heights.detailHeightPx.toDp() })
                .offset { IntOffset(0, drawer.offset.value.roundToInt()) }
                // Rien avant la mesure du cran Synthèse : le cadrage de la carte attend un haut fiable.
                .onGloballyPositioned { if (measuredSummaryHeightPx > 0) onTopMeasured(it.positionInRoot().y.toInt()) },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shadowElevation = 10.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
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
                    PanelSummary(
                        title, stats, missingElevationLegs, pointCount, isLoop, save, undoEnabled, context,
                        onSave, onUndo, onQuit, onCancelMode, onSelectLevel, variant, warnings,
                    )
                    ThreeStopDrawerStopRow(drawer)
                }
                val profileModifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 2.dp)
                if (profilePoints != null && profilePoints.size >= 2) {
                    ElevationProfile(
                        points = profilePoints,
                        bivouacPoints = emptyList(),
                        cursorIndex = cursorIndex,
                        onCursorDragged = onCursorDragged,
                        cursorOnTap = true,
                        modifier = profileModifier,
                        // L'axe finit sur la distance des statistiques : mêmes points, aucune coupure.
                        elevationAvailable = stats?.elevationAvailable ?: true,
                    )
                } else {
                    // Rien à montrer : un bloc vide de la hauteur du profil (courbe 72 dp + axe 14 dp +
                    // marges), pour que le cran ne change pas de hauteur à l'arrivée du premier tronçon.
                    Spacer(modifier = profileModifier.height(86.dp))
                }
                // Espace de la hauteur de la barre de navigation sous la courbe (comme la Planification) :
                // les libellés de l'axe restent au-dessus d'une barre opaque à trois boutons.
                Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}

/** Le contenu du cran Synthèse, hors poignée et rangée des crans. */
@Composable
private fun PanelSummary(
    @StringRes title: Int,
    stats: TrackStats?,
    missingElevationLegs: Int,
    pointCount: Int,
    isLoop: Boolean,
    save: SaveIconState,
    undoEnabled: Boolean,
    context: ContextLine,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onQuit: () -> Unit,
    onCancelMode: () -> Unit,
    onSelectLevel: (RevecLevel) -> Unit,
    variant: RouteVariant?,
    warnings: List<DifficultWarning>,
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            IconButton(onClick = { if (save.active) onSave() }, enabled = save.active) {
                Icon(
                    Icons.Default.Save,
                    contentDescription = stringResource(
                        if (save.highlighted) R.string.journal_detail_save_dirty_description else R.string.common_save_button,
                    ),
                    // Orange comme la Planification : un état, pas une erreur.
                    tint = if (save.highlighted) GainIconColor else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onUndo, enabled = undoEnabled) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.route_create_undo_description))
            }
            IconButton(onClick = onQuit) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.route_create_quit_description))
            }
        }
        if (stats != null) {
            val base = if (isLoop) {
                stringResource(R.string.route_create_stats_loop, pointCount)
            } else {
                pluralStringResource(R.plurals.route_create_stats, pointCount, pointCount)
            }
            Text(
                text = if (variant == null) AnnotatedString(base) else statsWithVariant(base, stringResource(variant.nameRes())),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            StatsRows(stats)
            warnings.forEach { DifficultWarningLine(it) }
            if (missingElevationLegs > 0) {
                Text(
                    pluralStringResource(R.plurals.route_create_elevation_partial, missingElevationLegs, missingElevationLegs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (context != ContextLine.None) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
            when (context) {
                is ContextLine.Mode -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    modeIcon(context.mode)?.let { Icon(it, contentDescription = null, modifier = Modifier.size(20.dp)) }
                    Text(
                        stringResource(
                            if (context.mode is RouteEditMode.Insert) R.string.route_insert_mode_text else R.string.route_move_mode_text,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onCancelMode) { Text(stringResource(R.string.common_cancel_button)) }
                }
                is ContextLine.Choice -> Column {
                    Text(
                        stringResource(R.string.revec_level_prompt),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    RevecLevelSelector(context.choice, onSelectLevel)
                }
                ContextLine.Hint, ContextLine.VariantsHint -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Default.TouchApp, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(
                        stringResource(if (context == ContextLine.VariantsHint) R.string.route_create_hint_variants else R.string.route_create_hint),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                ContextLine.None -> Unit
            }
        }
    }
}

/**
 * RIC-258 (lot R2) : le sous-titre « 2 points · itinéraire : Classique », le nom de l'itinéraire en gras
 * (la mise en évidence des dialogues de l'écran, `boldTile` : du gras, sans couleur ni fond).
 */
@Composable
private fun statsWithVariant(statsText: String, variantName: String): AnnotatedString {
    val full = stringResource(R.string.route_create_stats_with_variant, statsText, variantName)
    return boldPart(full, variantName)
}

/** [text] avec la dernière occurrence de [part] en gras ; [text] tel quel si [part] n'y est pas. */
internal fun boldPart(text: String, part: String): AnnotatedString = buildAnnotatedString {
    val start = text.lastIndexOf(part)
    if (start < 0 || part.isEmpty()) {
        append(text)
    } else {
        append(text.substring(0, start))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) }
        append(text.substring(start + part.length))
    }
}

/** Une ligne d'avertissement (maquette, écran 4) : l'icône d'alerte et le texte, en orange (celui du D+). */
@Composable
private fun DifficultWarningLine(warning: DifficultWarning) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        Icon(
            Icons.Default.Warning,
            contentDescription = stringResource(R.string.route_difficult_marker_description),
            tint = GainIconColor,
            modifier = Modifier.size(18.dp),
        )
        Text(
            stringResource(
                R.string.route_difficult_warning,
                warning.legNumber,
                formatGroupedInt(warning.meters),
                difficultTrailText(context, warning.sac),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = GainIconColor,
        )
    }
}

/** Le choix du suivi : « Trace » à gauche, « Sentiers » à droite, construit comme JournalViewModeSelector. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RevecLevelSelector(choice: RevecLevelChoice, onSelect: (RevecLevel) -> Unit, modifier: Modifier = Modifier) {
    val order = listOf(RevecLevel.CLOSE, RevecLevel.TRAILS)
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        order.forEachIndexed { index, level ->
            SegmentedButton(
                selected = choice.shown == level,
                onClick = { if (choice.shown != level) onSelect(level) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = order.size),
                label = { Text(stringResource(level.labelRes())) },
            )
        }
    }
}

/** Lot I : le libellé d'un niveau de revectorisation au sélecteur. */
@StringRes
internal fun RevecLevel.labelRes(): Int = when (this) {
    RevecLevel.CLOSE -> R.string.revec_level_close
    RevecLevel.TRAILS -> R.string.revec_level_trails
}

/** Icône de la ligne d'un mode. */
internal fun modeIcon(mode: RouteEditMode): ImageVector? = when (mode) {
    RouteEditMode.None -> null
    is RouteEditMode.Insert -> Icons.Default.AddLocation
    is RouteEditMode.Move -> Icons.Default.OpenWith
}
