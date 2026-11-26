package com.bivouac.app.ui.route

import android.icu.text.ListFormatter
import android.view.Gravity
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocation
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Straight
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.bivouac.app.R
import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.route.BivouacRemovalNotice
import com.bivouac.app.route.LegMode
import com.bivouac.app.route.LegOthers
import com.bivouac.app.route.StraightLegElevation
import com.bivouac.app.ui.components.ChoiceOptionCard
import com.bivouac.app.ui.components.appLocale
import com.bivouac.app.ui.components.formatGroupedInt
import com.bivouac.app.ui.components.formatKm1
import com.bivouac.app.ui.components.GainIconColor
import java.util.Locale

/**
 * RIC-23 : pose la fenêtre en bas de l'écran, sous le tracé, comme sur la maquette : le tronçon
 * surligné reste visible au-dessus. À placer dans le contenu d'un AlertDialog.
 */
@Composable
private fun BottomAnchoredDialogEffect() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect {
        window?.setGravity(Gravity.BOTTOM)
    }
}

/** RIC-23 : en-tête de la fenêtre d'un tronçon : longueur, D+ et D-, même formatage que la Planification. */
@Composable
private fun legStatsLine(stats: TrackStats): String = stringResource(
    R.string.route_segment_stats,
    formatKm1(stats.distanceMeters / 1000),
    formatGroupedInt(stats.elevationGainMeters),
    formatGroupedInt(stats.elevationLossMeters),
)

/**
 * RIC-23 (lot F1, retouché au lot F2, Q134) : la mention sous la ligne de stats d'un tronçon droit.
 * Seule l'absence se marque : une altitude du modèle ne porte aucune mention. Null sinon.
 */
@StringRes
internal fun straightLegElevationText(elevation: StraightLegElevation?): Int? = when (elevation) {
    StraightLegElevation.MISSING -> R.string.route_segment_elevation_missing
    StraightLegElevation.MODEL, StraightLegElevation.UNIFORM_SLOPE, null -> null
}

/**
 * Fenêtre de l'appui long sur un tronçon (maquette, écrans 4 et 6).
 *
 * RIC-258 (lot R2) : un tronçon calculé par les sentiers liste ses quatre itinéraires ([variants], écran 5),
 * chacun avec un bouton radio, le retenu coché ; en choisir un le retient ([onRetain]) puis ferme la fenêtre ([onDismiss]).
 * [onShown] est appelé une fois à l'ouverture : c'est là que l'écran demande les autres itinéraires.
 * Sous un séparateur, les choix d'avant. Sans [variants] (tronçon droit, pas calculé), la fenêtre d'avant.
 */
@Composable
internal fun LegMenuDialog(
    legNumber: Int,
    mode: LegMode,
    stats: TrackStats?,
    elevation: StraightLegElevation?,
    onChangeMode: (LegMode) -> Unit,
    onInsert: () -> Unit,
    onDismiss: () -> Unit,
    variants: LegOthers? = null,
    calibration: SpeedCalibration = SpeedCalibration.DEFAULT,
    onRetain: (RouteVariant) -> Unit = {},
    onShown: () -> Unit = {},
) {
    LaunchedEffect(Unit) { onShown() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (mode == LegMode.STRAIGHT) {
                    stringResource(R.string.route_segment_straight_title, legNumber)
                } else {
                    stringResource(R.string.route_segment_title, legNumber)
                },
            )
        },
        text = {
            BottomAnchoredDialogEffect()
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Omise si le tronçon n'est pas calculé.
                if (stats != null) {
                    Text(
                        legStatsLine(stats),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Lot F1 : la marque « sans altitude » d'un tronçon droit ; rien sinon (Q134).
                straightLegElevationText(elevation)?.let { res ->
                    Text(
                        stringResource(res),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (mode == LegMode.TRAILS && variants != null) {
                    variantOptions(variants).forEach { option ->
                        VariantOptionRow(option, stats, calibration, variants.retained, onRetain, onDismiss)
                    }
                    HorizontalDivider()
                }
                if (mode == LegMode.STRAIGHT) {
                    ChoiceOptionCard(
                        icon = Icons.Default.Route,
                        title = stringResource(R.string.route_segment_follow_option),
                        subtitle = stringResource(R.string.route_segment_follow_option_detail),
                        onClick = { onChangeMode(LegMode.TRAILS) },
                    )
                } else {
                    ChoiceOptionCard(
                        icon = Icons.Default.Straight,
                        title = stringResource(R.string.route_segment_straight_option),
                        subtitle = stringResource(R.string.route_segment_straight_option_detail),
                        onClick = { onChangeMode(LegMode.STRAIGHT) },
                    )
                }
                ChoiceOptionCard(
                    icon = Icons.Default.AddLocation,
                    title = stringResource(R.string.route_segment_insert_option),
                    subtitle = stringResource(R.string.route_segment_insert_option_detail),
                    onClick = onInsert,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel_button)) }
        },
    )
}

