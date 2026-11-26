package com.bivouac.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * Une branche d'un choix posé à l'utilisateur, sous forme de carte : icône, intitulé, et la phrase
 * qui dit ce que l'option fait vraiment. Partagé entre le choix d'univers (RIC-104) et le choix de
 * lecture d'un lot de fichiers (RIC-41) : ces deux dialogues posent la même sorte de question, et
 * les voir dans deux habillages différents était exactement le mélange de styles à éviter.
 *
 * Un bouton ordinaire ne convenait pas : ces options ont besoin d'une ligne d'explication sous leur
 * intitulé, et rien dans un libellé de bouton n'accueille une seconde ligne de registre différent.
 *
 * [recommended] met en avant le cas le plus fréquent sans l'imposer : les autres branches restent
 * au même niveau de lisibilité, seul le fond change.
 *
 * [enabled] à false grise la carte et la rend inerte, sans la retirer : RIC-108 s'en sert pour dire
 * qu'une branche existe mais ne s'applique pas ici, ce qu'une option absente ne dirait pas. Le
 * sous-titre reste alors le seul endroit qui explique pourquoi : l'appelant l'y met.
 */
@Composable
fun ChoiceOptionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    recommended: Boolean = false,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(14.dp)
    val background = if (recommended) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val borderColor =
        if (recommended) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val contentColor =
        if (recommended) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val subtitleColor =
        if (recommended) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant

    // 0.38 : l'opacité de contenu désactivé de Material 3, la même que celle d'un bouton grisé.
    val disabledAlpha = 0.38f
    val effectiveBorder = if (enabled) borderColor else borderColor.copy(alpha = disabledAlpha)
    val effectiveContent = if (enabled) contentColor else contentColor.copy(alpha = disabledAlpha)
    val effectiveSubtitle = if (enabled) subtitleColor else subtitleColor.copy(alpha = disabledAlpha)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(1.dp, effectiveBorder, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                // Un cran plus foncé que la surface porteuse, comme dans la maquette. Le cran
                // juste au-dessus est celui d'un AlertDialog : s'y aligner rendait le carré
                // indiscernable du fond, laissant l'icône flotter sans son support.
                .background(
                    if (recommended) {
                        Color.White.copy(alpha = 0.4f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    }.let { if (enabled) it else it.copy(alpha = disabledAlpha) },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = effectiveContent)
        }
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = effectiveContent)
            // RIC-23 : un sous-titre vide est omis (aucun appelant existant n'en passe un).
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = effectiveSubtitle,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}
