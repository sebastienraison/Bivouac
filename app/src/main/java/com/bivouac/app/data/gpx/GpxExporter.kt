package com.bivouac.app.data.gpx

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.bivouac.app.R
import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.RouteAnchor
import com.bivouac.app.data.model.TrackPoint
import java.io.File

object GpxExporter {

    /**
     * Writes the segment to a cache file and returns a chooser intent to open it in another app.
     *
     * ACTION_VIEW (rather than ACTION_SEND) so the chooser only lists apps that actually declare
     * being able to open this file type, instead of every generic share target (Bluetooth, Drive,
     * messaging apps...) that accepts arbitrary content.
     *
     * RIC-23 : [anchors] (points d'appui) seulement pour l'export de la trace entière ; l'export
     * d'un seul jour n'en porte pas.
     *
     * RIC-23 (lot F2) : [elevationEstimated] (altitudes Copernicus) ajoute la licence au GPX, pour la
     * trace entière comme pour un jour : les altitudes de ce jour viennent du même modèle.
     *
     * RIC-258 (lot R1a) : [difficultPassages] (indices dans [points]) seulement pour l'export de la trace
     * entière, comme [anchors] ; un jour n'en porte pas.
     */
    fun openIntent(
        context: Context,
        points: List<TrackPoint>,
        name: String,
        anchors: List<RouteAnchor>? = null,
        elevationEstimated: Boolean = false,
        difficultPassages: List<DifficultPassage> = emptyList(),
    ): Intent {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(exportsDir, GpxWriter.suggestedFileName(name))
        file.writeText(GpxWriter.write(points, name, anchors, elevationEstimated, difficultPassages))

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/gpx+xml")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(viewIntent, context.getString(R.string.gpximport_export_chooser_title))
    }
}
