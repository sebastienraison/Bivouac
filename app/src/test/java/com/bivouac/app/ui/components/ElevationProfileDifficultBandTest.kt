package com.bivouac.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** RIC-23 (lot R3) : l'étendue horizontale d'un passage difficile marqué sur le profil. */
class ElevationProfileDifficultBandTest {

    @Test
    fun aNarrowPassageIsWidenedToTheMinimumAndCentred() {
        // 1 px de large entre 100 et 101, minimum 12 px : centré sur 100,5.
        val (left, right) = difficultBandSpan(100f, 101f, 12f)
        assertEquals(94.5f, left, 0.0001f)
        assertEquals(106.5f, right, 0.0001f)
        assertEquals(12f, right - left, 0.0001f)
    }

    @Test
    fun aPassageOfZeroWidthIsAlsoWidened() {
        val (left, right) = difficultBandSpan(50f, 50f, 12f)
        assertEquals(44f, left, 0.0001f)
        assertEquals(56f, right, 0.0001f)
    }

    @Test
    fun aWiderPassageKeepsItsBounds() {
        assertEquals(100f to 140f, difficultBandSpan(100f, 140f, 12f))
    }

    @Test
    fun aPassageExactlyAtTheMinimumKeepsItsBounds() {
        assertEquals(100f to 112f, difficultBandSpan(100f, 112f, 12f))
    }

    @Test
    fun theMinimumWidthIsFourDp() {
        assertEquals(4f, DIFFICULT_BAND_MIN_WIDTH.value, 0f)
    }
}
