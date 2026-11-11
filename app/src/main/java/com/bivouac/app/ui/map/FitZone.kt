package com.bivouac.app.ui.map

import kotlin.math.log2
import kotlin.math.max

/**
 * RIC-23, lot N : le calcul de la correction de cadrage de [fitToTrack], en pixels, sans osmdroid.
 *
 * Zone utile = de [topInsetPx] (couvert en haut, par exemple la barre d'état) à [visibleHeightPx]
 * (haut du tiroir ou du panneau), mesurées depuis le haut de la vue de hauteur [viewHeightPx].
 */
internal data class FitAdjustment(
    /** Ajout au niveau de zoom, négatif ou nul : on ne zoome jamais plus que l'ajustement d'osmdroid. */
    val zoomDelta: Double,
    /** Ordonnée, dans la vue après l'ajustement d'osmdroid et le dézoom, du point qui doit devenir le centre ; égale à `viewHeightPx / 2` s'il n'y a rien à décaler. */
    val recenterYPx: Int,
)

/**
 * [trackHeightPx] : hauteur à l'écran de la boîte du tracé juste après `zoomToBoundingBox` (marge [borderPx]
 * déjà appliquée par osmdroid, qui centre le tracé à `viewHeightPx / 2`).
 *
 * Étape 1 : si le tracé dépasse la hauteur disponible (zone utile moins la marge en haut et en bas), dézoom
 * du rapport exact. Étape 2 : centre du tracé au milieu de la zone, C = (topInsetPx + bas) / 2. Le tracé
 * étant à H / 2, recentrer la carte sur le point situé à H - C le fait arriver à C. Pour `topInsetPx = 0`,
 * c'est l'ancien H / 2 + (H - V) / 2.
 */
internal fun fitAdjustment(
    viewHeightPx: Int,
    topInsetPx: Int,
    visibleHeightPx: Int,
    borderPx: Int,
    trackHeightPx: Double,
): FitAdjustment {
    val bottom = visibleHeightPx.coerceAtMost(viewHeightPx)
    val top = topInsetPx.coerceIn(0, bottom)
    val available = bottom - top - 2 * borderPx
    val zoomDelta = if (available > 0 && trackHeightPx > available) log2(available / trackHeightPx) else 0.0
    // H - (top + V) / 2, en entiers, identique à l'ancien H / 2 + (H - V) / 2 quand top = 0.
    val recenterY = viewHeightPx / 2 + (viewHeightPx - bottom - top) / 2
    return FitAdjustment(zoomDelta, recenterY)
}

/**
 * Hauteur couverte en haut de la vue de carte par la barre d'état : son bas (`statusBarBottomPx`, en
 * coordonnées de la fenêtre) moins le haut de la vue (`mapTopPx`, mesuré de même). 0 si la carte
 * commence sous la barre.
 */
internal fun statusBarCoverPx(statusBarBottomPx: Int, mapTopPx: Int): Int = max(0, statusBarBottomPx - mapTopPx)
