package com.bivouac.app.ui.gpximport

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bivouac.app.R
import kotlin.math.roundToInt

/** Écart entre les deux boutons empilés. */
internal val BANK_FAB_SPACING = 8.dp

// Les ressorts du bouton étendu de Material 1.4.0 (schéma de mouvement standard, jetons
// StandardMotionTokens : fastSpatial 0,9 et 1400, fastEffects 1,0 et 3800). MaterialTheme.motionScheme
// est interne à Material 1.4.0 : on les recopie, pour garder la durée perçue d'avant.
private val FAST_SPATIAL_SPEC = spring<Float>(dampingRatio = 0.9f, stiffness = 1400f)
private val FAST_EFFECTS_SPEC = spring<Float>(dampingRatio = 1f, stiffness = 3800f)

/** Largeur d'un bouton flottant replié : un carré de la taille d'une icône ronde de Material (56 dp). */
private val FAB_COLLAPSED_WIDTH = 56.dp

// Mesures du contenu d'un bouton flottant étendu de Material : icône de 24 dp à 16 dp du bord, 12 dp
// entre l'icône et le texte, 20 dp après le texte.
private val FAB_START_PADDING = 16.dp
private val FAB_END_PADDING = 20.dp
private val FAB_ICON_TEXT_GAP = 12.dp

/**
 * RIC-23 (lot D) : la largeur commune des deux boutons à l'instant où l'animation est à [progress]
 * (0 = repliés, 1 = dépliés) : de la taille d'une icône ([collapsedPx]) à celle du plus large des
 * deux dépliés ([expandedPx]). Bornée à ces deux valeurs : un ressort qui dépasse un peu 1 ne fait
 * jamais déborder le bouton.
 */
internal fun commonFabWidthPx(collapsedPx: Int, expandedPx: Int, progress: Float): Int {
    val target = maxOf(expandedPx, collapsedPx)
    return (collapsedPx + (target - collapsedPx) * progress.coerceIn(0f, 1f)).roundToInt()
}

/**
 * Les deux boutons flottants de la banque, « Créer un parcours » au-dessus de « Ouvrir une trace ».
 *
 * Dépliés, ils ont la même largeur (celle du plus large). Cette largeur commune est animée ICI, en
 * une seule fois, de la taille d'une icône à celle du plus large, par les mêmes ressorts que ceux de
 * Material pour son bouton étendu (`fastSpatial`, et `fastEffects` pour le texte). Avant, la
 * largeur commune venait de la colonne (`IntrinsicSize.Max` puis `fillMaxWidth`) et n'était pas
 * animée : seul le texte l'était, et le bouton, resté à mi-largeur, sautait à la taille de l'icône
 * (recette S22 du 07/11). Ici le texte ne rétrécit pas, il est rogné par la forme du bouton à mesure
 * que la largeur diminue, et s'efface en même temps.
 *
 * Chaque bouton est un [FloatingActionButton] de Material, dont seul le contenu (les trois
 * éléments d'un bouton étendu) est reproduit : icône, écart, texte.
 */
@Composable
internal fun BankFloatingButtons(
    expanded: Boolean,
    onCreateRouteClick: () -> Unit,
    onOpenClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val target = if (expanded) 1f else 0f
    val widthProgress by animateFloatAsState(target, FAST_SPATIAL_SPEC, label = "bankFabWidth")
    val textAlpha by animateFloatAsState(target, FAST_EFFECTS_SPEC, label = "bankFabText")
    CommonWidthColumn(progress = { widthProgress }, spacing = BANK_FAB_SPACING, modifier = modifier) {
        BankFab(
            label = stringResource(R.string.route_create_button),
            icon = Icons.Default.AddLocationAlt,
            textAlpha = { textAlpha },
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            onClick = onCreateRouteClick,
        )
        BankFab(
            label = stringResource(R.string.gpximport_open_track_button),
            icon = Icons.Default.Add,
            textAlpha = { textAlpha },
            containerColor = FloatingActionButtonDefaults.containerColor,
            contentColor = contentColorFor(FloatingActionButtonDefaults.containerColor),
            onClick = onOpenClick,
        )
    }
}

@Composable
private fun BankFab(
    label: String,
    icon: ImageVector,
    textAlpha: () -> Float,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    FloatingActionButton(
        onClick = onClick,
        shape = FloatingActionButtonDefaults.extendedFabShape,
        containerColor = containerColor,
        contentColor = contentColor,
    ) {
        // Largeur naturelle du contenu, calé au bord de départ : le bouton, plus étroit, le rogne.
        // Le texte reste dans l'arbre d'accessibilité même invisible : le bouton replié garde son nom.
        Row(
            modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true).padding(start = FAB_START_PADDING, end = FAB_END_PADDING),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(FAB_ICON_TEXT_GAP))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.graphicsLayer { alpha = textAlpha() },
            )
        }
    }
}

/**
 * Une colonne dont la largeur est celle de tous ses enfants : de [FAB_COLLAPSED_WIDTH] à la largeur
 * naturelle du plus large, selon [progress]. [progress] est lu à la mesure, pas à la composition :
 * l'animation ne recompose rien, elle remesure seulement. Enfants alignés au bord de fin, écart
 * [spacing].
 */
@Composable
private fun CommonWidthColumn(
    progress: () -> Float,
    spacing: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val collapsed = FAB_COLLAPSED_WIDTH.roundToPx()
        val expanded = measurables.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: collapsed
        val width = commonFabWidthPx(collapsed, expanded, progress()).coerceAtMost(constraints.maxWidth)
        val placeables = measurables.map { it.measure(Constraints.fixedWidth(width)) }
        val gap = spacing.roundToPx()
        val height = placeables.sumOf { it.height } + gap * (placeables.size - 1).coerceAtLeast(0)
        layout(width, height) {
            var y = 0
            for (placeable in placeables) {
                placeable.placeRelative(0, y)
                y += placeable.height + gap
            }
        }
    }
}
