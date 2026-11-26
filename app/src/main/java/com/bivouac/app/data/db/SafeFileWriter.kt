package com.bivouac.app.data.db

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * RIC-23 (lot D2) : écriture sûre d'un fichier de la banque ou de la session de Planification.
 *
 * Le contenu est écrit dans un fichier temporaire du MÊME dossier (même système de fichiers, donc
 * renommage atomique), synchronisé sur le disque, puis renommé à la place du fichier d'origine. Une
 * écriture qui échoue (disque plein, erreur d'entrée-sortie, mort du processus) laisse donc
 * l'ancien fichier entier : avant, `writeText` le tronquait d'abord, et une trace déjà enregistrée
 * pouvait être perdue.
 *
 * Le temporaire porte un nom fixe, celui de la cible plus [TEMP_SUFFIX] : un orphelin (mort du
 * processus entre l'écriture et le renommage) est écrasé par l'écriture suivante de la même cible,
 * il ne peut donc pas s'accumuler au-delà d'un par cible. Aucun fichier de ce dossier n'est
 * découvert par énumération : la banque et la session passent toujours par le chemin d'une ligne
 * Room, qu'un temporaire ne porte jamais. La sauvegarde de l'app, elle, énumère le dossier et
 * écarte ces temporaires (voir [isTemporary]).
 */
object SafeFileWriter {

    const val TEMP_SUFFIX = ".tmp"

    fun tempFor(target: File): File = File(target.parentFile, target.name + TEMP_SUFFIX)

    fun isTemporary(file: File): Boolean = file.name.endsWith(TEMP_SUFFIX)

    fun writeText(target: File, text: String) {
        write(target) { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /**
     * Écrit par [body] dans le temporaire puis le renomme sur [target]. Toute exception, y compris
     * une annulation, supprime le temporaire et laisse [target] telle qu'elle était, puis est relancée.
     */
    fun write(target: File, body: (OutputStream) -> Unit) {
        val temp = tempFor(target)
        try {
            FileOutputStream(temp).use { out ->
                body(out)
                out.flush()
                out.fd.sync()
            }
            if (!temp.renameTo(target)) {
                // i18n-ok : détail technique remonté tel quel dans le message d'échec d'écriture
                // (RIC-23 lot D2), jamais traduit, comme les messages du système.
                throw IOException("Could not replace ${target.name}")
            }
        } catch (e: Throwable) {
            temp.delete()
            throw e
        }
    }
}
