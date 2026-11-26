package com.bivouac.app.ui.components

import android.util.Log
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.bivouac.app.R
import kotlinx.coroutines.CancellationException

/**
 * RIC-23 (lot D2) : l'échec d'une écriture que l'utilisateur a demandée (enregistrer, dupliquer,
 * renommer, modifier un parcours, détails d'une sortie, export GPX). Un seul message pour tous ces
 * gestes : titre `common_save_failed_title`, corps égal à [detail].
 *
 * [detail] est le message de l'exception, tel quel, sans traduction (souvent de l'anglais système,
 * par exemple « ENOSPC (No space left on device) »). Null quand l'exception n'a pas de message ou
 * qu'il est vide : le dialogue n'affiche alors que son titre.
 */
data class WriteFailure(val detail: String?) {
    companion object {
        fun of(error: Throwable): WriteFailure = WriteFailure(error.message?.takeIf { it.isNotBlank() })
    }
}

/**
 * Exécute [block], l'écriture demandée par l'utilisateur, et rend son résultat. Un échec est
 * journalisé (`Log.e` sous [tag], avec [what]) et rendu en [Result.failure], que l'appelant
 * transforme en [WriteFailure.of] : l'app ne plante pas. [CancellationException] n'est jamais un
 * échec d'écriture : elle est relancée, sans journal ni message. `inline` pour servir aussi bien
 * un geste synchrone (export GPX) qu'une coroutine (le [block] peut suspendre).
 */
inline fun <T> runWriting(tag: String, what: String, block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(tag, what, e)
        Result.failure(e)
    }

/** Le dialogue commun : titre fixe, détail brut en corps s'il y en a un, un seul bouton « OK ». */
@Composable
fun WriteFailureDialog(failure: WriteFailure, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.common_save_failed_title)) },
        text = failure.detail?.let { detail -> { Text(detail) } },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok_button)) }
        },
    )
}