/**
 * Une ligne de la fenêtre d'un tronçon : un bouton radio, le nom de l'itinéraire (suivi de l'icône
 * d'alerte pour une cote de 4 ou plus) et son sous-titre selon son état. Grisée et inerte quand elle
 * n'est pas sélectionnable (même tracé, en calcul, indisponible).
 */
@Composable
private fun VariantOptionRow(
    option: VariantOption,
    retainedStats: TrackStats?,
    calibration: SpeedCalibration,
    retained: RouteVariant,
    onRetain: (RouteVariant) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val state = option.state
    // Lot R2b : le gain et l'inconvénient de la fonction des étiquettes, au taux de la calibration active.
    val note = (state as? VariantOptionState.Ready)?.let {
        variantNote(
            it.assessment,
            retained,
            retainedStats?.let { stats -> ascentDeltaMeters(stats, it.assessment.stats(calibration)) },
            calibration.elevationGainPenaltyMetersPerKm,
        )
    }
    val subtitle = when (state) {
        VariantOptionState.Retained -> retainedStats?.let { legStatsLine(it) }.orEmpty()
        is VariantOptionState.Ready -> {
            val line = legStatsLine(state.assessment.stats(calibration))
            val complement = note?.let { variantNoteLine(context, it) }
            if (complement == null) line else stringResource(R.string.route_variant_option_detail, line, complement)
        }
        is VariantOptionState.SameTrack -> stringResource(R.string.route_variant_same_track, stringResource(state.sameAs.nameRes()))
        VariantOptionState.Computing -> stringResource(R.string.route_variant_computing)
        VariantOptionState.Unavailable -> stringResource(R.string.route_variant_unavailable)
    }
    val alert = note?.cost is VariantCost.Difficult
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (option.selectable) 1f else 0.38f)
            .selectable(
                selected = option.selected,
                enabled = option.selectable,
                role = Role.RadioButton,
                onClick = {
                    // Choisir un itinéraire le retient puis ferme la fenêtre ; le retenu, déjà coché, ferme seulement.
                    if (option.variant != retained) onRetain(option.variant)
                    onDismiss()
                },
            )
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(selected = option.selected, onClick = null, enabled = option.selectable)
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(option.variant.nameRes()), style = MaterialTheme.typography.bodyLarge)
                if (alert) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = stringResource(R.string.route_difficult_marker_description),
                        tint = GainIconColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Fenêtre de l'appui long sur un point (maquette, écran 7). */
@Composable
internal fun PointMenuDialog(
    pointNumber: Int,
    elevationMeters: Double?,
    deleteDetailApplies: Boolean,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.route_point_title, pointNumber)) },
        text = {
            BottomAnchoredDialogEffect()
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Omise si le point n'a pas d'altitude.
                if (elevationMeters != null) {
                    Text(
                        stringResource(R.string.route_point_altitude, formatGroupedInt(elevationMeters)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ChoiceOptionCard(
                    icon = Icons.Default.OpenWith,
                    title = stringResource(R.string.route_point_move_option),
                    subtitle = stringResource(R.string.route_point_move_option_detail),
                    onClick = onMove,
                )
                ChoiceOptionCard(
                    icon = Icons.Default.Delete,
                    title = stringResource(R.string.route_point_delete_option),
                    // Les « deux tronçons voisins » n'existent que pour un point intérieur.
                    subtitle = if (deleteDetailApplies) stringResource(R.string.route_point_delete_option_detail) else "",
                    onClick = onDelete,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel_button)) }
        },
    )
}

/**
 * Lot L : la croix ou le retour système avec quelque chose à perdre : le dialogue de fermeture de la
 * Planification (reproduit, pas extrait : le sien reste intact dans GpxImportScreen). « Enregistrer » en
 * confirmation seulement si [shape] le montre ; puis « Annuler » et « Ne pas enregistrer » en `error`.
 */
