package com.bivouac.app.ui.route

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddLocation
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TouchApp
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.bivouac.app.R
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.route.RevecLevelChoice
import com.bivouac.app.route.revec.RevecLevel
import com.bivouac.app.ui.components.GainIconColor
import com.bivouac.app.ui.components.StatsRows

/**
 * Lot L : le panneau du bas de l'écran de création, à la forme du tiroir de la Planification (couleur,
 * coins hauts de 28 dp, ombre vers le haut) mais sans poignée : il ne se tire pas. Il remplace la carte
 * de titre, le cartouche inversé et le bouton « Parcours terminé ».
 *
 * Ligne de titre (titre, disquette, annuler, croix), sous-titre (nombre de points), données du parcours
 * ([StatsRows], puis la mention « D+ partiel »), séparateur et une seule ligne de contexte ([contextLine]).
 * [stats] nul : ni sous-titre ni données. [onTopMeasured] reçoit l'ordonnée du haut du panneau dans la
 * fenêtre : le cadrage de la carte s'en sert.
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
) {
    Surface(
        modifier = modifier.fillMaxWidth().onGloballyPositioned { onTopMeasured(it.positionInRoot().y.toInt()) },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 10.dp,
    ) {
        Column(modifier = Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp)) {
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
                Text(
                    text = if (isLoop) {
                        stringResource(R.string.route_create_stats_loop, pointCount)
                    } else {
                        pluralStringResource(R.plurals.route_create_stats, pointCount, pointCount)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                StatsRows(stats)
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
                    ContextLine.Hint -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Default.TouchApp, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.route_create_hint), style = MaterialTheme.typography.bodyMedium)
                    }
                    ContextLine.None -> Unit
                }
            }
        }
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
