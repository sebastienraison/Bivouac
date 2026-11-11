package com.bivouac.app.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log2

/** RIC-23, lot N : la correction de cadrage, en pixels, et la hauteur couverte par la barre d'état. */
class FitZoneTest {

    // Formule d'avant le lot N, recopiée telle quelle : H / 2 + (H - V) / 2 et dézoom exact.
    private fun oldRecenterY(h: Int, v: Int): Int? {
        val hidden = h - v.coerceAtMost(h)
        return if (hidden > 0) h / 2 + hidden / 2 else null
    }

    private fun oldZoomDelta(h: Int, v: Int, border: Int, trackH: Double): Double {
        val available = v.coerceAtMost(h) - 2 * border
        return if (available > 0 && trackH > available) log2(available.toDouble() / trackH) else 0.0
    }

    @Test
    fun withoutTopInsetItGivesExactlyTheOldValues() {
        for (h in listOf(2400, 2401, 1080)) for (v in listOf(1900, 1901, 1500, 2400, Int.MAX_VALUE)) {
            for (trackH in listOf(500.0, 1700.0, 2300.0)) {
                val a = fitAdjustment(h, 0, v, 54, trackH)
                assertEquals(oldRecenterY(h, v) ?: (h / 2), a.recenterYPx)
                assertEquals(oldZoomDelta(h, v, 54, trackH), a.zoomDelta, 0.0)
            }
        }
    }

    @Test
    fun trackFitsBetweenTheBarAndThePanelWithTheMarginOnBothSides() {
        val h = 2400
        val top = 100
        val v = 1800
        val border = 54
        // Tracé trop haut : il remplit exactement la zone moins deux marges, centré dans la zone.
        val trackH = 2200.0
        val a = fitAdjustment(h, top, v, border, trackH)
        val renderedH = trackH * Math.pow(2.0, a.zoomDelta)
        assertEquals((v - top - 2 * border).toDouble(), renderedH, 1e-9)
        // Après recentrage, le centre du tracé (à h / 2 avant) arrive au milieu de la zone.
        val centerAfter = h / 2 - (a.recenterYPx - h / 2)
        assertEquals((top + v) / 2, centerAfter)
        assertTrue(centerAfter - renderedH / 2 >= top + border - 1e-9)
        assertTrue(centerAfter + renderedH / 2 <= v - border + 1e-9)
    }

    @Test
    fun aTrackSmallerThanTheZoneIsNotZoomedOut() {
        val a = fitAdjustment(2400, 100, 1800, 54, 900.0)
        assertEquals(0.0, a.zoomDelta, 0.0)
        // Il est tout de même centré dans la zone, 950 au lieu de 1200.
        assertEquals(2400 / 2 - (a.recenterYPx - 2400 / 2), 950)
    }

    @Test
    fun anInsetLargerThanTheZoneDoesNotZoom() {
        val a = fitAdjustment(2400, 3000, 1800, 54, 1000.0)
        assertEquals(0.0, a.zoomDelta, 0.0)
    }

    @Test
    fun statusBarCoverIsTheBarBottomMinusTheMapTop() {
        assertEquals(96, statusBarCoverPx(statusBarBottomPx = 96, mapTopPx = 0))
        assertEquals(46, statusBarCoverPx(statusBarBottomPx = 96, mapTopPx = 50))
    }

    @Test
    fun aMapStartingBelowTheBarIsNotCovered() {
        assertEquals(0, statusBarCoverPx(statusBarBottomPx = 96, mapTopPx = 96))
        assertEquals(0, statusBarCoverPx(statusBarBottomPx = 96, mapTopPx = 300))
    }
}
