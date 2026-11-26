package com.bivouac.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.bivouac.app.R

/**
 * Le dialogue de nommage d'une trace : un champ de texte seul, « Annuler » et « Enregistrer ».
 * Extrait de GpxImportScreen (RIC-23) pour que l'écran de création de parcours nomme un parcours
 * avec exactement le même dialogue ; le comportement en Planification n'a pas changé.
 *
 * [suggestedName] n'est lu qu'à l'ouverture : le champ appartient ensuite à l'utilisateur.
 */
@Composable
fun TrackNameDialog(
    title: String,
    suggestedName: String,
    onConfirm: (name: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(suggestedName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                // RIC-176 : majuscule automatique en début de phrase, comme le champ de note du
                // journal ; un nom de trace est du texte libre, pas un identifiant.
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }) {
                Text(stringResource(R.string.common_save_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel_button)) }
        },
    )
}
