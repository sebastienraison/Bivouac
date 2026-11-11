package com.bivouac.app.ui.gpximport

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.bivouac.app.R
import kotlin.math.roundToInt

/** Hauteur du bouton flottant et des pastilles du menu. */
private val BANK_FAB_HEIGHT = 56.dp

/** Écart entre les pastilles du menu, et entre la pile de pastilles et le bouton. */
private val BANK_MENU_SPACING = 8.dp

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

// Pastille d'action du menu : icône à 16 dp du bord, 8 dp entre l'icône et le texte, 20 dp après.
private val CHIP_START_PADDING = 16.dp
private val CHIP_END_PADDING = 20.dp
private val CHIP_ICON_TEXT_GAP = 8.dp

/**
 * RIC-23 (lot D) : la largeur du bouton à l'instant où l'animation est à [progress] (0 = replié,
 * 1 = déplié) : de la taille d'une icône ([collapsedPx]) à celle du bouton déplié ([expandedPx]).
 * Bornée à ces deux valeurs : un ressort qui dépasse un peu 1 ne fait jamais déborder le bouton.
 */
internal fun commonFabWidthPx(collapsedPx: Int, expandedPx: Int, progress: Float): Int {
    val target = maxOf(expandedPx, collapsedPx)
    return (collapsedPx + (target - collapsedPx) * progress.coerceIn(0f, 1f)).roundToInt()
}

/**
 * RIC-23 (lot N3) : l'unique bouton flottant de la banque, « Charger ou créer un parcours » sur deux
 * lignes, et le menu qu'il ouvre : « Charger un parcours » puis « Créer un parcours », au-dessus du
 * bouton, alignées à droite. Menu ouvert, le bouton devient une croix ronde. Fermer le menu : choisir
 * une action, la croix, un toucher ailleurs (sans voile visible, et sans que le toucher atteigne la
 * carte ou la liste) ou le retour arrière. L'état ouvert ou fermé est local, il ne survit pas à la
 * rotation.
 *
 * À poser dans une boîte qui occupe tout l'écran : ce composable la remplit pour porter le fond
 * transparent qui capte le toucher ailleurs, et ancre le bouton en bas à droite. Il est transparent au
 * toucher tant que le menu est fermé.
 *
 * Largeur animée (lot D) : de la taille d'une icône à celle du bouton déplié, par les mêmes ressorts
 * que ceux de Material pour son bouton étendu (`fastSpatial`, et `fastEffects` pour le texte). Le
 * texte ne rétrécit pas, il est rogné par la forme du bouton à mesure que la largeur diminue, et
 * s'efface en même temps.
 */
@Composable
internal fun BankFloatingButtons(
    expanded: Boolean,
    onCreateRouteClick: () -> Unit,
    onOpenClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = menuOpen) { menuOpen = false }
    Box(modifier = modifier.fillMaxSize()) {
        if (menuOpen) {
            // Fond invisible : un toucher ailleurs ferme le menu et ne va pas plus loin.
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { menuOpen = false } },
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(BANK_MENU_SPACING),
        ) {
            if (menuOpen) {
                MenuChip(
                    label = stringResource(R.string.gpximport_open_track_button),
                    icon = Icons.Default.FolderOpen,
                    onClick = {
                        menuOpen = false
                        onOpenClick()
                    },
                )
                MenuChip(
                    label = stringResource(R.string.route_create_button),
                    icon = Icons.Default.AddLocationAlt,
                    onClick = {
                        menuOpen = false
                        onCreateRouteClick()
                    },
                )
                FloatingActionButton(
                    onClick = { menuOpen = false },
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close_description))
                }
            } else {
                MainFab(expanded = expanded, onClick = { menuOpen = true })
            }
        }
    }
}

/** Le bouton au repos : « + » et libellé sur deux lignes, ou « + » rond une fois replié. */
@Composable
private fun MainFab(expanded: Boolean, onClick: () -> Unit) {
    val target = if (expanded) 1f else 0f
    val widthProgress by animateFloatAsState(target, FAST_SPATIAL_SPEC, label = "bankFabWidth")
    val textAlpha by animateFloatAsState(target, FAST_EFFECTS_SPEC, label = "bankFabText")
    FloatingActionButton(
        onClick = onClick,
        // La largeur est lue à la mesure, pas à la composition : l'animation ne recompose rien.
        modifier = Modifier.layout { measurable, constraints ->
            val collapsed = FAB_COLLAPSED_WIDTH.roundToPx()
            val full = measurable.maxIntrinsicWidth(Constraints.Infinity)
            val width = commonFabWidthPx(collapsed, full, widthProgress).coerceAtMost(constraints.maxWidth)
            val placeable = measurable.measure(Constraints.fixedWidth(width))
            layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
        },
        shape = FloatingActionButtonDefaults.extendedFabShape,
        containerColor = FloatingActionButtonDefaults.containerColor,
        contentColor = contentColorFor(FloatingActionButtonDefaults.containerColor),
    ) {
        // Largeur naturelle du contenu, calé au bord de départ : le bouton, plus étroit, le rogne.
        // Le texte reste dans l'arbre d'accessibilité même invisible : le bouton replié garde son nom.
        Row(
            modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true).padding(start = FAB_START_PADDING, end = FAB_END_PADDING),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(FAB_ICON_TEXT_GAP))
            Text(
                text = stringResource(R.string.gpximport_bank_fab_label),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                softWrap = false,
                modifier = Modifier.graphicsLayer { alpha = textAlpha },
            )
        }
    }
}

/** Une action du menu : pastille de 56 dp de haut, entièrement arrondie, de largeur naturelle. */
@Composable
private fun MenuChip(label: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.height(BANK_FAB_HEIGHT).padding(start = CHIP_START_PADDING, end = CHIP_END_PADDING),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(CHIP_ICON_TEXT_GAP))
            Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
