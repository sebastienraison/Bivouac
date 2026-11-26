package com.bivouac.app.ui.route

import org.junit.Assert.assertEquals
import org.junit.Test

/** RIC-23 : résolution des touchers de la carte de création, en pixels, sans carte ni Compose. */
class RouteTouchResolverTest {

    private val tol = 24f * 2.5f // 24 dp à une densité de 2,5

    private fun p(x: Float, y: Float) = PixelPoint(x, y)

    // --- Appui court ---

    @Test
    fun shortPressOnAnEmptyMapPlacesAPoint() {
        assertEquals(ShortPressAction.ADD_POINT, RouteTouchResolver.shortPress(p(5f, 5f), emptyList(), false, tol))
    }

    @Test
    fun shortPressNearTheStartWithOnlyOnePointStillPlacesAPoint() {
        assertEquals(ShortPressAction.ADD_POINT, RouteTouchResolver.shortPress(p(101f, 100f), listOf(p(100f, 100f)), false, tol))
    }

    @Test
    fun shortPressNearTheStartFromTheThirdPointClosesTheLoop() {
        val points = listOf(p(100f, 100f), p(400f, 100f))
        assertEquals(ShortPressAction.CLOSE_LOOP, RouteTouchResolver.shortPress(p(100f + tol, 100f), points, false, tol))
        assertEquals("le seuil est inclus", ShortPressAction.CLOSE_LOOP, RouteTouchResolver.shortPress(p(100f, 100f + tol), points, false, tol))
    }

    @Test
    fun shortPressJustOutsideToleranceOfTheStartPlacesAPoint() {
        val points = listOf(p(100f, 100f), p(400f, 100f))
        assertEquals(ShortPressAction.ADD_POINT, RouteTouchResolver.shortPress(p(100f + tol + 1f, 100f), points, false, tol))
    }

    @Test
    fun shortPressNearAnotherPointThanTheStartJustPlacesAPoint() {
        val points = listOf(p(100f, 100f), p(400f, 100f), p(400f, 400f))
        assertEquals(ShortPressAction.ADD_POINT, RouteTouchResolver.shortPress(p(401f, 400f), points, false, tol))
    }

    @Test
    fun shortPressOnAClosedLoopDoesNothingEvenOnTheStart() {
        val loop = listOf(p(100f, 100f), p(400f, 100f), p(400f, 400f), p(100f, 100f))
        assertEquals(ShortPressAction.NOTHING, RouteTouchResolver.shortPress(p(100f, 100f), loop, true, tol))
        assertEquals(ShortPressAction.NOTHING, RouteTouchResolver.shortPress(p(900f, 900f), loop, true, tol))
    }

    // --- Appui long ---

    private val points = listOf(p(100f, 100f), p(400f, 100f), p(400f, 400f))

    // Tronçon 0 : droit de point 0 à point 1, tronçon 1 : droit de point 1 à point 2.
    private val legs = listOf(
        listOf(p(100f, 100f), p(250f, 130f), p(400f, 100f)),
        listOf(p(400f, 100f), p(400f, 400f)),
    )

    @Test
    fun longPressOnAPointSelectsTheNearestPoint() {
        assertEquals(LongPressTarget.Point(2), RouteTouchResolver.longPress(p(410f, 395f), points, legs, tol))
        assertEquals(LongPressTarget.Point(0), RouteTouchResolver.longPress(p(95f, 100f), points, legs, tol))
    }

    @Test
    fun aPointWinsOverALegThatPassesNextToIt() {
        // À 10 px du point 1, qui est aussi sur les deux tronçons.
        assertEquals(LongPressTarget.Point(1), RouteTouchResolver.longPress(p(400f, 110f), points, legs, tol))
    }

    @Test
    fun longPressOnALegSelectsTheNearestLegByItsGeometry() {
        // Sur le tronçon 0 au sommet intermédiaire de sa géométrie, loin du segment droit qui joint
        // ses deux points (y = 100).
        assertEquals(LongPressTarget.Leg(0), RouteTouchResolver.longPress(p(250f, 140f), points, legs, tol))
        assertEquals(LongPressTarget.Leg(1), RouteTouchResolver.longPress(p(410f, 250f), points, legs, tol))
    }

    @Test
    fun longPressOutsideEveryToleranceSelectsNothing() {
        assertEquals(LongPressTarget.None, RouteTouchResolver.longPress(p(700f, 700f), points, legs, tol))
        // Juste hors tolérance d'un tronçon.
        assertEquals(LongPressTarget.None, RouteTouchResolver.longPress(p(400f + tol + 1f, 250f), points, legs, tol))
    }

    @Test
    fun toleranceIsInclusiveForPointsAndLegs() {
        assertEquals(LongPressTarget.Point(0), RouteTouchResolver.longPress(p(100f - tol, 100f), points, legs, tol))
        assertEquals(LongPressTarget.Leg(1), RouteTouchResolver.longPress(p(400f + tol, 250f), points, legs, tol))
    }

    @Test
    fun longPressWithoutAnythingPlacedSelectsNothing() {
        assertEquals(LongPressTarget.None, RouteTouchResolver.longPress(p(1f, 1f), emptyList(), emptyList(), tol))
    }

    @Test
    fun aLegWithoutComputedGeometryFallsBackOnTheStraightSegment() {
        val straightLegs = listOf(listOf(p(100f, 100f), p(400f, 100f)))
        assertEquals(LongPressTarget.Leg(0), RouteTouchResolver.longPress(p(250f, 120f), points.take(2), straightLegs, tol))
    }

    @Test
    fun theStartOfALoopIsPointZeroNotTheClosingPoint() {
        val loop = listOf(p(100f, 100f), p(400f, 100f), p(400f, 400f), p(100f, 100f))
        assertEquals(LongPressTarget.Point(0), RouteTouchResolver.longPress(p(102f, 98f), loop, emptyList(), tol))
    }

    @Test
    fun theNearestLegWinsWhenTwoAreInTolerance() {
        val close = listOf(
            listOf(p(0f, 0f), p(100f, 0f)),
            listOf(p(0f, 30f), p(100f, 30f)),
        )
        assertEquals(LongPressTarget.Leg(1), RouteTouchResolver.longPress(p(50f, 20f), emptyList(), close, tol))
    }
}
