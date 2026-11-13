package com.bivouac.app.ui.route

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import com.bivouac.app.R
import com.bivouac.app.ui.components.formatKm1
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/** Un écart signé en kilomètres à une décimale : « +0,4 », « -0,3 » (le signe de la langue), « 0,0 » sans écart. */
internal fun formatSignedTenthsKm(tenthsKm: Int): String {
    val text = formatKm1(tenthsKm / 10.0)
    return if (tenthsKm > 0) "+$text" else text
}

/** Le texte d'un complément ([VariantDetail]) : « par un sentier difficile (T4) », « 0,9 km de route en moins »... */
internal fun variantDetailText(context: Context, detail: VariantDetail): String = when (detail) {
    is VariantDetail.Difficult -> context.getString(
        R.string.route_variant_via_difficult,
        context.getString(
            if (detail.sac >= 5) R.string.route_very_difficult_trail else R.string.route_difficult_trail,
            detail.sac,
        ),
    )
    is VariantDetail.LessRoad -> context.getString(R.string.route_variant_less_road, formatKm1(detail.tenthsKm / 10.0))
    is VariantDetail.MoreRoad -> context.getString(R.string.route_variant_more_road, formatKm1(detail.tenthsKm / 10.0))
    is VariantDetail.MoreMarked -> context.getString(R.string.route_variant_more_marked, formatKm1(detail.tenthsKm / 10.0))
    is VariantDetail.LessMarked -> context.getString(R.string.route_variant_less_marked, formatKm1(detail.tenthsKm / 10.0))
}

/** Le texte d'une cote 4 ou plus seule : « sentier difficile (T4) » ou « sentier très difficile (T5) » (la ligne d'avertissement du panneau). */
internal fun difficultTrailText(context: Context, sac: Int): String =
    context.getString(if (sac >= 5) R.string.route_very_difficult_trail else R.string.route_difficult_trail, sac)

/** Ce qui s'écrit sur une étiquette : deux lignes au plus, et sa description d'accessibilité. */
internal data class VariantLabelText(val first: String, val second: String?, val difficult: Boolean, val description: String)

internal fun variantLabelText(context: Context, label: VariantLabel): VariantLabelText {
    val name = context.getString(label.variant.nameRes())
    val first = label.lengthDeltaTenthsKm
        ?.let { context.getString(R.string.route_variant_label, name, formatSignedTenthsKm(it)) }
        ?: name
    return VariantLabelText(
        first = first,
        second = label.detail?.let { variantDetailText(context, it) },
        difficult = label.detail is VariantDetail.Difficult,
        description = context.getString(R.string.route_variant_take_description, name),
    )
}

/**
 * RIC-258 (lot R2) : les étiquettes des autres itinéraires, peintes au-dessus des tracés. Un Overlay qui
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
            val width = maxOf(firstPaint.measureText(texts[i].first), secondLineWidth(i)) + 2 * padH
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
            canvas.drawText(text.first, box.left + padH, baseline, firstPaint)
            val second = text.second
            if (second != null) {
                val secondTop = box.top + padV + firstHeight + lineGap
                var x = box.left + padH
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
