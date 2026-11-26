package com.bivouac.app.ui.gpximport

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.gpx.TrackStatsCalculator
import com.bivouac.app.data.model.BivouacPoint
import com.bivouac.app.data.model.DifficultPassage
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.Segment
import com.bivouac.app.data.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * RIC-23 (lot R3) : les passages difficiles d'un parcours ouvert en Planification : leurs repères, leur
 * kilomètre, la ligne de signal de la Synthèse et la liste de Détails (Robolectric pour les trois derniers).
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr-w411dp-h1000dp")
class PlanificationDifficultTest {

    @get:Rule
    val rule = createComposeRule()

    // 20 points sur un méridien, environ 111 m entre deux points : 2,1 km au total.
    private val points = (0 until 20).map { TrackPoint(45.0 + it * 0.001, 6.0, 1000.0 + (it % 7) * 10.0, null) }
    private val stats = TrackStats(2100.0, 120.0, 100.0, 40)
    private val passages = listOf(
        DifficultPassage(3, 5, 4, 222.4),
        DifficultPassage(10, 12, 5, 55.0),
    )

    private fun track(withPassages: List<DifficultPassage>) = HikeTrack(name = "Tour", points = points, difficultPassages = withPassages)

    // --- Fonctions pures ---

    @Test
    fun oneMarkerPerPassageAtItsStartPointInTheOrderOfTheRoute() {
        val starts = difficultPassageStarts(track(passages))
        assertEquals(listOf(points[3], points[10]), starts)
        assertEquals(emptyList<TrackPoint>(), difficultPassageStarts(track(emptyList())))
    }

    @Test
    fun theKilometreIsTheCumulativeDistanceOfTheProfileAxisAtTheStartPointRoundedToOneDecimal() {
        val rows = difficultRows(track(passages))
        // L'axe du profil, la bulle du curseur et le total lisent la même série (RIC-265).
        val axis = TrackStatsCalculator.series(points).cumulativeDistanceMeters
        val expected = passages.map { com.bivouac.app.ui.components.formatKm1(axis[it.startIndex] / 1000.0) }
        assertEquals(expected, rows.map { it.kmText })
        assertEquals(listOf("0,3", "1,1"), rows.map { it.kmText })
        assertEquals(listOf(222, 55), rows.map { it.meters })
        assertEquals(listOf(4, 5), rows.map { it.sac })
    }

    @Test
    fun noPassageMeansNoRow() {
        assertEquals(emptyList<DifficultRow>(), difficultRows(track(emptyList())))
    }

    // --- Composition ---

    private fun setDetail(passages: List<DifficultPassage>, bivouacs: List<BivouacPoint> = emptyList()) = rule.setContent {
        MaterialTheme {
            ThreeStopPlanificationDetail(
                track = track(passages),
                stats = stats,
                bivouacPoints = bivouacs,
                elevationMarkerPoints = bivouacs,
                segments = if (bivouacs.isEmpty()) emptyList() else listOf(Segment(points.subList(0, 9), stats), Segment(points.subList(8, 20), stats)),
                dirty = false,
                isBanked = true,
                hasRouteAnchors = false,
                onEditRouteClick = {},
                onMakeEditableClick = {},
                onEstimateElevationClick = {},
                onCloseClick = {},
                onSaveClick = {},
                onRenameClick = {},
                onDuplicateClick = {},
                onReverseClick = {},
                onDeleteClick = {},
                onRemovePoint = {},
                onExportSegment = { _, _ -> },
                onExportTrack = {},
                onWeatherClick = {},
                onSheetTopMeasured = {},
            )
        }
    }

    private fun count(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size

    @Test
    fun theSignalLineShowsTheCountWithItsPlural() {
        setDetail(passages)
        rule.onNodeWithText("2 passages difficiles").assertExists()
        assertEquals("une seule ligne de signal", 1, count("2 passages difficiles"))
    }

    @Test
    fun theSignalLineIsSingularForOnePassage() {
        setDetail(passages.take(1))
        rule.onNodeWithText("1 passage difficile").assertExists()
    }

    @Test
    fun noPassageNoSignalAndNoDifficultListAndTheDetailsStopStaysGrayedWithoutBivouac() {
        setDetail(emptyList())
        assertEquals(0, count("passage"))
        assertEquals(0, count("Passages difficiles"))
        rule.onNodeWithText("Détails").assertIsNotEnabled()
    }

    @Test
    fun theDetailsStopIsActiveWithPassagesAndWithoutBivouac() {
        setDetail(passages)
        rule.onNodeWithText("Détails").assertIsEnabled()
    }

    @Test
    fun theSignalLineOpensTheDetails() {
        setDetail(passages)
        rule.onNodeWithText("2 passages difficiles").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Passages difficiles").assertExists()
    }

    @Test
    fun theListHoldsOneLinePerPassageInTheOrderOfTheRoute() {
        setDetail(passages)
        rule.onNodeWithText("Passages difficiles").assertExists()
        val first = rule.onNodeWithText("km 0,3 : 222 m de sentier difficile (T4)").fetchSemanticsNode().boundsInRoot.top
        val second = rule.onNodeWithText("km 1,1 : 55 m de sentier très difficile (T5)").fetchSemanticsNode().boundsInRoot.top
        assertTrue("dans l'ordre du parcours", first < second)
        assertEquals("aucun jour en préfixe", 0, count("Jour 1"))
    }

    @Test
    fun theListComesBeforeTheDaysTableWhenThereAreBivouacs() {
        setDetail(passages, listOf(BivouacPoint("b1", 8)))
        val last = rule.onNodeWithText("km 1,1 : 55 m de sentier très difficile (T5)").fetchSemanticsNode().boundsInRoot.top
        val day = rule.onNodeWithText("Jour 1").fetchSemanticsNode().boundsInRoot.top
        assertTrue("la liste avant le tableau des jours", last < day)
    }

    @Test
    fun withBivouacsAndNoPassageTheDaysTableIsAloneAsBefore() {
        setDetail(emptyList(), listOf(BivouacPoint("b1", 8)))
        rule.onNodeWithText("Jour 1").assertExists()
        assertEquals(0, count("Passages difficiles"))
        rule.onNodeWithText("Détails").assertIsEnabled()
    }
}
