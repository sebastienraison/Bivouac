package com.bivouac.app.ui.gpximport

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bivouac.app.R
import com.bivouac.app.data.gpx.TrackStatsCalculator
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.ui.components.formatGroupedInt
import com.bivouac.app.ui.components.formatKm1
import com.bivouac.app.ui.route.DifficultLine
import com.bivouac.app.ui.route.difficultTrailText
import kotlin.math.roundToInt

/**
 * RIC-23 (lot R3) : les passages difficiles d'un parcours ouvert en Planification, lus sur
 * [HikeTrack.difficultPassages] (écrits au GPX depuis le lot R1a).
 */

/** Les points de début des passages de [track], dans l'ordre du parcours : de quoi poser un repère « ! » sur la carte. */
internal fun difficultPassageStarts(track: HikeTrack): List<TrackPoint> =
    track.difficultPassages.map { track.points[it.startIndex] }

/** Une ligne de la liste de Détails : le kilomètre de début (déjà écrit), la longueur arrondie au mètre et la cote SAC. */
internal data class DifficultRow(val kmText: String, val meters: Int, val sac: Int)

/**
 * Une ligne par passage de [track], dans l'ordre du parcours. Le kilomètre est la distance cumulée de la
 * série commune (celle du total, de l'axe du profil et de la bulle du curseur : parcours purement
 * géométrique, ni coupure ni jonction, RIC-265) au point de début, à une décimale, formatée comme la bulle.
 */
internal fun difficultRows(track: HikeTrack): List<DifficultRow> {
    if (track.difficultPassages.isEmpty()) return emptyList()
    val cumulative = TrackStatsCalculator.series(track.points).cumulativeDistanceMeters
    return track.difficultPassages.map {
        DifficultRow(formatKm1(cumulative[it.startIndex] / 1000.0), it.lengthMeters.roundToInt(), it.sac)
    }
}

/**
 * Le début de Détails quand le parcours a des passages (maquette, écrans 2 et 3) : le titre puis une ligne par
 * passage, chacune suivie d'un séparateur comme en création. Aucune ligne ne réagit au toucher.
 */
@Composable
internal fun PlanificationDifficultList(track: HikeTrack) {
    val rows = remember(track) { difficultRows(track) }
    if (rows.isEmpty()) return
    val context = LocalContext.current
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Text(
            stringResource(R.string.route_details_difficult_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        rows.forEach { row ->
            DifficultLine(
                stringResource(
                    R.string.planification_difficult_row,
                    row.kmText,
                    formatGroupedInt(row.meters),
                    difficultTrailText(context, row.sac),
                ),
            )
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
        }
    }
}
