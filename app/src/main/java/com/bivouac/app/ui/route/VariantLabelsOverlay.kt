package com.bivouac.app.ui.route

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Typeface
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import com.bivouac.app.R
import com.bivouac.app.ui.components.formatGroupedInt
import com.bivouac.app.ui.components.formatKm1
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/** Le gain d'un autre itinéraire, tel qu'il s'écrit : « 0,3 km de moins », « 200 m de D+ en moins », « 0,8 km de balisé en plus »... */
internal fun variantGainText(context: Context, gain: VariantGain): String = when (gain) {
    is VariantGain.LessLength -> context.getString(R.string.route_variant_less_length, formatKm1(gain.tenthsKm / 10.0))
    is VariantGain.LessAscent -> context.getString(R.string.route_variant_less_gain, formatGroupedInt(gain.meters))
    is VariantGain.MoreMarked -> context.getString(R.string.route_variant_more_marked, formatKm1(gain.tenthsKm / 10.0))
    is VariantGain.LessRoad -> context.getString(R.string.route_variant_less_road, formatKm1(gain.tenthsKm / 10.0))
}

/** L'inconvénient seul, sans « mais » : « par un sentier difficile (T4) », « 200 m de D+ en plus »... */
internal fun variantCostText(context: Context, cost: VariantCost): String = when (cost) {
    is VariantCost.Difficult -> context.getString(R.string.route_variant_via_difficult, difficultTrailText(context, cost.sac))
    is VariantCost.MoreLength -> context.getString(R.string.route_variant_more_length, formatKm1(cost.tenthsKm / 10.0))
    is VariantCost.MoreAscent -> context.getString(R.string.route_variant_more_gain, formatGroupedInt(cost.meters))
    is VariantCost.MoreRoad -> context.getString(R.string.route_variant_more_road, formatKm1(cost.tenthsKm / 10.0))
    is VariantCost.LessMarked -> context.getString(R.string.route_variant_less_marked, formatKm1(cost.tenthsKm / 10.0))
}

/** L'inconvénient d'une étiquette : « mais 200 m de D+ en plus ». */
internal fun variantButText(context: Context, cost: VariantCost): String =
    context.getString(R.string.route_variant_but, variantCostText(context, cost))

/**
 * Le complément d'une ligne de la fenêtre du tronçon : le gain et l'inconvénient joints par
 * `route_variant_gain_and_cost`, l'un des deux seul s'il n'y a que lui, null sinon.
 */
internal fun variantNoteLine(context: Context, note: VariantNote): String? {
    val gain = note.gain?.let { variantGainText(context, it) }
    val but = note.cost?.let { variantButText(context, it) }
    return when {
        gain != null && but != null -> context.getString(R.string.route_variant_gain_and_cost, gain, but)
        else -> gain ?: but
    }
}

/** Le texte d'une cote 4 ou plus seule : « sentier difficile (T4) » ou « sentier très difficile (T5) » (la ligne d'avertissement du panneau). */
internal fun difficultTrailText(context: Context, sac: Int): String =
    context.getString(if (sac >= 5) R.string.route_very_difficult_trail else R.string.route_difficult_trail, sac)

/**
 * Ce qui s'écrit sur une étiquette : deux lignes au plus, la couleur de sa pastille et sa description
 * d'accessibilité. [first] (en gras) est le gain, ou le nom de l'itinéraire quand aucun gain ne s'écrit ;
 * [second] est l'inconvénient (« mais … »).
 */
internal data class VariantLabelText(
    val first: String,
    val second: String?,
    val difficult: Boolean,
    val description: String,
    @ColorInt val dotColor: Int,
)

internal fun variantLabelText(context: Context, label: VariantLabel): VariantLabelText {
    val name = context.getString(label.variant.nameRes())
    return VariantLabelText(
        first = label.note.gain?.let { variantGainText(context, it) } ?: name,
        second = label.note.cost?.let { variantButText(context, it) },
        difficult = label.note.cost is VariantCost.Difficult,
        description = context.getString(R.string.route_variant_take_description, name),
        dotColor = ContextCompat.getColor(context, label.variant.colorRes()),
    )
}