@Composable
internal fun QuitConfirmationDialog(
    shape: QuitDialogShape,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    onDiscard: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(shape.title)) },
        text = { Text(stringResource(shape.body)) },
        confirmButton = {
            if (shape.showSave) {
                TextButton(onClick = onSave) { Text(stringResource(R.string.common_save_button)) }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel_button)) }
                TextButton(onClick = onDiscard) {
                    Text(stringResource(R.string.journal_msg_discard_button), color = MaterialTheme.colorScheme.error)
                }
            }
        },
    )
}

/**
 * Mode modification (maquette, écran 3) : au moins un bivouac est à plus de 200 m du nouveau tracé.
 * Titre et corps au pluriel du nombre de bivouacs retirés, rangs formatés par la liste de la langue
 * courante ; la phrase des bivouacs gardés suit quand il en reste.
 */
@Composable
internal fun BivouacRemovedDialog(notice: BivouacRemovalNotice, onWrite: () -> Unit, onBack: () -> Unit) {
    val removed = notice.removedRanks.size
    val ranks = formatBivouacRanks(notice.removedRanks, appLocale())
    val body = buildString {
        append(pluralStringResource(R.plurals.route_edit_bivouac_removed_body, removed, ranks))
        if (notice.keptCount > 0) {
            append(' ')
            append(pluralStringResource(R.plurals.route_edit_bivouac_kept, notice.keptCount, notice.keptCount))
        }
    }
    AlertDialog(
        onDismissRequest = onBack,
        title = { Text(pluralStringResource(R.plurals.route_edit_bivouac_removed_title, removed, removed)) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onWrite) { Text(stringResource(R.string.common_save_button)) }
        },
        dismissButton = {
            TextButton(onClick = onBack) { Text(stringResource(R.string.route_edit_back_to_route)) }
        },
    )
}

/** Les rangs « 2 », « 3 » en une liste : « 2 et 3 », « 2, 3 et 4 » (l'anglais : « 2, 3, and 4 »). */
internal fun formatBivouacRanks(ranks: List<Int>, locale: Locale): String =
    ListFormatter.getInstance(locale).format(ranks.map { it.toString() })

/**
 * Message d'une opération longue en cours, refusé à l'enregistrement : même composant que
 * l'app emploie déjà pour ce message (dialogue à simple acquittement, comme le Journal).
 */
@Composable
internal fun OperationRefusalDialog(message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok_button)) }
        },
    )
}

/**
 * Les dialogues BRouter (maquette, écran 8). [onInstall] ouvre le magasin, [onOpenBRouter] ouvre
 * BRouter ; les deux sont lancés par l'appelant, qui retient qu'il part et rafraîchit au retour.
 */
@Composable
internal fun BRouterDialog(
    kind: BRouterDialogKind,
    onInstall: () -> Unit,
    onOpenBRouter: () -> Unit,
    onDismiss: () -> Unit,
) {
    val closeButton: @Composable () -> Unit = {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.route_brouter_close_button)) }
    }
    when (kind) {
        BRouterDialogKind.NotInstalled -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.route_brouter_not_installed_title)) },
            text = { Text(stringResource(R.string.route_brouter_not_installed_body)) },
            confirmButton = {
                TextButton(onClick = onInstall) { Text(stringResource(R.string.route_brouter_install_button)) }
            },
            dismissButton = closeButton,
        )
        BRouterDialogKind.NotReady -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.route_brouter_not_ready_title)) },
            text = { Text(stringResource(R.string.route_brouter_not_ready_body)) },
            confirmButton = {
                TextButton(onClick = onOpenBRouter) { Text(stringResource(R.string.route_brouter_open_button)) }
            },
            dismissButton = closeButton,
        )
        is BRouterDialogKind.MissingData -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.route_brouter_missing_data_title)) },
            text = { Text(boldTile(stringResource(R.string.route_brouter_missing_data_body, kind.tile), kind.tile)) },
            confirmButton = {
                TextButton(onClick = onOpenBRouter) { Text(stringResource(R.string.route_brouter_open_button)) }
            },
            dismissButton = closeButton,
        )
        is BRouterDialogKind.Error -> AlertDialog(
            onDismissRequest = onDismiss,
            text = { Text(stringResource(R.string.route_brouter_error, kind.message)) },
            confirmButton = closeButton,
        )
    }
}

/** Le nom du carré en gras dans la phrase, comme sur la maquette. */
private fun boldTile(text: String, tile: String): AnnotatedString = buildAnnotatedString {
    val start = text.indexOf(tile)
    if (start < 0 || tile.isEmpty()) {
        append(text)
    } else {
        append(text.substring(0, start))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(tile) }
        append(text.substring(start + tile.length))
    }
}
