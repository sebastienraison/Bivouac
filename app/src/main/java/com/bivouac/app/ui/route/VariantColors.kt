package com.bivouac.app.ui.route

import android.content.Context
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import com.bivouac.app.R
import com.bivouac.app.data.model.RouteVariant

/*
 * RIC-258 (lot R2b) : la couleur de chaque itinéraire (tracés de la carte, pastille des étiquettes, légende de
 * l'aide, réglages). Les valeurs sont dans colors.xml ; ici, le choix de la ressource et l'estompage.
 */

/** La couleur (ressource) de l'itinéraire : celle de son tracé plein et de sa pastille. */
@ColorRes
internal fun RouteVariant.colorRes(): Int = when (this) {
    RouteVariant.CLASSIC -> R.color.route_variant_classic
    RouteVariant.MARKED -> R.color.route_variant_marked
    RouteVariant.AVOID_ROADS -> R.color.route_variant_avoid_roads
    RouteVariant.SHORTEST -> R.color.route_variant_shortest
}

/** Opacité du tracé non retenu : 38 % (0x61 sur 255). */
internal const val FADED_ALPHA = 0x61

/** [color] (ARGB) à l'opacité du tracé non retenu, ses composantes rouge, vert et bleu inchangées. */
@ColorInt
internal fun fadedColor(@ColorInt color: Int): Int = (color and 0x00FFFFFF) or (FADED_ALPHA shl 24)

/** La couleur du tracé non retenu de l'itinéraire [variant] : la sienne, à 38 % d'opacité. */
@ColorInt
internal fun fadedVariantColor(context: Context, variant: RouteVariant): Int =
    fadedColor(ContextCompat.getColor(context, variant.colorRes()))