/**
 * RIC-258 (lots R2 et R2b) : les étiquettes des autres itinéraires, peintes au-dessus des tracés. Un Overlay qui
 * ne dessine que : les touchers sont tous résolus par l'overlay d'événements de l'écran, ajouté après
 * lui, qui interroge [targets] (les rectangles du dernier dessin) avant de poser un point.
 *
 * Positions recalculées à chaque dessin (le zoom et le défilement les changent) : le point d'accroche
 * projeté, la taille du texte mesurée, puis [VariantLabelLayout.stack] pour que deux étiquettes ne se
 * recouvrent pas. Rien n'est mis en cache d'un dessin à l'autre, hors les rectangles du dernier.
 */
internal class VariantLabelsOverlay(
    context: Context,
    private val labels: List<VariantLabel>,
) : Overlay() {
    private val density = context.resources.displayMetrics.density
    private val texts = labels.map { variantLabelText(context, it) }
    private val alertIcon = ContextCompat.getDrawable(context, R.drawable.ic_route_alert)?.mutate()

    private val firstPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.route_variant_label_text)
        textSize = 12f * density
        typeface = Typeface.DEFAULT_BOLD
    }
    private val secondPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.route_variant_label_text_secondary)
        textSize = 11f * density
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.route_variant_label_fill)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val normalBorder = ContextCompat.getColor(context, R.color.route_variant_label_border)
    private val alertBorder = ContextCompat.getColor(context, R.color.route_alert)

    private val padH = 10f * density
    private val padV = 6f * density
    private val lineGap = 2f * density
    private val iconSize = 12f * density
    private val iconGap = 4f * density

    // Lot R2b : la pastille de la couleur de l'itinéraire, en tête de la première ligne ; la seconde ligne s'aligne sur le texte.
    private val dotRadius = 5f * density
    private val dotGap = 6f * density
    private val textIndent = 2 * dotRadius + dotGap
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    /** Les étiquettes telles que le dernier dessin les a posées, dans l'ordre de dessin ; vide avant. */
    var targets: List<LabelTarget> = emptyList()
        private set

    /** Les textes d'accessibilité, un par élément de [targets]. */
    val descriptions: List<String> get() = texts.map { it.description }

    private fun secondLineWidth(index: Int): Float {
        val second = texts[index].second ?: return 0f
        return secondPaint.measureText(second) + if (texts[index].difficult) iconSize + iconGap else 0f
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow || labels.isEmpty()) return
        val point = Point()
        val firstHeight = firstPaint.fontMetrics.let { it.descent - it.ascent }
        val secondHeight = secondPaint.fontMetrics.let { it.descent - it.ascent }
        val anchors = labels.mapIndexed { i, label ->
            mapView.projection.toPixels(GeoPoint(label.anchor.latitude, label.anchor.longitude), point)
            val width = textIndent + maxOf(firstPaint.measureText(texts[i].first), secondLineWidth(i)) + 2 * padH
            val height = 2 * padV + firstHeight + if (texts[i].second != null) lineGap + secondHeight else 0f
            VariantLabelLayout.Anchor(point.x.toFloat(), point.y.toFloat(), width, height)
        }
        val boxes = VariantLabelLayout.stack(anchors, baseOffset = 8f * density, gap = 4f * density)
        targets = labels.mapIndexed { i, label -> LabelTarget(label.legIndex, label.variant, boxes[i]) }
        val radius = 12f * density
        labels.indices.forEach { i ->
            val box = boxes[i]
            val text = texts[i]
            canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, radius, radius, fillPaint)
            borderPaint.color = if (text.difficult) alertBorder else normalBorder
            borderPaint.strokeWidth = (if (text.difficult) 2f else 1f) * density
            canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, radius, radius, borderPaint)
            val baseline = box.top + padV - firstPaint.fontMetrics.ascent
            dotPaint.color = text.dotColor
            canvas.drawCircle(box.left + padH + dotRadius, box.top + padV + firstHeight / 2, dotRadius, dotPaint)
            canvas.drawText(text.first, box.left + padH + textIndent, baseline, firstPaint)
            val second = text.second
            if (second != null) {
                val secondTop = box.top + padV + firstHeight + lineGap
                var x = box.left + padH + textIndent
                if (text.difficult && alertIcon != null) {
                    val iconTop = (secondTop + (secondHeight - iconSize) / 2).toInt()
                    alertIcon.setBounds(x.toInt(), iconTop, (x + iconSize).toInt(), iconTop + iconSize.toInt())
                    alertIcon.draw(canvas)
                    x += iconSize + iconGap
                }
                canvas.drawText(second, x, secondTop - secondPaint.fontMetrics.ascent, secondPaint)
            }
        }
    }
}
