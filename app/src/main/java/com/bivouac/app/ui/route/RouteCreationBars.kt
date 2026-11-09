package com.bivouac.app.ui.route

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddLocation
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bivouac.app.R
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.route.revec.RevecLevel
import com.bivouac.app.route.revec.RevecSummaryLine
import com.bivouac.app.ui.components.formatGroupedInt
import com.bivouac.app.ui.components.formatKm1

/** Hauteur du bandeau du haut, marges comprises : sert à poser les contrôles et la mention de la couche. */
internal val RouteTopBarClearance = 72.dp

/**
 * Bandeau du haut (maquette) : croix, titre, ligne de chiffres, annuler. [stats] null : la ligne de
 * chiffres est absente (avant le premier total, Q47). Lot F1 : sous elle, « D+ partiel » quand
 * [missingElevationLegs] tronçons droits sont sans altitude (au moins un).
 */
@Composable
internal fun RouteTopBar(
    @StringRes title: Int,
    stats: TrackStats?,
    missingElevationLegs: Int,
    pointCount: Int,
    isLoop: Boolean,
    undoEnabled: Boolean,
    onQuit: () -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 3.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
            IconButton(onClick = onQuit) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.route_create_quit_description))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (stats != null) {
                    Text(
                        text = statsLine(stats, pointCount, isLoop),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (missingElevationLegs > 0) {
                        Text(
                            pluralStringResource(R.plurals.route_create_elevation_partial, missingElevationLegs, missingElevationLegs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            IconButton(onClick = onUndo, enabled = undoEnabled) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.route_create_undo_description))
            }
        }
    }
}

/** Distance, D+ et nombre de points (le pluriel), ou « boucle » quand elle est fermée. */
@Composable
private fun statsLine(stats: TrackStats, pointCount: Int, isLoop: Boolean): String {
    val km = formatKm1(stats.distanceMeters / 1000)
    val gain = formatGroupedInt(stats.elevationGainMeters)
    return if (isLoop) {
        stringResource(R.string.route_create_stats_loop, km, gain)
    } else {
        pluralStringResource(R.plurals.route_create_stats, pointCount, km, gain, pointCount)
    }
}

/**
 * Barre sombre du bas (maquette) : l'aide, ou le texte d'un mode avec « Annuler ». Lot J : [action] est
 * une icône à droite (à la place d'« Annuler »), de description [ActionIcon.description] ; [onCancel] reste
 * prioritaire s'il est donné.
 */
@Composable
internal fun RouteBottomBar(
    text: String,
    icon: ImageVector?,
    onCancel: (() -> Unit)?,
    modifier: Modifier = Modifier,
    action: ActionIcon? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (onCancel != null) {
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.common_cancel_button), color = MaterialTheme.colorScheme.inversePrimary)
                }
            } else if (action != null) {
                FilledIconButton(
                    onClick = action.onClick,
                    modifier = Modifier.size(40.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.inversePrimary,
                        contentColor = MaterialTheme.colorScheme.inverseSurface,
                    ),
                ) {
                    Icon(
                        action.icon,
                        contentDescription = stringResource(action.description),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

/** Lot J : une action à icône à droite de [RouteBottomBar]. */
internal class ActionIcon(val icon: ImageVector, @StringRes val description: Int, val onClick: () -> Unit)

/** Lot G2 : le texte du bilan du mode résultat, affiché dans la barre du bas. */
@Composable
internal fun revecSummaryText(summary: RevecSummaryLine): String = when (val message = revecSummaryMessage(summary)) {
    RevecSummaryMessage.None -> stringResource(R.string.revec_result_none)
    is RevecSummaryMessage.Straight ->
        pluralStringResource(R.plurals.revec_result_summary, message.count, message.count, formatGroupedInt(message.sharePercent))
}

/** Lot I : le libellé d'un niveau de revectorisation au sélecteur. */
@StringRes
internal fun RevecLevel.labelRes(): Int = when (this) {
    RevecLevel.CLOSE -> R.string.revec_level_close
    RevecLevel.TRAILS -> R.string.revec_level_trails
}

/** Lot J : le texte de la barre du bas quand deux niveaux existent : libellé du niveau affiché, puis le bilan. */
@Composable
internal fun revecLevelBarText(shown: RevecLevel, summary: RevecSummaryLine): String =
    stringResource(R.string.revec_level_summary, stringResource(shown.labelRes()), revecSummaryText(summary))

/** Icône du bandeau d'un mode. */
internal fun modeIcon(mode: RouteEditMode): ImageVector? = when (mode) {
    RouteEditMode.None -> null
    is RouteEditMode.Insert -> Icons.Default.AddLocation
    is RouteEditMode.Move -> Icons.Default.OpenWith
}

/**
 * Bouton flottant « Parcours terminé » (création) ou « Enregistrer » (modification), selon [label] ;
 * inactif (grisé, sans effet) selon [enabled].
 */
@Composable
internal fun RouteFinishButton(@StringRes label: Int, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val container = MaterialTheme.colorScheme.primaryContainer
    ExtendedFloatingActionButton(
        onClick = { if (enabled) onClick() },
        icon = { Icon(Icons.Default.Check, contentDescription = null) },
        text = { Text(stringResource(label)) },
        containerColor = if (enabled) container else container.copy(alpha = 0.38f),
        contentColor = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.38f),
        modifier = modifier.then(if (enabled) Modifier else Modifier.semantics { disabled() }),
    )
}
