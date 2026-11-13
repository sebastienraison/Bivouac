package com.bivouac.app.ui.route

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bivouac.app.R
import com.bivouac.app.data.model.RouteVariant

/**
 * RIC-258 (lot R2b) : l'aide du choix d'un itinéraire (maquette, écran 7), un dialogue dans le style de ceux de
 * l'écran. Dans l'ordre : `route_help_disabled` en tête quand « Itinéraires proposés » vaut Aucun
 * ([proposalsDisabled]) ; `route_help_intro` ; la légende des quatre itinéraires (trait de couleur et nom) ;
 * `route_help_labels` ; une étiquette d'exemple dessinée comme sur la carte ; `route_help_actions` ;
 * `route_help_settings`. Le contenu défile (écrans petits), les boutons restent visibles : « OK » ferme,
 * « Ne plus afficher » ferme et retient le choix ([onDontShowAgain]).
 */
@Composable
internal fun RouteHelpDialog(
    proposalsDisabled: Boolean,
    onDismiss: () -> Unit,
    onDontShowAgain: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.route_help_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (proposalsDisabled) Text(stringResource(R.string.route_help_disabled), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.route_help_intro), style = MaterialTheme.typography.bodyMedium)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RouteVariant.entries.forEach { LegendRow(it) }
                }
                Text(stringResource(R.string.route_help_labels), style = MaterialTheme.typography.bodyMedium)
                HelpSampleLabel()
                Text(stringResource(R.string.route_help_actions), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.route_help_settings), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok_button)) }
        },
        dismissButton = {
            TextButton(onClick = onDontShowAgain) { Text(stringResource(R.string.route_help_dont_show)) }
        },
    )
}

/** Une ligne de la légende : le trait de la couleur de l'itinéraire et son nom. */
@Composable
private fun LegendRow(variant: RouteVariant) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .size(width = 28.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colorResource(variant.colorRes())),
        )
        Text(stringResource(variant.nameRes()), style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * L'étiquette d'exemple, dessinée comme celle de la carte (fond blanc, bord discret, pastille de la couleur de
 * l'itinéraire, première ligne en gras, seconde ligne plus petite) : Préférer le balisé, 0,8 km de balisé en plus,
 * mais 200 m de D+ en plus. Les valeurs se formatent comme celles des étiquettes ([variantGainText], [variantButText]).
 */
@Composable
private fun HelpSampleLabel() {
    val context = LocalContext.current
    val first = variantGainText(context, VariantGain.MoreMarked(8))
    val second = variantButText(context, VariantCost.MoreAscent(200))
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colorResource(R.color.route_variant_label_fill),
        border = BorderStroke(1.dp, colorResource(R.color.route_variant_label_border)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(colorResource(RouteVariant.MARKED.colorRes())),
            )
            Column {
                Text(
                    first,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = colorResource(R.color.route_variant_label_text),
                )
                Text(
                    second,
                    style = MaterialTheme.typography.labelMedium,
                    color = colorResource(R.color.route_variant_label_text_secondary),
                )
            }
        }
    }
}
