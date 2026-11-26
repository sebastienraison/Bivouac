package com.bivouac.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Point
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.DisplayMetrics
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import coil.load
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bivouac.app.R
import com.bivouac.app.data.db.LoggedTrackPhotoEntity
import com.bivouac.app.data.db.LoggedTrackPhotoStore
import com.bivouac.app.data.db.PhotoDisplayOrder
import com.bivouac.app.data.gpx.TrackAnalysisMapMapping
import com.bivouac.app.data.gpx.TrackGeometry
import com.bivouac.app.data.gpx.TrackStatsCalculator
import com.bivouac.app.data.gpx.TrackStatsParameters
import com.bivouac.app.data.model.AppLocale
import com.bivouac.app.data.model.BivouacPoint
import com.bivouac.app.data.model.DayJunctions
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.photo.PhotoAdjustments
import com.bivouac.app.data.photo.adjustedBy
import com.bivouac.app.data.photo.adjustments
import com.bivouac.app.data.prefs.SavedMapPosition
import com.bivouac.app.ui.components.formatGroupedInt
import com.bivouac.app.ui.components.formatKm1
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.infowindow.InfoWindow

// Already roughly France's geographic centroid: the empty-state view previously looked
// "centered on all of Europe" only because of the wide default zoom below, not the center point.
internal const val DEFAULT_CENTER_LAT = 46.6
internal const val DEFAULT_CENTER_LON = 2.5
// Tighter framing for a French locale; a generic wider view otherwise. A real per-country default
// isn't worth building before the app is actually localized (cf. i18n backlog item); a simple
// FR/non-FR split covers the only locale that matters today.
private const val DEFAULT_ZOOM_FRANCE = 6.3
private const val DEFAULT_ZOOM_WORLD = 5.5
internal const val MIN_ZOOM = 3.0
internal const val MAX_ZOOM = 19.0

// RIC-23 : le zoom d'ouverture par défaut, partagé avec l'écran de création de parcours.
internal fun defaultMapZoom(): Double =
    if (Locale.getDefault().country == "FR") DEFAULT_ZOOM_FRANCE else DEFAULT_ZOOM_WORLD

// Fraction of the shorter map-view side kept as empty margin around the track on auto-fit,
// so the track never touches the screen edges.
private const val FIT_MARGIN_RATIO = 0.05

// Two GPX points closer than this are considered the same physical spot, i.e. a loop hike.
private const val LOOP_THRESHOLD_METERS = 50.0

private const val SINGLE_POINT_SPAN_DEGREES = 0.01

// How close (in dp) a tap needs to land next to the track line to register as "add a point here".
internal const val TRACK_TAP_TOLERANCE_DP = 24f

// Flèches de direction sur les traces (BIV-46, plus limitées aux boucles depuis la retouche
// RIC-139, voir directionArrowsEligible).
//
// RIC-139 : l'espacement se mesure désormais À L'ÉCRAN et non plus en mètres de terrain. BIV-46
// posait une flèche tous les 2500 m, deux à quatre par trace, calculées une fois pour toutes :
// zoomé, ces deux à quatre flèches se retrouvaient hors du cadre et la trace n'en portait plus une
// seule. Une fraction de la largeur visible est la seule mesure qui garde la même densité de
// flèches à tous les zooms, parce que c'est celle que l'œil applique.
//
// RIC-139 (retouche recette) : 25 % (quatre flèches par largeur d'écran) faisait trop dense à la
// relecture ; remonté à un tiers, environ trois flèches par largeur d'écran.
private const val ARROW_SPACING_SCREEN_FRACTION = 1.0 / 3.0

// Distance minimale entre deux flèches CONSÉCUTIVES le long de la trace : dans un lacet serré, deux
// positions distantes d'un quart d'écran le long du tracé peuvent se superposer à l'écran.
//
// Volontairement limité aux flèches consécutives : sur un aller-retour, les flèches de l'aller et
// du retour se côtoient de près en pointant en sens inverse, et c'est le comportement VOULU (c'est
// même la seule chose qui distingue un aller-retour d'une boucle à l'œil). Elles ne sont jamais
// consécutives le long de la trace, cette règle ne les touche donc pas.
private const val ARROW_MIN_SEPARATION_DP = 26f

// Marge d'exclusion sur les bords : une flèche à moitié coupée par le bord de l'écran se lit mal.
private const val ARROW_VIEWPORT_MARGIN_DP = 20f

// Garde-fou : une trace très repliée sur elle-même (lacets de montagne vus de près) peut traverser
// l'écran des dizaines de fois. Chaque flèche est un Marker redessiné à chaque frame : au-delà,
// elles n'apportent plus d'information et coûtent du temps de dessin.
private const val ARROW_MAX_VISIBLE = 40

// How far to look before/after an arrow's position when computing its bearing: wide enough that
// small local zigzags (switchbacks, GPS jitter) don't flip an arrow against the trace's actual
// macro direction of travel at that point.
private const val ARROW_BEARING_WINDOW_METERS = 150.0

// Cursor bubble (BIV-52): lifted above the pin by roughly its rendered height, so the bubble
// doesn't sit on top of (and block dragging) the marker it's describing.
private const val CURSOR_MARKER_HEIGHT_DP = 40f
private const val MAP_GESTURE_REFRESH_DEBOUNCE_MS = 200L
private const val CURSOR_HIT_RADIUS_DP = 28f

// RIC-185 : rayon du halo du marqueur de repositionnement (photoPlacementMarkerIcon), en fraction
// de la largeur intrinsèque du pin. Partagé par le dessin ET par la zone de saisie élargie
// (PhotoPlacementHitMarker, plus bas) : sans ce partage, les deux pouvaient diverger silencieusement
// à la prochaine retouche de l'un des deux, exactement le bug remonté en recette version "zone de
// saisie" (le halo se voyait, mais ne captait pas le toucher).
private const val PHOTO_PLACEMENT_HALO_RADIUS_FACTOR = 0.9f

// Journal-only (BIV-48): one track among several shown together in the multi-trace overview.
data class ColoredTrack(val id: String, val track: HikeTrack, val color: Color)

/**
 * RIC-146 lot 3 : ce que le mode Analyse du détail Journal ajoute au rendu (conception section
 * 7.2, brief lot 3 §3). [daySegments]/[dayPauses] sont les [com.bivouac.app.data.gpx.DayAnalysis]
 * de [com.bivouac.app.data.gpx.TrackAnalysis.days], un élément par jour, dans le même ordre que
 * les jours concaténés dans `track.points` : c'est ce qui permet à [renderTrack] de retomber sur
 * les jonctions de jours déjà utilisées ailleurs (voir [TrackAnalysisMapMapping.dayOffsets]).
 */
data class AnalysisMapData(
    val daySegments: List<List<com.bivouac.app.data.gpx.AnalyzedSegment>>,
    val dayPauses: List<List<com.bivouac.app.data.gpx.AnalyzedPause>>,
    val dayPointCounts: List<Int>,
    val coloring: AnalysisColoring,
)

// Compose updates HikeMapView whenever the Journal cursor index or the photo draft changes. While
// osmdroid owns an active drag, rebuilding all overlays would replace the marker under the finger
// and interrupt the gesture. This tiny bridge lets renderTrack leave the live overlay tree
// untouched until the finger is released.
//
// RIC-174 : partagé entre le curseur ET le marqueur de repositionnement photo (photoPlacementMarker),
// et non plus réservé au seul curseur malgré son nom d'origine gardé pour limiter le diff. Un seul
// glissement tactile est possible à la fois sur cette carte (un seul doigt, un seul MapView) : le
// même drapeau suffit à garder les deux, pas besoin d'un état par marqueur. Voir
// PhotoPlacementDragController pour ce qui l'utilise côté placement.
//
// Implémente MapDragStateHandle (interface internal, testable) plutôt que d'exposer directement
// cette classe privée : PhotoPlacementDragController, qui doit être internal pour être testé en
// JVM pur, ne peut pas prendre un type privé dans sa signature publique.
internal interface MapDragStateHandle {
    var isDragging: Boolean
}

private class CursorDragState(override var isDragging: Boolean = false) : MapDragStateHandle

// RIC-181 : le cluster actuellement ouvert dans la bulle du curseur, s'il y en a un. Vit pour la
// durée de vie du MapView, comme CursorDragState : un tap sur un cluster le pose (voir
// photoClusterMarker), un tap ailleurs (marqueur simple, trace, glissement du curseur lui-même) ou
// la croix de la bulle le lève. renderTrack le lit pour savoir si la bulle doit montrer TOUT le
// groupe (voir cursorBubbleContent) plutôt que le rayon habituel, et pour reconstruire le carrousel
// avec la MÊME liste quand le balayage déplace seulement le curseur à l'intérieur de ce groupe : le
// carrousel ne repart donc jamais de zéro (curseur -> renderTrack -> bulle -> carrousel), voir
// CursorInfoWindow.onCarouselPhotoChanged.
private class ActiveClusterState(var photoIds: Set<Long>? = null)

// osmdroid's CopyrightOverlay draws its notice with a single Canvas.drawText call, which never
// wraps: fine for Mapnik's short "© OpenStreetMap contributors" but runs off the right edge of
// the screen with OpenTopo's much longer bilingual notice (BIV-56). This mirrors
// CopyrightOverlay's behavior (re-reads the active tile source's notice every frame, so layer
// switches update it automatically; same top-left anchor via xOffset/yOffset) but lays the text
// out with StaticLayout so it wraps to the map's width instead of overflowing it.
internal class WrappingCopyrightOverlay(context: Context) : Overlay() {
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10f * context.resources.displayMetrics.density
    }
    var xOffset = 0
    var yOffset = 0

    // RIC-23 : marge supplémentaire à droite, pour ne pas passer sous les contrôles de l'écran de
    // création de parcours. 0 partout ailleurs : le comportement d'origine.
    var endInsetPx = 0

    fun setOffset(xOffset: Int, yOffset: Int) {
        this.xOffset = xOffset
        this.yOffset = yOffset
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val tileSource = mapView.tileProvider.tileSource
        val notice = tileSource?.copyrightNotice
        if (notice.isNullOrEmpty()) return
        // Esri's satellite imagery is dark/busy edge-to-edge: black text (fine on the other two,
        // paler layers) all but disappears on it. White reads reliably on aerial photography.
        textPaint.color = if (tileSource?.name() == MapLayer.SATELLITE.tileSource.name()) {
            AndroidColor.WHITE
        } else {
            AndroidColor.BLACK
        }
        val maxWidth = mapView.width - xOffset * 2 - endInsetPx
        if (maxWidth <= 0) return
        val layout = StaticLayout.Builder
            .obtain(notice, 0, notice.length, textPaint, maxWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .build()
        canvas.save()
        canvas.translate(xOffset.toFloat(), yOffset.toFloat())
        layout.draw(canvas)
        canvas.restore()
    }
}

/**
 * Displays a [HikeTrack] on an offline-capable OSM map (osmdroid): the track as a solid blue
 * line with a white casing for contrast, start/finish pin markers, bivouac markers, and an
 * automatic fit to the track's extent the first time a given track is drawn. Standard
 * pinch-zoom/pan gestures are enabled.
 *
 * Tapping near the track adds a bivouac point there; dragging an existing bivouac marker snaps
 * it to the nearest track point in real time. Removing a point is handled from the segments
 * table instead (a "long press without moving" gesture is unreliable on a real touchscreen).
 */
@Composable
fun HikeMapView(
    track: HikeTrack?,
    bivouacPoints: List<BivouacPoint>,
    selectedLayer: MapLayer,
    recenterSignal: Int,
    // How much of the map's own height, from the top, isn't covered by the sheet right now.
    // Int.MAX_VALUE means "unknown/uncovered": fitting then behaves exactly as before.
    visibleHeightPx: Int,
    // RIC-23, lot N : hauteur, depuis le haut de la vue, couverte en haut (barre d'état sous laquelle la
    // carte passe en bord à bord). 0 : rien n'est couvert, cadrage inchangé.
    topInsetPx: Int = 0,
    onTrackTapped: (trackPointIndex: Int) -> Unit,
    onBivouacMoved: (id: String, trackPointIndex: Int) -> Unit,
    onBivouacDragPreview: (id: String, trackPointIndex: Int) -> Unit,
    // Journal-only (BIV-52): a single "point du parcours" cursor, distinct from bivouacs; no
    // preview/commit split like bivouacs get, every intermediate drag position is already final
    // since nothing about the cursor is ever persisted.
    // Journal (constat E) : les bivouacs d'une trace importée sont des faits passés, déduits des
    // coupures entre fichiers. Affichés pour situer les nuits, jamais déplaçables.
    bivouacsReadOnly: Boolean = false,
    // Journal : dernier point de chaque jour qui s'achève, sur une sortie de plusieurs fichiers.
    // Planification (RIC-265) : toujours vide, un parcours est purement géométrique. Ne sert qu'au
    // dessin : recordingGaps n'en garde que celles de plus de 50 m.
    dayBoundaryIndices: List<Int> = emptyList(),
    // RIC-114 : coupures de la série commune (voir TrackSeries), calculées par l'appelant avec le
    // même helper que son profil et ses statistiques : la bulle du curseur et le rayon des photos
    // lisent la même distance que l'axe du profil, au même index.
    seriesBreaks: Set<Int> = emptySet(),
    statsParameters: TrackStatsParameters = TrackStatsParameters.DEFAULT,
    cursorIndex: Int? = null,
    onCursorChanged: (trackPointIndex: Int) -> Unit = {},
    // RIC-23 (lot P1) : faux en Planification, où le curseur est posé depuis le profil seulement. Son
    // repère n'y prend alors aucun toucher de la carte (ni toucher, ni appui long, ni glissement) :
    // le toucher du tracé pose un bivouac, l'appui long en déplace un. Vrai par défaut : Journal inchangé.
    cursorInteractive: Boolean = true,
    // RIC-43 : marqueurs photo, un par entrée avec positionPointIndex non nul (les autres
    // n'apparaissent que dans la galerie). Un tap déplace le curseur : voir photoMarker.
    photos: List<LoggedTrackPhotoEntity> = emptyList(),
    // RIC-43 : les photos dont la copie locale a disparu (voir JournalViewModel.missingPhotoIds).
    // Elles n'ont aucun marqueur : un repère qui n'ouvre rien vaut moins que pas de repère, mais
    // restent visibles dans la bulle du curseur, qui dit alors explicitement « photo absente »
    // plutôt que de faire comme s'il n'y avait jamais eu de photo à cet endroit.
    missingPhotoIds: Set<Long> = emptySet(),
    // RIC-43 : la croix de la bulle du curseur. Ferme la bulle en retirant le curseur, qui est ce
    // qui la fait exister : jusqu'ici rien ne permettait de s'en débarrasser une fois posé.
    onCursorCleared: () -> Unit = {},
    // RIC-43 : tap sur la miniature de la bulle du curseur : ouvre la visionneuse plein écran
    // côté écran (voir CursorInfoWindow, qui porte le vrai listener de clic).
    onPhotoBubbleClick: (File) -> Unit = {},
    // RIC-166 : la photo en cours de repositionnement, ou null hors mode placement. Son marqueur
    // devient alors le seul déplaçable de la carte (voir photoPlacementMarker) ; en dehors de ce
    // mode aucun marqueur photo n'est jamais glissable.
    photoPlacementTarget: LoggedTrackPhotoEntity? = null,
    // Appelé à chaque position aimantée du glissement, comme onBivouacDragPreview : pas de
    // distinction aperçu/validé ici, voir JournalViewModel.updatePhotoPlacementPosition.
    onPhotoPlacementDrag: (Int) -> Unit = {},
    // Journal-only (BIV-48): when non-empty, overrides single-track rendering entirely: a
    // contemplative multi-trace overview, no tap/drag interactions, no bivouacs/arrows/cursor.
    multiTracks: List<ColoredTrack> = emptyList(),
    highlightedTrackId: String? = null,
    onTraceTapped: (id: String) -> Unit = {},
    // RIC-146 lot 3 : non nul pendant le mode Analyse du détail Journal (conception section 7.2).
    // Remplace la coloration unie du tracé par une coloration par tronçon, ajoute les marqueurs de
    // pause et masque les marqueurs photo (voir renderTrack).
    analysisData: AnalysisMapData? = null,
    // RIC-23 (lot O) : non nul, relève la vue de la carte (Planification sans parcours ouvert). Par défaut
    // rien n'est relevé : Journal et Planification avec parcours ouvert ne changent pas.
    viewportReporter: MapViewportReporter? = null,
    // RIC-23 (lot R3) : le début de chaque passage difficile du parcours ouvert (Planification) : un repère « ! »
    // inerte, comme en création. Vide par défaut : Journal et banque ne changent pas.
    difficultMarkers: List<TrackPoint> = emptyList(),
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mapView = remember {
        MapView(context).apply {
            setTileSource(selectedLayer.tileSource)
            setMultiTouchControls(true)
            // RIC-23, lot E : pas de boutons de zoom osmdroid, ils chevauchaient le bouton du bas
            // sur l'écran de création et le tiroir les recouvrait en Planification.
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setMinZoomLevel(MIN_ZOOM)
            setMaxZoomLevel(MAX_ZOOM)
            controller.setZoom(defaultMapZoom())
            controller.setCenter(GeoPoint(DEFAULT_CENTER_LAT, DEFAULT_CENTER_LON))
        }
    }
    if (viewportReporter != null) {
        DisposableEffect(mapView, viewportReporter) {
            val firstLayout = MapView.OnFirstLayoutListener { _, _, _, _, _ ->
                viewportReporter.onFirstLayout(mapView.currentViewport())
            }
            mapView.addOnFirstLayoutListener(firstLayout)
            // Relevée à chaque événement, sans debounce : le tap peut suivre le geste de quelques ms.
            val viewListener = object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean {
                    viewportReporter.onViewChanged(mapView.currentViewport())
                    return false
                }

                override fun onZoom(event: ZoomEvent?): Boolean {
                    viewportReporter.onViewChanged(mapView.currentViewport())
                    return false
                }
            }
            mapView.addMapListener(viewListener)
            onDispose { mapView.removeMapListener(viewListener) }
        }
    }
    val cursorInfoWindow = remember(mapView) { CursorInfoWindow(mapView) }
    val cursorDragState = remember(mapView) { CursorDragState() }
    val activeClusterState = remember(mapView) { ActiveClusterState() }
    // RIC-43 (perf) : deux caches à la durée de vie du MapView, voir leurs classes respectives.
    val distanceCache = remember(mapView) { TrackDistanceCache() }
    val photoIconCache = remember(mapView) { PhotoMarkerIconCache() }
    // Esri's free tile access requires on-screen attribution (BIV-56). WrappingCopyrightOverlay
    // reads the active tile source's copyright notice on every draw, so it tracks layer switches
    // (Standard, Randonnée, Satellite) automatically without any extra plumbing here, and wraps
    // it to the map's width so OpenTopo's long notice doesn't run off-screen. Anchored top-left:
    // the bottom is a moving target (the detail sheet's peek height varies, drags open further),
    // while the top-left corner is free of persistent chrome on every screen HikeMapView is used
    // from (top-right only carries the layer/recenter controls).
    val copyrightOverlay = remember(mapView) { WrappingCopyrightOverlay(context) }

    // Only re-fit the camera when the track itself changes (a new import) or the user taps the
    // recenter button, not on every bivouac point edit, which would be a jarring reset while the
    // user is placing points.
    val lastFittedTrack = remember { mutableStateOf<HikeTrack?>(null) }
    val lastFittedMultiTracks = remember { mutableStateOf<List<ColoredTrack>>(emptyList()) }
    val lastRecenterSignal = remember { mutableStateOf(recenterSignal) }
    val lastLayer = remember { mutableStateOf(selectedLayer) }
    // Set whenever a fit just happened with visibleHeightPx still unknown (drawer not yet
    // measured): true until exactly one corrective re-fit runs once the real height is known, so
    // opening a trace never leaves the map framed for the wrong, pre-measurement viewport. Never
    // triggers again afterwards, so it never fights a user's own pan/zoom.
    val pendingHeightCorrection = remember { mutableStateOf(false) }

    // RIC-43 : le clustering des marqueurs photo (voir clusterPhotos) se recalcule à chaque appel
    // de renderTrack, mais rien avant ceci ne déclenchait cet appel pendant un pincement de zoom
    // brut, géré entièrement par osmdroid en interne : un cluster restait donc figé alors même
    // qu'il aurait dû se séparer en zoomant, signalé par l'utilisateur en testant. Debounce
    // (plutôt qu'un recalcul à chaque événement) : un pincement génère des dizaines d'événements
    // de scroll/zoom par seconde, et renderTrack reconstruit tous les overlays (polyligne
    // comprise), pas seulement les photos : le déclencher à chaque frame de geste aurait
    // introduit un vrai à-coup visuel.
    //
    // RIC-139 : les flèches de direction dépendent maintenant du cadrage visible, elles ont donc
    // exactement le même besoin et se raccrochent au même signal plutôt que d'en ajouter un
    // second. Le debounce est ce qui les tient hors du chemin de frame : pendant le geste, les
    // flèches déjà posées glissent avec la carte comme n'importe quel marqueur, et la
    // régénération n'a lieu qu'une fois le doigt reposé.
    var mapGestureTick by remember { mutableIntStateOf(0) }
    val coroutineScope = rememberCoroutineScope()
    DisposableEffect(mapView) {
        var debounceJob: Job? = null
        val listener = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                debounceJob?.cancel()
                debounceJob = coroutineScope.launch {
                    delay(MAP_GESTURE_REFRESH_DEBOUNCE_MS)
                    mapGestureTick++
                }
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                debounceJob?.cancel()
                debounceJob = coroutineScope.launch {
                    delay(MAP_GESTURE_REFRESH_DEBOUNCE_MS)
                    mapGestureTick++
                }
                return false
            }
        }
        mapView.addMapListener(listener)
        onDispose {
            mapView.removeMapListener(listener)
            debounceJob?.cancel()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            // osmdroid's MapView doesn't always re-layout its internal drawing surface promptly
            // when Compose shrinks it (e.g. sibling text growing taller after a track loads),
            // which left stale tile content painted outside its allocated bounds. Force clipping
            // at the Compose layer so the map can never bleed over neighboring content.
            modifier = Modifier.fillMaxSize().clipToBounds(),
            factory = { mapView },
            update = { view ->
                // Lecture volontaire : force ce bloc à se réexécuter quand le debounce ci-dessus
                // incrémente le compteur après un pincement de zoom ou un déplacement, sans quoi
                // Compose n'a aucune raison de rappeler update() en dehors des changements qu'il
                // lit déjà plus bas. C'est ce qui replace les flèches de direction (RIC-139) et
                // redécoupe les grappes de photos (RIC-43) au nouveau cadrage.
                mapGestureTick
                if (selectedLayer != lastLayer.value) {
                    view.setTileSource(selectedLayer.tileSource)
                    lastLayer.value = selectedLayer
                }
                val trackChanged = if (multiTracks.isNotEmpty()) {
                    multiTracks !== lastFittedMultiTracks.value
                } else {
                    track !== lastFittedTrack.value
                }
                val recenterRequested = recenterSignal != lastRecenterSignal.value
                val heightJustBecameKnown = pendingHeightCorrection.value && visibleHeightPx != Int.MAX_VALUE
                val shouldFit = trackChanged || recenterRequested || heightJustBecameKnown
                distanceCache.bind(seriesBreaks, statsParameters)
                renderTrack(
                    view, track, bivouacPoints, bivouacsReadOnly, dayBoundaryIndices, shouldFit, visibleHeightPx, topInsetPx,
                    onTrackTapped, onBivouacMoved, onBivouacDragPreview,
                    cursorIndex, onCursorChanged, cursorInteractive, cursorInfoWindow, cursorDragState, activeClusterState,
                    distanceCache, photoIconCache,
                    photos, missingPhotoIds, onCursorCleared, onPhotoBubbleClick,
                    photoPlacementTarget, onPhotoPlacementDrag,
                    multiTracks, highlightedTrackId, onTraceTapped, copyrightOverlay,
                    analysisData, difficultMarkers,
                )
                pendingHeightCorrection.value = when {
                    trackChanged || recenterRequested -> visibleHeightPx == Int.MAX_VALUE
                    heightJustBecameKnown -> false
                    else -> pendingHeightCorrection.value
                }
                lastFittedTrack.value = track
                lastFittedMultiTracks.value = multiTracks
                lastRecenterSignal.value = recenterSignal
            },
        )
        // Esri requires a clickable link on "Esri" in its attribution (BIV-63). CopyrightOverlay/
        // WrappingCopyrightOverlay draw on a plain Canvas with no touch target, so rather than
        // hand-computing a tap hitbox against StaticLayout's line metrics, this Satellite-only
        // notice is rendered as a real Compose text on top of the map instead: the canvas overlay
        // steps aside for this one layer (see the isSatelliteLayer check in renderTrack) and this
        // takes over its notice entirely, wrap included.
        if (selectedLayer == MapLayer.SATELLITE) {
            EsriAttributionLink(Modifier.align(Alignment.TopStart))
        }
    }
}

@Composable
internal fun EsriAttributionLink(modifier: Modifier = Modifier) {
    // RIC-188 (lot 1 i18n) : la mention affichée vient de la ressource et non plus de la métadonnée
    // de la source de tuiles. Même valeur dans les deux langues, Esri l'exige telle quelle (BIV-63),
    // mais elle vit désormais au même endroit que tous les autres textes d'écran. Voir le commentaire
    // en regard dans MapLayers.kt pour pourquoi la source de tuiles garde sa propre copie.
    val notice = stringResource(R.string.map_layer_satellite_attribution_text)
    val linkStart = notice.indexOf("Esri")
    if (linkStart < 0) return
    val linkEnd = linkStart + "Esri".length
    val annotated = buildAnnotatedString {
        append(notice.substring(0, linkStart))
        withLink(
            LinkAnnotation.Url(
                url = "https://www.esri.com",
                styles = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline)),
            ),
        ) {
            append(notice.substring(linkStart, linkEnd))
        }
        append(notice.substring(linkEnd))
    }
    // Same white-on-dark-imagery reasoning as WrappingCopyrightOverlay's Satellite branch, and the
    // same 8dp margin/status-bar clearance, so this reads as a drop-in replacement for that overlay
    // rather than a visually distinct addition.
    Text(
        text = annotated,
        color = Color.White,
        fontSize = 10.sp,
        style = LocalTextStyle.current,
        modifier = modifier
            .statusBarsPadding()
            .padding(start = 8.dp, top = 8.dp, end = 8.dp),
    )
}

/**
 * RIC-185 : ce que le mode placement d'une photo change dans renderTrack, extrait en pur pour être
 * vérifiable sans assembler un vrai MapView (osmdroid télécharge de vraies tuiles dès le premier
 * rendu, hors de portée d'un test JVM, cf. PhotoPlacementDragControllerTest). renderTrack lit ces
 * cinq décisions au lieu de tester `photoPlacementTarget != null` séparément à chaque overlay,
 * pour qu'un futur oubli ne laisse pas une surface redevenir interactive par erreur.
 *
 * Ne couvre PAS l'ordre complet des overlays (polylines, extrémités, flèches...), seulement ce que
 * ce ticket fait dépendre du mode. Le fait que le marqueur de placement soit ajouté EN DERNIER
 * reste structurel (un seul point d'ajout, tout en bas de renderTrack) : il n'est pas modélisé ici
 * et n'est donc vérifié que par lecture du code, pas par ce test.
 */
internal data class PlacementModeOverlayRules(
    val trackTapOverlayEnabled: Boolean,
    val photoMarkersInteractive: Boolean,
    val bivouacMarkersDraggable: Boolean,
    val cursorDraggable: Boolean,
    val cursorBubbleReopens: Boolean,
)

internal fun placementModeOverlayRules(placementActive: Boolean, bivouacsReadOnly: Boolean): PlacementModeOverlayRules =
    PlacementModeOverlayRules(
        trackTapOverlayEnabled = !placementActive,
        photoMarkersInteractive = !placementActive,
        bivouacMarkersDraggable = !bivouacsReadOnly && !placementActive,
        cursorDraggable = !placementActive,
        cursorBubbleReopens = !placementActive,
    )

/**
 * Trait de trace : ligne [widthDp] de la couleur [colorRes], continue ou en pointillés. Extrait de
 * renderTrack (RIC-23) pour que l'écran de création de parcours dessine exactement le même trait,
 * liseré blanc compris (un premier trait épais en `track_line_outline`, puis le trait lui-même).
 *
 * Sans écouteur, Polyline retombe sur le comportement par défaut d'osmdroid (une bulle vide) à tout
 * toucher qui tombe sur la ligne : l'écouteur ci-dessous le consomme sans rien afficher.
 */
internal fun trackPolyline(
    mapView: MapView,
    pts: List<GeoPoint>,
    @androidx.annotation.ColorRes colorRes: Int,
    widthDp: Float,
    dashed: Boolean,
): Polyline = trackPolylineColored(mapView, pts, ContextCompat.getColor(mapView.context, colorRes), widthDp, dashed)

/** Comme [trackPolyline], avec une couleur ARGB déjà résolue (le tracé estompé d'un itinéraire, RIC-258 lot R2b). */
internal fun trackPolylineColored(
    mapView: MapView,
    pts: List<GeoPoint>,
    @androidx.annotation.ColorInt color: Int,
    widthDp: Float,
    dashed: Boolean,
): Polyline {
    val context = mapView.context
    val density = context.resources.displayMetrics.density
    return Polyline(mapView).apply {
        setPoints(pts)
        paint.apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = widthDp * density
            strokeCap = if (dashed) Paint.Cap.BUTT else Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            pathEffect = if (dashed) {
                DashPathEffect(floatArrayOf(6f * density, 6f * density), 0f)
            } else {
                null
            }
        }
        setOnClickListener { _, _, _ -> true }
    }
}

private fun renderTrack(
    mapView: MapView,
    track: HikeTrack?,
    bivouacPoints: List<BivouacPoint>,
    bivouacsReadOnly: Boolean,
    dayBoundaryIndices: List<Int>,
    shouldFit: Boolean,
    visibleHeightPx: Int,
    topInsetPx: Int,
    onTrackTapped: (Int) -> Unit,
    onBivouacMoved: (String, Int) -> Unit,
    onBivouacDragPreview: (String, Int) -> Unit,
    cursorIndex: Int?,
    onCursorChanged: (Int) -> Unit,
    cursorInteractive: Boolean,
    cursorInfoWindow: CursorInfoWindow,
    cursorDragState: CursorDragState,
    activeClusterState: ActiveClusterState,
    distanceCache: TrackDistanceCache,
    iconCache: PhotoMarkerIconCache,
    photos: List<LoggedTrackPhotoEntity>,
    missingPhotoIds: Set<Long>,
    onCursorCleared: () -> Unit,
    onPhotoBubbleClick: (File) -> Unit,
    photoPlacementTarget: LoggedTrackPhotoEntity?,
    onPhotoPlacementDrag: (Int) -> Unit,
    multiTracks: List<ColoredTrack>,
    highlightedTrackId: String?,
    onTraceTapped: (String) -> Unit,
    copyrightOverlay: WrappingCopyrightOverlay,
    analysisData: AnalysisMapData?,
    difficultMarkers: List<TrackPoint>,
) {
    // onCursorChanged deliberately updates Compose on every snapped point so the elevation
    // profile follows live. Do not let that recomposition destroy osmdroid's current drag.
    if (cursorDragState.isDragging) return

    mapView.overlays.clear()
    // Esri's Satellite notice needs a clickable "Esri" link (BIV-63); EsriAttributionLink (a real
    // Compose Text laid over the map) renders that layer's notice entirely instead, so the
    // canvas-drawn overlay (which has no touch target) steps aside only for it.
    val isSatelliteLayer = mapView.tileProvider.tileSource?.name() == MapLayer.SATELLITE.tileSource.name()
    if (!isSatelliteLayer) {
        mapView.overlays.add(copyrightOverlay)
    }
    // The MapView draws edge-to-edge behind the status bar, so an uncorrected top-aligned
    // overlay would sit right under the clock/battery icons. ViewCompat mirrors the same
    // statusBarsPadding() the Compose-side layer controls already use for this (top-right, same
    // screens) so both stay clear of the status bar the same way.
    val density = mapView.context.resources.displayMetrics.density
    val margin = (8 * density).toInt()
    val statusBarInsetPx = ViewCompat.getRootWindowInsets(mapView)
        ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
    copyrightOverlay.setOffset(margin, statusBarInsetPx + margin)
    cursorInfoWindow.close()

    if (multiTracks.isNotEmpty()) {
        renderMultiTracks(mapView, multiTracks, highlightedTrackId, shouldFit, visibleHeightPx, topInsetPx, onTraceTapped)
        mapView.invalidate()
        return
    }

    if (track == null || track.points.isEmpty()) {
        mapView.invalidate()
        return
    }

    val context = mapView.context
    val points = track.points
    val geoPoints = points.map { GeoPoint(it.latitude, it.longitude) }

    // RIC-185 : recette S22 du 17/09, en mode placement d'une photo (photoPlacementTarget non nul)
    // le marqueur du halo doit gagner tout conflit de toucher, et lui seul doit rester réactif.
    // overlayRules centralise les décisions que ce ticket fait dépendre du mode, pour que renderTrack
    // ne teste jamais `photoPlacementTarget != null` séparément à chaque overlay : un futur oubli
    // laisserait une surface redevenir interactive par erreur. Voir placementModeOverlayRules,
    // extraite en pur (PlacementModeOverlayRulesTest) pour être vérifiable sans assembler un vrai
    // MapView, qui télécharge des tuiles dès le premier rendu (coût déjà écarté pour
    // PhotoPlacementDragControllerTest).
    val placementModeActive = photoPlacementTarget != null
    val overlayRules = placementModeOverlayRules(placementModeActive, bivouacsReadOnly)

    // RIC-181 : tout ce qui pose le curseur AILLEURS que par un balayage du carrousel d'un cluster
    // déjà ouvert (trace, marqueur simple, glissement du curseur lui-même) referme ce cluster : sans
    // ça, un ancien groupe resterait actif en mémoire et pourrait, par coïncidence, se voir réutilisé
    // par un futur balayage sans rapport. Seul photoClusterMarker pose activeClusterState : tout le
    // reste passe par cette variante qui le referme d'abord.
    val onCursorChangedClearingCluster: (Int) -> Unit = { index ->
        activeClusterState.photoIds = null
        onCursorChanged(index)
    }

    // Without a listener, Polyline falls back to osmdroid's default onClick behavior (opening an
    // empty default info window) on any tap that lands on the line but misses trackTapOverlay's
    // (tighter, nearest-vertex) tolerance. trackTapOverlay is added after these and so gets first
    // refusal on every tap; this only ever fires as its fallback, and consuming it here (instead
    // of leaving it unhandled) is strictly better than popping an empty bubble.
    val suppressDefaultInfoWindow = Polyline.OnClickListener { _, _, _ -> true }

    fun strokedPolyline(pts: List<GeoPoint>, colorRes: Int, widthDp: Float, dashed: Boolean) =
        trackPolyline(mapView, pts, colorRes, widthDp, dashed)

    // Une nuit où l'enregistrement a été coupé loin du camp laisse deux points distants que rien
    // ne relie réellement. Le tracé s'interrompt donc entre eux, et un pointillé prend le relais :
    // un trait plein s'y lirait comme un trajet parcouru, alors qu'il n'a jamais été enregistré.
    // [dayBoundaryIndices] ne contient que des coupures (jonctions de jours du Journal ou, en
    // Planification, bivouacs dont le trou est un bivouac, RIC-223) : le seuil de 50 m de
    // recordingGaps ne sert ici qu'à épargner un pointillé aux jonctions plus courtes.
    val gaps = DayJunctions.recordingGaps(points, dayBoundaryIndices).sorted()
    val continuousRuns = buildList {
        var runStart = 0
        for (gapEnd in gaps) {
            add(geoPoints.subList(runStart, gapEnd + 1))
            runStart = gapEnd + 1
        }
        add(geoPoints.subList(runStart, geoPoints.size))
    }.filter { it.size >= 2 }

    continuousRuns.forEach { run ->
        mapView.overlays.add(strokedPolyline(run, R.color.track_line_outline, 10f, dashed = false))
    }
    // RIC-146 lot 3 : liseré blanc conservé (juste au-dessus), coloration par tronçon à la place de
    // la ligne unie du tracé normal (brief lot 3 §3). Un tronçon sans classe garde la couleur
    // neutre plutôt que de percer le liseré : jamais de trou dans le tracé.
    // RIC-231 : sans le moindre tronçon (trace sans altitude : le découpage en tronçons lit l'altitude
    // lissée), la coloration n'aurait rien à colorer et la trace disparaîtrait sous son liseré. Elle
    // garde alors son trait ordinaire.
    if (analysisData != null && analysisData.daySegments.any { it.isNotEmpty() }) {
        fun coloredPolyline(pts: List<GeoPoint>, color: Int) = Polyline(mapView).apply {
            setPoints(pts)
            paint.apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = 4f * density
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            setOnClickListener(suppressDefaultInfoWindow)
        }
        val classOf: (com.bivouac.app.data.gpx.AnalyzedSegment) -> Int? = when (analysisData.coloring) {
            AnalysisColoring.PACE -> { s -> s.paceClass }
            AnalysisColoring.SLOPE -> { s -> s.slopeClass }
            AnalysisColoring.SPEED -> { s -> s.speedClass }
        }
        val dayOffsets = TrackAnalysisMapMapping.dayOffsets(analysisData.dayPointCounts)
        analysisData.daySegments.forEachIndexed { dayIndex, segments ->
            val groups = TrackAnalysisMapMapping.colorGroups(segments, dayOffsets, dayIndex, classOf)
            groups.forEach { group ->
                if (group.startScreenIndex !in geoPoints.indices || group.endScreenIndex !in geoPoints.indices) return@forEach
                val pts = geoPoints.subList(group.startScreenIndex, group.endScreenIndex + 1)
                if (pts.size < 2) return@forEach
                val color = AnalysisColors.colorFor(analysisData.coloring, group.colorClass).toArgb()
                mapView.overlays.add(coloredPolyline(pts, color))
            }
        }
    } else {
        continuousRuns.forEach { run ->
            mapView.overlays.add(strokedPolyline(run, R.color.track_line, 4f, dashed = false))
        }
    }
    gaps.forEach { gapEnd ->
        val bridge = listOf(geoPoints[gapEnd], geoPoints[gapEnd + 1])
        mapView.overlays.add(strokedPolyline(bridge, R.color.track_line, 3f, dashed = true))
    }
    // RIC-181 : onTrackTapped n'est pas forcément onCursorChanged (la Planification l'utilise pour
    // poser un bivouac, sans notion de cluster) ; refermer ici, inconditionnellement, ne change donc
    // jamais son propre comportement et évite un cluster resté actif par coïncidence là où le
    // concept a un sens (le Journal, seul écran qui branche onTrackTapped sur onCursorChanged).
    //
    // RIC-185 : absent pendant le mode placement (overlayRules.trackTapOverlayEnabled). Sans ça, un
    // toucher à côté du halo posait le curseur ET ouvrait sa bulle, l'un des trois symptômes de la
    // recette S22 du 17/09.
    if (overlayRules.trackTapOverlayEnabled) {
        val trackTapClearingCluster: (Int) -> Unit = { index ->
            activeClusterState.photoIds = null
            onTrackTapped(index)
        }
        mapView.overlays.add(trackTapOverlay(mapView, points, geoPoints, density, trackTapClearingCluster))
    }

    // Cadrage AVANT les marqueurs, et non plus tout à la fin : clusterPhotos regroupe les photos
    // selon leur distance en pixels d'écran, donc il lit mapView.projection. Cadrer après lui, au
    // premier rendu d'une trace, revenait à regrouper contre la projection d'avant cadrage, sans
    // rapport avec ce qui allait s'afficher. Le MapListener débouncé corrigeait 200 ms plus tard,
    // visible comme un saut. Rien d'autre n'en dépend : le cadrage ne touche que la caméra, jamais
    // la pile d'overlays.
    //
    // Cas résiduel : quand la vue n'a pas encore de taille, fitToTrack diffère le cadrage à son
    // premier layout, et la projection reste dégénérée pendant ce rendu-là. C'est le MapListener
    // qui rattrape, comme avant.
    if (shouldFit) {
        fitToTrack(mapView, geoPoints, visibleHeightPx, topInsetPx)
    }

    // RIC-171 : une photo retirée de la carte n'a plus de marqueur ni de place dans la bulle/le
    // carrousel : voir shownOnMap. Elle reste présente dans le bandeau, la grille et la
    // visionneuse, qui ne passent pas par ici. `mapVisiblePhotos` remplace `photos` pour tout ce
    // qui suit dans cette fonction (marqueurs, cluster, curseur, bulle).
    // RIC-146 lot 3 (brief §3) : les marqueurs photo sont masqués en mode Analyse.
    val mapVisiblePhotos = if (analysisData != null) emptyList() else photos.filter { it.shownOnMap }

    // RIC-43 : une photo dont la copie locale a disparu n'a aucun marqueur : taper un repère qui
    // n'ouvrirait rien serait pire que son absence. Elle reste néanmoins dans `mapVisiblePhotos`
    // pour la bulle du curseur, qui sait dire « photo absente » (voir cursorBubbleContent).
    val placeablePhotos = if (missingPhotoIds.isEmpty()) {
        mapVisiblePhotos
    } else {
        mapVisiblePhotos.filter { it.id !in missingPhotoIds }
    }

    // RIC-166 : la photo en cours de repositionnement porte son propre marqueur déplaçable
    // (photoPlacementMarker, plus bas) : elle est retirée du regroupement normal, sans quoi la
    // carte afficherait deux marqueurs pour la même photo pendant le glissement.
    val clusterablePhotos = if (photoPlacementTarget == null) {
        placeablePhotos
    } else {
        placeablePhotos.filterNot { it.id == photoPlacementTarget.id }
    }

    clusterPhotos(mapView, geoPoints, clusterablePhotos, density).forEach { cluster ->
        if (cluster.photos.size == 1) {
            // RIC-181 : « le tap sur un marqueur simple garde le comportement actuel » (spec) : pas
            // de groupe à ouvrir, mais on referme quand même un cluster resté actif d'un tap
            // précédent ailleurs sur la carte, même raison que trackTapClearingCluster ci-dessus.
            //
            // RIC-185 : interactive = overlayRules.photoMarkersInteractive, false pendant le mode
            // placement (l'un des trois symptômes de la recette S22 : un pin photo sous le doigt
            // prenait le toucher avant le marqueur de placement).
            photoMarker(
                mapView, geoPoints, cluster.photos.first(), onCursorChangedClearingCluster, iconCache,
                interactive = overlayRules.photoMarkersInteractive,
            )?.let { mapView.overlays.add(it) }
        } else {
            mapView.overlays.add(
                photoClusterMarker(
                    mapView, cluster, onCursorChanged, activeClusterState, iconCache,
                    interactive = overlayRules.photoMarkersInteractive,
                ),
            )
        }
    }

    // RIC-185 : construit ici comme avant ce ticket (même emplacement de code), mais ajouté aux
    // overlays plus bas seulement, tout en bas de renderTrack, APRÈS les bivouacs et le curseur :
    // lui seul doit gagner tout conflit de toucher pendant le mode placement, et osmdroid distribue
    // les touchers du DERNIER overlay ajouté au PREMIER (DefaultOverlayManager.onSingleTapConfirmed
    // et onLongPress itèrent overlaysReversed() et s'arrêtent au premier true qui consomme
    // l'événement, vérifié dans le bytecode d'osmdroid 6.1.20).
    val placementMarker = if (photoPlacementTarget != null && points.isNotEmpty()) {
        // ⚠️ `photos.find { ... }` et non `photoPlacementTarget` tel quel pour la position de
        // départ : ce dernier est l'instantané capturé à l'ouverture du mode (requestPhotoPlacement),
        // jamais remis à jour pendant le glissement. `renderTrack` reconstruit TOUS les overlays à
        // chaque rendu, y compris ceux déclenchés par le glissement lui-même (onPhotoPlacementDrag
        // écrit dans le brouillon, qui recompose `photos` avec la position déjà superposée, voir
        // JournalViewModel.currentPhotos) : repartir de l'instantané figé aurait fait revenir le
        // marqueur à son point de départ à chaque position aimantée, au lieu de suivre le doigt.
        val livePlacementPhoto = photos.find { it.id == photoPlacementTarget.id } ?: photoPlacementTarget
        photoPlacementMarker(mapView, points, geoPoints, livePlacementPhoto, cursorDragState, onPhotoPlacementDrag)
    } else {
        null
    }

    // RIC-43 : les bivouacs APRÈS les photos, donc dessinés par-dessus. osmdroid empile ses
    // overlays dans l'ordre d'ajout : les photos passaient devant, et sur une sortie où l'on a
    // beaucoup photographié le soir, le pin du bivouac disparaissait purement et simplement
    // derrière elles. L'endroit où l'on a dormi prime : c'est le point remarquable de la trace,
    // une photo de plus ou de moins ne l'est pas.
    //
    // Sans effet sur les touchers malgré la distribution à l'envers d'osmdroid : les bivouacs du
    // Journal ne sont pas déplaçables et leur listener rend false, le toucher continue donc sa
    // route vers le marqueur photo qui se trouve dessous.
    //
    // RIC-185 : draggable passe aussi par overlayRules (!bivouacsReadOnly ET pas de mode placement).
    // Vérifié : le seul écran qui active le mode placement (Journal) pose déjà bivouacsReadOnly =
    // true, donc draggable était déjà toujours false ici pendant ce mode ; ce garde-fou explicite
    // évite que ça cesse d'être vrai par accident si un futur écran combine les deux autrement, sans
    // changer le comportement actuel d'un seul bit.
    // RIC-23 (lot R3) : les repères « ! » des passages difficiles, sous les bivouacs et le curseur, et transparents
    // aux touchers (hitTest toujours faux) : ils ne gênent ni la pose d'un bivouac sur la trace (le toucher descend
    // jusqu'à trackTapOverlay) ni le glissement d'un bivouac.
    addDifficultMarkers(mapView, difficultMarkers)
    bivouacPoints.forEach { bivouac ->
        mapView.overlays.add(
            bivouacMarker(
                mapView, points, geoPoints, bivouac, onBivouacMoved, onBivouacDragPreview,
                draggable = overlayRules.bivouacMarkersDraggable,
            ),
        )
    }

    mapView.overlays.addAll(endpointMarkers(mapView, points))
    // RIC-146 lot 7 (brief Partie E) : flèches de sens en couleur neutre en mode Analyse, la teinte
    // bleue par défaut se confondant avec les palettes de coloration du tracé.
    mapView.overlays.addAll(
        directionArrowMarkers(mapView, points, geoPoints, neutral = analysisData != null),
    )

    if (cursorIndex != null && cursorIndex in points.indices) {
        // Assigné avant de construire cursorMarker ci-dessous : son drag peut ouvrir la bulle
        // bien avant le postDelayed plus bas, ce callback doit déjà être le bon à ce moment-là.
        cursorInfoWindow.onPhotoClick = onPhotoBubbleClick
        // RIC-181 : referme le cluster actif, même raison que trackTapClearingCluster : fermer la
        // bulle quitte le contexte « je regarde ce groupe », un futur curseur ne doit pas en hériter.
        cursorInfoWindow.onCloseClick = { activeClusterState.photoIds = null; onCursorCleared() }
        // RIC-181 : balayer le carrousel DANS un cluster ouvert déplace le curseur pour que
        // distance/altitude suivent la photo affichée (spec), sans passer par
        // onCursorChangedClearingCluster : le cluster doit rester actif pendant qu'on le feuillette,
        // c'est tout le sujet du ticket (voir ActiveClusterState).
        cursorInfoWindow.onCarouselPhotoChanged = onCursorChanged
        // RIC-185 : draggable = overlayRules.cursorDraggable, false pendant le mode placement (le
        // curseur reste visible à sa dernière position, mais ne doit plus pouvoir être saisi : c'est
        // le troisième marqueur, après les photos et les bivouacs, à rendre inerte pour ce mode).
        mapView.overlays.add(
            cursorMarker(
                mapView, points, geoPoints, cursorIndex, density, onCursorChangedClearingCluster,
                cursorInfoWindow, cursorDragState, distanceCache, mapVisiblePhotos, missingPhotoIds,
                draggable = overlayRules.cursorDraggable && cursorInteractive,
                inert = !cursorInteractive,
            ),
        )
        // RIC-185 : pas de réouverture pendant le mode placement (overlayRules.cursorBubbleReopens).
        // renderTrack l'a déjà fermée tout en haut (cursorInfoWindow.close()) ; ne pas la rouvrir ici
        // suffit à la garder fermée, c'était le troisième symptôme de la recette S22 (un toucher à
        // côté du halo rouvrait la bulle du dernier curseur posé).
        // RIC-146 lot 7 (brief Partie E) : l'étiquette du curseur est masquée en mode Analyse, la
        // ligne de lecture sous le profil la remplace (JournalAnalysisContent.AnalysisReadoutLine).
        if (overlayRules.cursorBubbleReopens && analysisData == null) {
            val bubbleContent = cursorBubbleContent(
                context, points, cursorIndex, distanceCache, mapVisiblePhotos, missingPhotoIds,
                explicitPhotoIds = activeClusterState.photoIds,
            )
            val bubblePosition = geoPoints[cursorIndex]
            // A tap can be dispatched to an overlay that existed before this recomposition and open
            // its default InfoWindow after renderTrack returns. Re-open ours on the next UI frame so
            // it deterministically wins and no empty osmdroid speech bubble remains on screen.
            mapView.postDelayed({
                InfoWindow.closeAllInfoWindowsOn(mapView)
                cursorInfoWindow.open(bubbleContent, bubblePosition, 0, cursorBubbleOffsetY(density))
            }, 100L)
        }
    } else {
        cursorInfoWindow.close()
    }

    // RIC-185 : le marqueur de placement, s'il existe, est ajouté EN DERNIER, après tout le reste
    // (bivouacs, extrémités, flèches de direction, curseur) : voir le commentaire à sa construction,
    // plus haut, pour pourquoi c'est ce qui lui fait gagner tout conflit de toucher dans sa zone.
    placementMarker?.let { mapView.overlays.add(it) }

    // RIC-146 lot 3 : marqueurs de pause, puis (brief §3 "les textes sont dessinés après tous les
    // marqueurs") l'overlay de texte des durées, ajouté en tout dernier pour peindre par-dessus
    // absolument tout le reste (bivouacs, extrémités, curseur compris).
    if (analysisData != null) {
        val dayOffsets = TrackAnalysisMapMapping.dayOffsets(analysisData.dayPointCounts)
        val durationLabels = mutableListOf<Pair<GeoPoint, String>>()
        analysisData.dayPauses.forEachIndexed { dayIndex, pauses ->
            pauses.forEach { pause ->
                val screenIndex = TrackAnalysisMapMapping.toScreenIndex(dayOffsets, dayIndex, pause.startIndex)
                if (screenIndex !in geoPoints.indices) return@forEach
                val position = geoPoints[screenIndex]
                // RIC-146 lot 7 (brief Partie E) : plus aucun marqueur sous 5 min (conception 2
                // section 5.3, remplace le point simple de la conception 1).
                val kind = TrackAnalysisMapMapping.pauseMarkerKind(pause.seconds)
                if (kind == TrackAnalysisMapMapping.PauseMarkerKind.NONE) return@forEach
                mapView.overlays.add(analysisPauseMarker(mapView, position, kind))
                if (kind == TrackAnalysisMapMapping.PauseMarkerKind.ICON_WITH_DURATION) {
                    durationLabels += position to formatShortDuration(context, pause.seconds)
                }
            }
        }
        if (durationLabels.isNotEmpty()) {
            mapView.overlays.add(AnalysisPauseLabelsOverlay(durationLabels, density))
        }
    }

    mapView.invalidate()
}

// RIC-146 lot 4 correction 3 (brief Partie A.3) : durée d'une pause affichée sur la carte à partir
// de 10 min (conception section 7.2). Sous l'heure, "12 min" (journal_analysis_pause_minutes,
// ajoutée à l'inventaire v14 pour cette correction : le lot 3 n'avait pas de chaîne compacte
// validée et repliait sur le format heures/minutes existant, ce qui donnait "0h 12m"). À partir
// d'une heure, ce format existant (StatsRows.formatDuration) s'applique toujours. Context.getString
// plutôt que la variante @Composable, cette fonction tournant hors composition.
// internal (pas private) : testée directement par PauseDurationFormattingTest (Robolectric).
internal fun formatShortDuration(context: Context, seconds: Double): String {
    val totalMinutes = (seconds / 60.0).roundToInt()
    if (totalMinutes < 60) {
        return context.getString(R.string.journal_analysis_pause_minutes, totalMinutes.toString())
    }
    return context.getString(
        R.string.fmt_stats_rows_duration,
        totalMinutes / 60,
        (totalMinutes % 60).toString().padStart(2, '0'),
    )
}

// Rayon des marqueurs de pause, en dp (conception 2 section 5.3 : "pictogramme à partir de 5 min").
private const val PAUSE_ICON_RADIUS_DP = 11f

// [kind] ne vaut jamais NONE ici : le seul appelant (renderTrack) filtre déjà ce cas avant de
// construire le marqueur (brief Partie E, "aucun marqueur sous 5 min").
private fun analysisPauseMarker(mapView: MapView, position: GeoPoint, kind: TrackAnalysisMapMapping.PauseMarkerKind): Marker {
    val density = mapView.context.resources.displayMetrics.density
    val marker = Marker(mapView)
    marker.position = position
    marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
    marker.icon = analysisPauseIcon(mapView.context, density)
    marker.setInfoWindow(null)
    marker.setOnMarkerClickListener { _, _ -> false }
    return marker
}

// Icône dessinée au Canvas plutôt qu'une ressource vectorielle dédiée : une seule forme désormais
// (le point sous 5 min a disparu, RIC-146 lot 7), et ça évite un nouvel asset XML pour un glyphe
// générique. Régénérée à chaque renderTrack (liste de pauses courte, coût négligeable).
private fun analysisPauseIcon(context: Context, density: Float): Drawable {
    val radiusPx = PAUSE_ICON_RADIUS_DP * density
    val sizePx = (radiusPx * 2 + density).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val center = sizePx / 2f
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.parseColor("#CC1B1B1B"); style = Paint.Style.FILL }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    canvas.drawCircle(center, center, radiusPx - density / 2, fillPaint)
    canvas.drawCircle(center, center, radiusPx - density / 2, strokePaint)
    // Pictogramme pause : deux barres verticales blanches, comme l'icône Material "Pause".
    val barWidth = radiusPx * 0.28f
    val barHeight = radiusPx * 1.1f
    val gap = radiusPx * 0.26f
    val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE; style = Paint.Style.FILL }
    canvas.drawRect(center - gap - barWidth, center - barHeight / 2, center - gap, center + barHeight / 2, barPaint)
    canvas.drawRect(center + gap, center - barHeight / 2, center + gap + barWidth, center + barHeight / 2, barPaint)
    return BitmapDrawable(context.resources, bitmap)
}

/**
 * RIC-146 lot 3 : durées des pauses de 10 min et plus, peintes en dernier (brief §3) pour rester
 * lisibles par-dessus tout le reste des overlays. Un Overlay dédié plutôt qu'un Marker de plus :
 * un Marker se redessinerait sous les marqueurs ajoutés après lui, alors que cet overlay doit
 * rester strictement au-dessus, quel que soit l'ordre d'ajout des marqueurs eux-mêmes.
 *
 * RIC-216 : deux étiquettes qui se recouvriraient s'empilent plutôt que de se masquer, chacune
 * gardant l'abscisse de son marqueur ; le calcul est dans [PauseLabelLayout].
 */
private class AnalysisPauseLabelsOverlay(
    private val labels: List<Pair<GeoPoint, String>>,
    private val density: Float,
) : Overlay() {
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textSize = 12f * density
        textAlign = Paint.Align.CENTER
    }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#CC1B1B1B")
        style = Paint.Style.FILL
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val point = Point()
        // RIC-216 : positions écran recalculées à chaque draw (le zoom les change), puis empilées
        // par PauseLabelLayout si deux étiquettes se recouvrent. Pas de cache.
        val anchors = labels.map { (position, text) ->
            mapView.projection.toPixels(position, point)
            PauseLabelLayout.Anchor(point.x.toFloat(), point.y.toFloat(), textPaint.measureText(text))
        }
        val boxes = PauseLabelLayout.stack(
            anchors = anchors,
            horizontalPadding = 4f * density,
            height = 14f * density,
            baseOffset = PAUSE_ICON_RADIUS_DP * density + 4f * density,
            gap = 2f * density,
        )
        labels.forEachIndexed { index, (_, text) ->
            val box = boxes[index]
            canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, 4f * density, 4f * density, backgroundPaint)
            canvas.drawText(text, anchors[index].x, box.bottom - 4f * density, textPaint)
        }
    }
}

// BIV-48: a contemplative overview, but still legible: each trace keeps the single-track
// "color on white casing" treatment, plus direction arrows on loops and start/finish pins.
// No bivouacs (Journal traces
// don't carry bivouac data yet, cf. BIV-41) and no tap-to-cursor. Tapping a trace on the map
// highlights it exactly like tapping its legend entry does.
private fun renderMultiTracks(
    mapView: MapView,
    tracks: List<ColoredTrack>,
    highlightedTrackId: String?,
    shouldFit: Boolean,
    visibleHeightPx: Int,
    topInsetPx: Int,
    onTraceTapped: (String) -> Unit,
) {
    val context = mapView.context
    val density = context.resources.displayMetrics.density
    val allGeoPoints = mutableListOf<GeoPoint>()

    tracks.forEach { colored ->
        val geoPoints = colored.track.points.map { GeoPoint(it.latitude, it.longitude) }
        if (geoPoints.isEmpty()) return@forEach
        allGeoPoints.addAll(geoPoints)
        val isHighlighted = highlightedTrackId == colored.id
        val isDimmed = highlightedTrackId != null && !isHighlighted
        val alphaValue = if (isDimmed) 90 else 255
        val clickListener = Polyline.OnClickListener { _, _, _ -> onTraceTapped(colored.id); true }

        val outline = Polyline(mapView).apply {
            setPoints(geoPoints)
            paint.apply {
                color = ContextCompat.getColor(context, R.color.track_line_outline)
                alpha = alphaValue
                style = Paint.Style.STROKE
                strokeWidth = (if (isHighlighted) 11f else 9f) * density
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            setOnClickListener(clickListener)
        }
        val colorLine = Polyline(mapView).apply {
            setPoints(geoPoints)
            paint.apply {
                color = colored.color.toArgb()
                alpha = alphaValue
                style = Paint.Style.STROKE
                strokeWidth = (if (isHighlighted) 6f else 4f) * density
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            setOnClickListener(clickListener)
        }
        mapView.overlays.add(outline)
        mapView.overlays.add(colorLine)
        mapView.overlays.addAll(endpointMarkers(mapView, colored.track.points))
        mapView.overlays.addAll(directionArrowMarkers(mapView, colored.track.points, geoPoints, colored.color.toArgb()))
    }

    if (shouldFit && allGeoPoints.isNotEmpty()) {
        fitToTrack(mapView, allGeoPoints, visibleHeightPx, topInsetPx)
    }
}

private fun trackTapOverlay(
    mapView: MapView,
    points: List<TrackPoint>,
    geoPoints: List<GeoPoint>,
    density: Float,
    onTrackTapped: (Int) -> Unit,
): MapEventsOverlay {
    val toleranceEnd = TRACK_TAP_TOLERANCE_DP * density
    return MapEventsOverlay(object : MapEventsReceiver {
        override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
            val nearestIndex = TrackGeometry.nearestPointIndex(points, p.latitude, p.longitude)
            val tapPx = mapView.projection.toPixels(p, null)
            val nearestPx = mapView.projection.toPixels(geoPoints[nearestIndex], null)
            val dx = (tapPx.x - nearestPx.x).toDouble()
            val dy = (tapPx.y - nearestPx.y).toDouble()
            if (sqrt(dx * dx + dy * dy) <= toleranceEnd) {
                onTrackTapped(nearestIndex)
                return true
            }
            return false
        }

        override fun longPressHelper(p: GeoPoint): Boolean = false
    })
}

private fun bivouacMarker(
    mapView: MapView,
    points: List<TrackPoint>,
    geoPoints: List<GeoPoint>,
    bivouac: BivouacPoint,
    onBivouacMoved: (String, Int) -> Unit,
    onBivouacDragPreview: (String, Int) -> Unit,
    // Journal : la nuit est un fait passé, déduit de la coupure entre deux fichiers importés. La
    // déplacer n'aurait aucun sens, et la trace du Journal est de toute façon immuable.
    draggable: Boolean = true,
): Marker {
    val marker = Marker(mapView)
    marker.position = geoPoints[bivouac.trackPointIndex]
    marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
    marker.icon = ContextCompat.getDrawable(mapView.context, R.drawable.ic_marker_bivouac)
    // A short tap otherwise falls through to osmdroid's default (empty-looking, title-only) info
    // window: the bivouac's actual details already live in the segments table, not on the map.
    // Same treatment as the endpoint markers and the cursor marker just below.
    marker.setInfoWindow(null)
    marker.setOnMarkerClickListener { _, _ -> false }
    marker.isDraggable = draggable
    if (!draggable) return marker

    var lastPreviewIndex = bivouac.trackPointIndex
    marker.setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
        override fun onMarkerDragStart(marker: Marker) = Unit

        override fun onMarkerDrag(marker: Marker) {
            val current = marker.position
            val nearestIndex = TrackGeometry.nearestPointIndex(points, current.latitude, current.longitude)
            marker.position = geoPoints[nearestIndex]
            mapView.invalidate()
            // Only push a preview update to the (Compose-driven) table when the snapped point
            // actually changes, not on every raw touch-move frame.
            if (nearestIndex != lastPreviewIndex) {
                lastPreviewIndex = nearestIndex
                onBivouacDragPreview(bivouac.id, nearestIndex)
            }
        }

        override fun onMarkerDragEnd(marker: Marker) {
            val nearestIndex = TrackGeometry.nearestPointIndex(points, marker.position.latitude, marker.position.longitude)
            onBivouacMoved(bivouac.id, nearestIndex)
        }
    })
    return marker
}

// RIC-43 : rayon de regroupement, en pixels d'écran plutôt qu'en mètres réels : deux photos prises
// à 5 m l'une de l'autre doivent fusionner en cluster à un zoom éloigné (leurs marqueurs se
// chevauchent visuellement) mais se séparer en zoomant (l'écart en pixels grandit), même
// raisonnement que la refonte prévue des flèches de direction (RIC-139), avec laquelle ce
// mécanisme n'est pas encore mutualisé.
//
// Recalculé à chaque renderTrack, y compris après un pincement de zoom brut : le MapListener
// débouncé posé plus haut dans HikeMapView déclenche exactement ce recalcul, un cluster ne reste
// donc plus figé pendant un geste géré en interne par osmdroid.
private const val PHOTO_CLUSTER_RADIUS_DP = 24f

private data class PhotoCluster(val photos: List<LoggedTrackPhotoEntity>, val position: GeoPoint)

private fun clusterPhotos(
    mapView: MapView,
    geoPoints: List<GeoPoint>,
    photos: List<LoggedTrackPhotoEntity>,
    density: Float,
): List<PhotoCluster> {
    val radiusPx = PHOTO_CLUSTER_RADIUS_DP * density
    val groups = mutableListOf<MutableList<LoggedTrackPhotoEntity>>()
    val groupScreenPoints = mutableListOf<Point>()
    for (photo in photos) {
        val index = photo.positionPointIndex ?: continue
        if (index !in geoPoints.indices) continue
        val screenPoint = mapView.projection.toPixels(geoPoints[index], Point())
        val existingGroupIndex = groupScreenPoints.indexOfFirst { candidate ->
            val dx = (candidate.x - screenPoint.x).toDouble()
            val dy = (candidate.y - screenPoint.y).toDouble()
            sqrt(dx * dx + dy * dy) <= radiusPx
        }
        if (existingGroupIndex >= 0) {
            groups[existingGroupIndex].add(photo)
        } else {
            groups.add(mutableListOf(photo))
            groupScreenPoints.add(screenPoint)
        }
    }
    return groups.map { group -> PhotoCluster(group, geoPoints[group.first().positionPointIndex!!]) }
}

/**
 * Un seul marqueur pour tout le cluster, curseur posé sur la première photo du groupe (ordre
 * [PhotoDisplayOrder], déjà celui de `cluster.photos` : voir clusterPhotos, qui préserve l'ordre de
 * la liste reçue).
 *
 * RIC-181 : un tap ouvre désormais la bulle sur TOUT le groupe, pas seulement les photos tombées
 * dans le rayon réel de [CURSOR_BUBBLE_PHOTO_RADIUS_METERS] autour de la première (à un zoom
 * éloigné, un cluster est un regroupement en PIXELS D'ÉCRAN, les autres membres peuvent tomber
 * n'importe où réellement sur la trace, c'était le bug remonté). [activeClusterState] mémorise ce
 * groupe pour la durée où sa bulle reste ouverte : voir [ActiveClusterState] et
 * [cursorBubbleContent].
 *
 * RIC-185 : [interactive] à false pendant le mode placement d'une photo (voir
 * [PlacementModeOverlayRules.photoMarkersInteractive]) : le clic ne fait plus rien, sans quoi un
 * cluster sous le doigt prenait le toucher avant le marqueur de placement.
 */
private fun photoClusterMarker(
    mapView: MapView,
    cluster: PhotoCluster,
    onCursorChanged: (Int) -> Unit,
    activeClusterState: ActiveClusterState,
    iconCache: PhotoMarkerIconCache,
    interactive: Boolean,
): Marker {
    val marker = Marker(mapView)
    marker.position = cluster.position
    marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
    marker.icon = iconCache.get(mapView.context, clusterBadgeText(mapView.context, cluster.photos.size))
    marker.setInfoWindow(null)
    val targetIndex = cluster.photos.first().positionPointIndex!!
    val photoIds = cluster.photos.mapTo(mutableSetOf()) { it.id }
    marker.setOnMarkerClickListener { _, _ ->
        if (!interactive) return@setOnMarkerClickListener false
        activeClusterState.photoIds = photoIds
        onCursorChanged(targetIndex)
        true
    }
    marker.isDraggable = false
    return marker
}

// Au-delà de 9, le badge dirait "12" dans un rond de 18 dp : le compte exact n'apporte rien à cette
// taille, seul l'ordre de grandeur compte.
// RIC-188 : le "9+" vient d'une ressource (le compte exact, lui, reste un simple Int.toString(),
// déjà localisé par NumberFormat côté appelant quand il compte).
private fun clusterBadgeText(context: Context, count: Int): String =
    if (count > 9) context.getString(R.string.map_cluster_badge_overflow_text) else count.toString()

/**
 * RIC-43 : les icônes de marqueur photo déjà fabriquées, réutilisées d'un rendu à l'autre.
 *
 * photoMarkerIcon rasterise un Bitmap neuf à chaque appel, alors que le rendu ne dépend que du
 * badge : au plus une douzaine de combinaisons (2 à 9, « 9+ », et le marqueur nu). Or
 * renderTrack les refabriquait toutes à chaque recomposition et après chaque pincement de zoom
 * débouncé, c'est-à-dire plusieurs fois par seconde de manipulation de la carte.
 *
 * Mémorisé pour la durée de vie du MapView (voir HikeMapView) : un changement de densité passe par
 * une recréation d'Activity, donc par un cache neuf. Jamais touché hors du thread principal.
 */
private class PhotoMarkerIconCache {
    private val icons = mutableMapOf<String?, Drawable>()

    fun get(context: Context, badgeText: String?): Drawable =
        icons.getOrPut(badgeText) { photoMarkerIcon(context, badgeText) }
}

/**
 * Le marqueur photo de base, éventuellement redessiné avec un badge dans le coin : comptage pour un
 * cluster, point d'interrogation pour une position approximative.
 *
 * Un cluster ne porte jamais le badge d'approximation : à l'échelle d'un groupe, la distinction
 * approximatif/certain n'a plus de sens (le groupe peut mélanger les deux) et le comptage prime,
 * simplification assumée.
 *
 * L'opacité n'est délibérément PAS appliquée ici : osmdroid réécrit `icon.alpha` à chaque frame
 * depuis `Marker.alpha` (vérifié dans le bytecode de Marker.drawAt), ce qui écrasait purement et
 * simplement l'atténuation que le premier jet posait sur le drawable : l'opacité réduite des
 * positions approximatives n'a donc jamais rien fait à l'écran. Elle passe maintenant par
 * `Marker.setAlpha`, la seule voie que la lib respecte, ce qui a aussi le bon goût de laisser cette
 * icône partageable entre marqueurs.
 */
private fun photoMarkerIcon(context: Context, badgeText: String?): Drawable {
    val density = context.resources.displayMetrics.density
    val base = ContextCompat.getDrawable(context, R.drawable.ic_marker_photo)!!
    val bitmap = base.toBitmap(base.intrinsicWidth, base.intrinsicHeight).copy(Bitmap.Config.ARGB_8888, true)
    if (badgeText == null) return BitmapDrawable(context.resources, bitmap)
    val canvas = Canvas(bitmap)
    val badgeRadius = 9f * density
    val badgeCx = bitmap.width - badgeRadius - 2f * density
    val badgeCy = badgeRadius + 2f * density
    canvas.drawCircle(
        badgeCx, badgeCy, badgeRadius,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.marker_photo) },
    )
    canvas.drawCircle(
        badgeCx, badgeCy, badgeRadius,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
        },
    )
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textSize = 10f * density
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText(badgeText, badgeCx, badgeCy - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
    return BitmapDrawable(context.resources, bitmap)
}

/**
 * RIC-43 : le marqueur d'une photo posée sur la trace.
 *
 * Il n'est pas déplaçable et un tap ne fait que déplacer le curseur, comme un raccourci vers « voir
 * l'altitude de cette photo ». Le repositionnement, qui rendait ce marqueur saisissable, est
 * différé à un lot ultérieur : le menu d'appui long d'une vignette ne garde que « Supprimer ». Les
 * photos rapprochées sont fusionnées en amont par [clusterPhotos], ce marqueur ne voit donc jamais
 * que des photos isolées à l'écran.
 *
 * Rend null si la photo n'a pas de position (galerie seule) ou si l'index est devenu invalide : ne
 * devrait pas arriver en usage normal, positionPointIndex étant calculé sur cette même trace, qui
 * ne peut techniquement pas être réimportée différemment sous le même id ; le garde-fou coûte peu.
 *
 * RIC-185 : [interactive] à false pendant le mode placement d'une photo (voir
 * [PlacementModeOverlayRules.photoMarkersInteractive]) : le clic ne fait plus rien, symptôme de la
 * recette S22 où un pin photo sous le doigt prenait le toucher avant le marqueur de placement.
 */
private fun photoMarker(
    mapView: MapView,
    geoPoints: List<GeoPoint>,
    photo: LoggedTrackPhotoEntity,
    onCursorChanged: (Int) -> Unit,
    iconCache: PhotoMarkerIconCache,
    interactive: Boolean,
): Marker? {
    val index = photo.positionPointIndex ?: return null
    if (index !in geoPoints.indices) return null
    val marker = Marker(mapView)
    marker.position = geoPoints[index]
    marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
    // Marqueur identique pour toutes les photos posées : le positionnement approximatif est
    // signalé par les vignettes (bandeau, galerie), jamais par la carte. Décidé en revue de
    // conception, et pour cause : ni l'opacité réduite ni le « ? » que portait le WIP ne se
    // lisaient sur la carte, la première parce qu'elle demande un marqueur certain à côté pour
    // qu'il y ait quoi que ce soit à comparer, le second parce qu'il s'ajoutait à un marqueur déjà
    // petit. Le badge appartient à la photo, la carte se contente de situer.
    marker.icon = iconCache.get(mapView.context, null)
    marker.setInfoWindow(null)
    marker.isDraggable = false
    marker.setOnMarkerClickListener { _, _ -> if (interactive) { onCursorChanged(index); true } else false }
    return marker
}

/**
 * RIC-174 : la logique d'un glissement du marqueur de placement, extraite de son
 * `OnMarkerDragListener` pour être vérifiable sans geste tactile réel (voir
 * PhotoPlacementDragControllerTest). Aucune dépendance osmdroid : seule
 * `TrackGeometry.nearestPointIndex` est pure, et c'est tout ce dont cette classe a besoin.
 *
 * Cause du gel remonté en recette (S22) : `onMarkerDrag` appelait `onDragged` à CHAQUE frame de
 * toucher brut, y compris quand l'index aimanté n'avait pas changé. Chaque appel écrit dans le
 * brouillon d'édition (JournalViewModel.updatePhotoPlacementPosition), ce qui recompose `photos`,
 * ce qui relance `renderTrack`, qui vide et reconstruit TOUS les overlays : l'instance de Marker
 * tenue par le doigt disparaissait dès le premier mouvement, avant même le premier changement
 * d'index. « Quelques pixels » de glissement, c'était le temps qu'il fallait à osmdroid pour
 * livrer cette toute première frame ACTION_MOVE.
 *
 * Deux mécanismes complémentaires règlent ça, exactement comme pour le curseur
 * ([cursorMarker]) :
 *  - [onDragStart]/[onDragEnd] lèvent/abaissent [mapDragState], que `renderTrack` consulte tout en
 *    haut pour ne PAS reconstruire les overlays tant qu'un glissement est en cours (guard déjà en
 *    place pour le curseur, désormais partagé, voir [CursorDragState]) : le marqueur saisi par le
 *    doigt reste la même instance jusqu'au relâchement.
 *  - [onDrag] ne notifie [onDragged] QUE quand l'index aimanté change réellement (comme
 *    [bivouacMarker]/[cursorMarker]), pas à chaque frame : le brouillon (donc le profil
 *    altimétrique) continue de suivre à chaque position aimantée, sans repasser par une écriture
 *    pour chaque micro-mouvement du doigt qui reste sur le même point de trace.
 */
internal class PhotoPlacementDragController(
    private val points: List<TrackPoint>,
    private val mapDragState: MapDragStateHandle,
    private val onDragged: (Int) -> Unit,
) {
    private var lastEmittedIndex: Int? = null

    fun onDragStart() {
        mapDragState.isDragging = true
    }

    /** Une frame de glissement brut : rend l'index aimanté, pour repositionner le Marker à l'écran. */
    fun onDrag(latitude: Double, longitude: Double): Int {
        val nearestIndex = TrackGeometry.nearestPointIndex(points, latitude, longitude)
        if (nearestIndex != lastEmittedIndex) {
            lastEmittedIndex = nearestIndex
            onDragged(nearestIndex)
        }
        return nearestIndex
    }

    /**
     * Relâchement : le glissement en cours se termine (le prochain renderTrack peut reconstruire),
     * et la valeur finale est réémise sans condition, même si la dernière frame de [onDrag] l'avait
     * déjà notifiée : même raison que [cursorMarker].onMarkerDragEnd, un point de mise à jour
     * déterministe après une rafale de callbacks de mouvement.
     */
    fun onDragEnd(latitude: Double, longitude: Double): Int {
        mapDragState.isDragging = false
        val nearestIndex = TrackGeometry.nearestPointIndex(points, latitude, longitude)
        lastEmittedIndex = nearestIndex
        onDragged(nearestIndex)
        return nearestIndex
    }
}

/**
 * RIC-166 : le marqueur, unique, de la photo en cours de repositionnement (« Repositionner sur la
 * trace », menu Position de la visionneuse). Mise en évidence par un halo (voir
 * [photoPlacementMarkerIcon]) : c'est le seul marqueur glissable de tout l'écran pendant que ce mode
 * est actif, et il doit se voir.
 *
 * Mécanique de glissement/aimantation IDENTIQUE à [bivouacMarker] : même
 * `TrackGeometry.nearestPointIndex`, réutilisé tel quel plutôt que dupliqué, comme demandé. Une
 * seule callback et non un couple aperçu/commit comme les bivouacs : la spec est explicite, il n'y a
 * pas de Valider/Annuler propre ici, chaque position aimantée réécrit directement le brouillon
 * d'édition (voir JournalViewModel.updatePhotoPlacementPosition), et c'est la disquette qui la rend
 * définitive.
 *
 * RIC-174 : la décision (throttlage, drapeau de glissement) est déléguée à
 * [PhotoPlacementDragController], ce listener ne fait plus que la traduire en mouvements du Marker.
 *
 * RIC-185 : le Marker est un [PhotoPlacementHitMarker], pas un Marker nu : sa zone de saisie
 * couvre le halo dessiné par [photoPlacementMarkerIcon], pas seulement le pin. Recette S22 du
 * 17/09 : un toucher dans le halo mais hors du petit rectangle du pin (Marker.hitTest par défaut,
 * `mOrientedMarkerRect.contains(x, y)`, vérifié dans le bytecode) ratait le marqueur.
 */
private fun photoPlacementMarker(
    mapView: MapView,
    points: List<TrackPoint>,
    geoPoints: List<GeoPoint>,
    photo: LoggedTrackPhotoEntity,
    cursorDragState: CursorDragState,
    onDragged: (Int) -> Unit,
): Marker {
    val marker = PhotoPlacementHitMarker(mapView, photoPlacementHaloRadiusPx(mapView.context))
    val startIndex = photo.positionPointIndex?.takeIf { it in geoPoints.indices } ?: 0
    marker.position = geoPoints[startIndex]
    // ANCHOR_CENTER des deux côtés, et non ANCHOR_CENTER/ANCHOR_BOTTOM comme les autres marqueurs
    // (pin pointu) : le halo est un disque symétrique, son centre EST le point qu'il désigne.
    marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
    marker.icon = photoPlacementMarkerIcon(mapView.context)
    marker.setInfoWindow(null)
    marker.setOnMarkerClickListener { _, _ -> true }
    marker.isDraggable = true
    val dragController = PhotoPlacementDragController(points, cursorDragState, onDragged)
    marker.setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
        override fun onMarkerDragStart(marker: Marker) {
            dragController.onDragStart()
        }

        override fun onMarkerDrag(marker: Marker) {
            val current = marker.position
            val nearestIndex = dragController.onDrag(current.latitude, current.longitude)
            marker.position = geoPoints[nearestIndex]
            mapView.invalidate()
        }

        override fun onMarkerDragEnd(marker: Marker) {
            val nearestIndex = dragController.onDragEnd(marker.position.latitude, marker.position.longitude)
            marker.position = geoPoints[nearestIndex]
            mapView.invalidate()
        }
    })
    return marker
}

/**
 * RIC-185 : rayon du halo en pixels écran, calculé une fois pour toutes à partir de la largeur
 * intrinsèque du pin ([PHOTO_PLACEMENT_HALO_RADIUS_FACTOR]) et partagé par le dessin
 * ([photoPlacementMarkerIcon]) et la zone de saisie élargie ([PhotoPlacementHitMarker]) : même
 * constante des deux côtés, pas deux nombres qui pourraient diverger à la prochaine retouche.
 */
private fun photoPlacementHaloRadiusPx(context: Context): Float {
    val base = ContextCompat.getDrawable(context, R.drawable.ic_marker_photo)!!
    return base.intrinsicWidth * PHOTO_PLACEMENT_HALO_RADIUS_FACTOR
}

/**
 * RIC-166 : le marqueur photo habituel ([photoMarkerIcon]), avec un halo translucide derrière pour
 * le distinguer de tous les autres pendant le mode placement. Reconstruit à chaque pose plutôt que
 * mis en cache comme [PhotoMarkerIconCache] : ce marqueur n'existe jamais qu'une fois à la fois.
 */
private fun photoPlacementMarkerIcon(context: Context): Drawable {
    val density = context.resources.displayMetrics.density
    val base = ContextCompat.getDrawable(context, R.drawable.ic_marker_photo)!!
    val haloRadius = base.intrinsicWidth * PHOTO_PLACEMENT_HALO_RADIUS_FACTOR
    val size = (haloRadius * 2).toInt().coerceAtLeast(base.intrinsicWidth)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawCircle(
        size / 2f,
        size / 2f,
        haloRadius,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.marker_photo)
            alpha = 90
        },
    )
    canvas.drawCircle(
        size / 2f,
        size / 2f,
        haloRadius,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.marker_photo)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
        },
    )
    val left = ((size - base.intrinsicWidth) / 2f).toInt()
    val top = ((size - base.intrinsicHeight) / 2f).toInt()
    base.setBounds(left, top, left + base.intrinsicWidth, top + base.intrinsicHeight)
    base.draw(canvas)
    return BitmapDrawable(context.resources, bitmap)
}

/**
 * RIC-185 : la partie pure du hitTest élargi de [PhotoPlacementHitMarker], indépendante d'osmdroid
 * et donc testable directement sans assembler un vrai MapView (voir
 * PlacementHaloHitTestTest). Un simple test de distance au carré contre le rayon du halo, appelé
 * seulement quand `Marker.hitTest` par défaut (le rectangle du pin) a déjà refusé le toucher.
 */
internal fun isWithinPlacementHalo(touchX: Float, touchY: Float, centerX: Int, centerY: Int, haloRadiusPx: Float): Boolean {
    val dx = touchX - centerX
    val dy = touchY - centerY
    return dx * dx + dy * dy <= haloRadiusPx * haloRadiusPx
}

// RIC-185 : même motif que CursorDragMarker juste en dessous (hitTest élargi au-delà du rectangle
// du pin), rayon différent : celui du halo dessiné par photoPlacementMarkerIcon
// (photoPlacementHaloRadiusPx), pas un rayon fixe en dp. C'est ce qui manquait pour que la zone de
// saisie du marqueur de placement couvre son halo visible (recette S22 du 17/09) : Marker.hitTest
// par défaut ne teste que mOrientedMarkerRect (le pin), jamais ce qui est dessiné par-dessus.
private class PhotoPlacementHitMarker(
    private val owner: MapView,
    private val haloRadiusPx: Float,
) : Marker(owner) {
    override fun hitTest(event: MotionEvent, mapView: MapView): Boolean {
        if (super.hitTest(event, mapView)) return true
        val center = owner.projection.toPixels(position, Point())
        return isWithinPlacementHalo(event.x, event.y, center.x, center.y, haloRadiusPx)
    }
}

// Same drag-and-snap gabarit as a bivouac marker, but nothing here is ever persisted: every
// snapped position during a drag is immediately reported as final via onCursorChanged (no
// preview/commit split), and re-opens the info bubble on each index change so it tracks the
// marker without waiting for the next full recomposition.
//
// RIC-185 : [draggable] à false pendant le mode placement d'une photo (voir
// [PlacementModeOverlayRules.cursorDraggable]) : le curseur reste visible à sa dernière position
// mais ne doit plus pouvoir être saisi pendant ce mode.
private fun cursorMarker(
    mapView: MapView,
    points: List<TrackPoint>,
    geoPoints: List<GeoPoint>,
    cursorIndex: Int,
    density: Float,
    onCursorChanged: (Int) -> Unit,
    cursorInfoWindow: CursorInfoWindow,
    cursorDragState: CursorDragState,
    distanceCache: TrackDistanceCache,
    photos: List<LoggedTrackPhotoEntity>,
    missingPhotoIds: Set<Long>,
    draggable: Boolean,
    inert: Boolean = false,
): Marker {
    val marker = CursorDragMarker(mapView, inert)
    marker.position = geoPoints[cursorIndex]
    marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
    marker.icon = ContextCompat.getDrawable(mapView.context, R.drawable.ic_marker_cursor)
    marker.isDraggable = draggable
    marker.setInfoWindow(null)
    // The cursor's dedicated CursorInfoWindow is opened explicitly with distance/altitude.
    // Consuming marker taps prevents osmdroid from opening its large empty default bubble on
    // the same ACTION_UP that initially placed the cursor through the track tap overlay.
    marker.setOnMarkerClickListener { _, _ -> true }

    var lastIndex = cursorIndex
    marker.setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
        override fun onMarkerDragStart(marker: Marker) {
            cursorDragState.isDragging = true
        }

        override fun onMarkerDrag(marker: Marker) {
            val current = marker.position
            val nearestIndex = TrackGeometry.nearestPointIndex(points, current.latitude, current.longitude)
            marker.position = geoPoints[nearestIndex]
            if (nearestIndex != lastIndex) {
                lastIndex = nearestIndex
                cursorInfoWindow.open(
                    cursorBubbleContent(
                        mapView.context, points, nearestIndex, distanceCache, photos, missingPhotoIds,
                    ),
                    geoPoints[nearestIndex], 0, cursorBubbleOffsetY(density),
                )
                onCursorChanged(nearestIndex)
            }
            mapView.invalidate()
        }

        override fun onMarkerDragEnd(marker: Marker) {
            cursorDragState.isDragging = false
            val nearestIndex = TrackGeometry.nearestPointIndex(
                points, marker.position.latitude, marker.position.longitude,
            )
            marker.position = geoPoints[nearestIndex]
            // Re-emit the snapped final value even if the last MOVE already reported it. This
            // gives Compose one deterministic post-drag update after a burst of MOVE callbacks.
            onCursorChanged(nearestIndex)
            mapView.invalidate()
        }
    })
    return marker
}

/**
 * RIC-23 (lot P2) : le repère du curseur du profil pour une carte qui n'est pas HikeMapView (celle de
 * la création de parcours), sans recopier ni le repère ni la bulle : mêmes [cursorMarker] (repère
 * `ic_marker_cursor`), [CursorInfoWindow] (distance, altitude, croix) et texte de la bulle
 * ([cursorBubbleContent]) que le Journal et la Planification. Inerte comme en Planification : le
 * repère ne prend aucun toucher et ne se déplace pas sur la carte, seule la croix de la bulle agit.
 * Une instance par MapView : elle porte la fenêtre de la bulle, qui est une vraie vue de la carte.
 */
internal class InertCursorLayer(private val mapView: MapView) {
    private val infoWindow = CursorInfoWindow(mapView)
    private val dragState = CursorDragState()
    private val distanceCache = TrackDistanceCache()
    private var generation = 0

    /**
     * À appeler à chaque rendu des overlays : ferme la bulle, puis rend le repère de [cursorIndex] dans
     * [points] (la liste dont le profil est tiré), ou null s'il n'y en a pas. Le repère est à ajouter
     * AVANT l'overlay d'événements, qui doit rester le dernier. [onCleared] : la croix de la bulle.
     */
    fun render(points: List<TrackPoint>, cursorIndex: Int?, onCleared: () -> Unit): Marker? {
        generation++
        infoWindow.close()
        if (cursorIndex == null || cursorIndex !in points.indices) return null
        val density = mapView.context.resources.displayMetrics.density
        val geoPoints = points.map { GeoPoint(it.latitude, it.longitude) }
        infoWindow.onCloseClick = onCleared
        val marker = cursorMarker(
            mapView, points, geoPoints, cursorIndex, density, {}, infoWindow, dragState, distanceCache,
            emptyList(), emptySet(), draggable = false, inert = true,
        )
        val content = cursorBubbleContent(mapView.context, points, cursorIndex, distanceCache, emptyList(), emptySet())
        val position = geoPoints[cursorIndex]
        val token = generation
        // Même raison que dans renderTrack : rouvrir au cadre suivant pour que notre bulle gagne. Un
        // rendu ultérieur (curseur retiré ou déplacé) invalide ce rappel.
        mapView.postDelayed({
            if (token != generation) return@postDelayed
            InfoWindow.closeAllInfoWindowsOn(mapView)
            infoWindow.open(content, position, 0, cursorBubbleOffsetY(density))
        }, 100L)
        return marker
    }

    /** Ferme la bulle à la disparition de la carte. */
    fun dispose() {
        generation++
        infoWindow.close()
    }
}

/**
 * RIC-43 (perf) : les distances cumulées de la trace affichée, calculées une fois puis réutilisées.
 *
 * cursorBubbleContent en a besoin à chaque changement d'index pendant un glissement de curseur,
 * c'est-à-dire une passe haversine complète par frame utile, sur des traces qui comptent des
 * dizaines de milliers de points. La trace affichée ne change pas en cours de glissement, et une
 * autre trace est une autre liste : l'identité de la liste suffit donc comme clé d'invalidation.
 *
 * RIC-114 : ces distances sont celles de la série commune ([TrackStatsCalculator.series]), avec
 * les coupures et les paramètres que l'écran a donnés à HikeMapView ([bind], appelé à chaque
 * rendu) : la bulle affiche la distance de l'axe du profil au même index, et le rayon des photos
 * se mesure sur la distance filtrée (les photos d'une pause tombent au même endroit). Une coupure
 * ou un paramètre qui change invalide le cache comme une autre trace.
 *
 * Mémorisé pour la durée de vie du MapView (voir HikeMapView), jamais touché hors du thread
 * principal.
 */
internal class TrackDistanceCache {
    private var breaks: Set<Int> = emptySet()
    private var parameters: TrackStatsParameters = TrackStatsParameters.DEFAULT
    private var cachedPoints: List<TrackPoint>? = null
    private var cachedDistances: DoubleArray = DoubleArray(0)
    private var cachedElevationAvailable: Boolean = true

    fun bind(seriesBreaks: Set<Int>, statsParameters: TrackStatsParameters) {
        if (seriesBreaks == breaks && statsParameters == parameters) return
        breaks = seriesBreaks
        parameters = statsParameters
        cachedPoints = null
    }

    fun distancesFor(points: List<TrackPoint>): DoubleArray {
        if (cachedPoints !== points) {
            cachedPoints = points
            val series = TrackStatsCalculator.series(points, breaks, parameters)
            cachedDistances = series.cumulativeDistanceMeters
            cachedElevationAvailable = series.smoothedElevationMeters != null || points.isEmpty()
        }
        return cachedDistances
    }

    /**
     * RIC-231 : la trace [points] a-t-elle une altitude exploitable (la série commune a une altitude
     * lissée) ? Lu sur la même série que [distancesFor], calculée une seule fois par liste de points :
     * la bulle du curseur n'affiche l'altitude d'un point que si elle existe.
     */
    fun elevationAvailableFor(points: List<TrackPoint>): Boolean {
        distancesFor(points)
        return cachedElevationAvailable
    }
}

// RIC-188 (lot 1 i18n) : les deux niveaux restent deux ressources et non une seule, parce que le
// format de la distance seule (map_cursor_bubble_distance_km_format) est partagé avec le Bilan,
// StatsRows et TotalsCapsule : les fusionner ici obligerait à le dupliquer là-bas. Chacun est
// désormais un vrai format à trous, plus aucune concaténation Kotlin.
private fun cursorBubbleText(
    context: Context,
    points: List<TrackPoint>,
    index: Int,
    distanceCache: TrackDistanceCache,
): String {
    val distanceKm = distanceCache.distancesFor(points)[index] / 1000.0
    // RIC-231 : une trace sans altitude exploitable (aucune, ou la même partout) n'a pas d'altitude à
    // montrer sous le curseur : un 0 m ne serait pas une mesure.
    val altitude = points[index].elevationMeters?.roundToInt()?.takeIf { distanceCache.elevationAvailableFor(points) }
    val distanceText = context.getString(R.string.map_cursor_bubble_distance_km_format, formatKm1(distanceKm))
    return if (altitude != null) {
        context.getString(
            R.string.map_cursor_bubble_distance_altitude_format,
            distanceText,
            formatGroupedInt(altitude),
        )
    } else {
        distanceText
    }
}

// RIC-43 : distance en mètres réels (pas en points de trace, dont la densité varie) : une photo
// est jugée « au curseur » si elle tombe à moins de CURSOR_BUBBLE_PHOTO_RADIUS_METERS le long de
// la trace.
//
// 20 m et non 100 m comme au premier jet : à 100 m le carrousel rassemblait des photos prises à
// des endroits que le marcheur distingue parfaitement, ce qui revenait à répondre « voilà les
// photos du coin » à une question qui porte sur un point précis. Vingt mètres, c'est la portée de
// ce qu'on appelle « ici » en rando : au-delà, ce n'est plus le même endroit.
private const val CURSOR_BUBBLE_PHOTO_RADIUS_METERS = 20.0

/**
 * RIC-43 : ce que la bulle a à montrer au point [index] : la ligne distance/altitude, et les photos
 * qui tombent assez près pour lui appartenir.
 *
 * Toutes les photos du rayon, et non plus seulement la plus proche : c'est ce qui donne son contenu
 * au carrousel. Un pin de cluster place le curseur sur la première photo de son groupe (voir
 * photoClusterMarker), et le rayon reprend alors exactement les mêmes, sans que la bulle ait
 * besoin de connaître le regroupement, qui est une affaire de pixels d'écran, donc de zoom.
 *
 * RIC-181 : ce raisonnement au rayon tenait pour un marqueur simple, mais pas pour un CLUSTER : à
 * un zoom éloigné, deux photos regroupées à l'écran (quelques dizaines de pixels) peuvent être
 * distantes de bien plus que [CURSOR_BUBBLE_PHOTO_RADIUS_METERS] sur le terrain réel, et le rayon
 * n'en montrait alors qu'une poignée, jamais tout le groupe. [explicitPhotoIds], posé par
 * [photoClusterMarker] via [ActiveClusterState], court-circuite le rayon dans ce cas : la bulle
 * montre alors EXACTEMENT ce groupe, dans l'ordre [PhotoDisplayOrder], quelle que soit la distance
 * réelle entre ses membres.
 *
 * L'ordre est celui de [photos] (rayon) ou de [PhotoDisplayOrder] (cluster), c'est-à-dire celui du
 * bandeau et de la galerie (chronologique) : feuilleter ici et feuilleter là-bas doivent donner la
 * même suite.
 */
internal fun cursorBubbleContent(
    context: Context,
    points: List<TrackPoint>,
    index: Int,
    distanceCache: TrackDistanceCache,
    photos: List<LoggedTrackPhotoEntity>,
    missingPhotoIds: Set<Long>,
    explicitPhotoIds: Set<Long>? = null,
): CursorBubbleContent {
    val text = cursorBubbleText(context, points, index, distanceCache)
    if (photos.isEmpty()) return CursorBubbleContent(text)

    // present : les photos à montrer, déjà dans l'ordre d'affichage voulu, expurgées de celles dont
    // la copie locale a disparu. closestId : celle qui doit s'ouvrir en premier.
    val present: List<LoggedTrackPhotoEntity>
    val closestId: Long
    val anyMatchedBeforeMissingFilter: Boolean
    if (explicitPhotoIds != null) {
        // positionPointIndex != null en plus de l'appartenance au groupe : une photo a pu perdre
        // sa position (repositionnement, retrait de la carte) entre le tap qui a ouvert ce cluster
        // et ce rendu-ci ; sans cette garde elle resterait dans `present` mais sans quoi construire
        // photoPointIndices plus bas.
        val cluster = photos.filter { it.id in explicitPhotoIds && it.positionPointIndex != null }
            .sortedWith(PhotoDisplayOrder)
        anyMatchedBeforeMissingFilter = cluster.isNotEmpty()
        present = cluster.filterNot { it.id in missingPhotoIds }
        // La photo actuellement au curseur (voir photoClusterMarker/onCarouselPhotoChanged) plutôt
        // que systématiquement la première du groupe : après un balayage, c'est elle qui doit
        // rester affichée, pas celle par laquelle le cluster s'est ouvert.
        closestId = present.firstOrNull { it.positionPointIndex == index }?.id ?: present.firstOrNull()?.id ?: -1L
    } else {
        val cumulative = distanceCache.distancesFor(points)
        val cursorDistance = cumulative[index]
        val nearby = photos.mapNotNull { photo ->
            val pointIndex = photo.positionPointIndex?.takeIf { it in cumulative.indices } ?: return@mapNotNull null
            val gap = abs(cumulative[pointIndex] - cursorDistance)
            if (gap > CURSOR_BUBBLE_PHOTO_RADIUS_METERS) null else photo to gap
        }
        anyMatchedBeforeMissingFilter = nearby.isNotEmpty()
        val closest = nearby.minByOrNull { (_, gap) -> gap }?.first
        present = nearby.map { (photo, _) -> photo }.filterNot { it.id in missingPhotoIds }
        closestId = closest?.id ?: -1L
    }
    if (!anyMatchedBeforeMissingFilter) return CursorBubbleContent(text)
    // RIC-43 : plus rien à montrer, mais il y avait bien une photo ici. La bulle le dit au lieu de
    // se taire : un silence serait indiscernable de « il n'y en a jamais eu ».
    if (present.isEmpty()) return CursorBubbleContent(text, photoMissing = true)
    return CursorBubbleContent(
        text = text,
        photoFiles = present.map { photo -> LoggedTrackPhotoStore.resolve(context, photo.filePath) },
        // RIC-143/144 : parallèle à photoFiles, comme photoTimes juste en dessous. La bulle affiche
        // la zone recadrée et rien d'autre, au même titre que les vignettes et la visionneuse : une
        // photo recadrée dans le bandeau mais entière sur la carte serait deux photos différentes.
        photoAdjustments = present.map { photo -> photo.adjustments },
        // Parallèle à photoFiles, un élément par photo du lot : c'est ce qui permet à l'heure
        // affichée de suivre le carrousel sans que la bulle ait à retenir les entités.
        photoTimes = AppLocale.of(context).let { locale ->
            present.map { photo -> photo.takenAtMillis?.let { formatPhotoTimeOfDay(it, locale) } }
        },
        // RIC-170 : même principe, pour la légende sous la vignette. Une entrée nulle ou blanche
        // vaut « pas de légende », la bulle la masque alors (voir CursorInfoWindow.showCurrentPhoto).
        photoCaptions = present.map { photo -> photo.caption },
        // RIC-181 : uniquement pour un cluster (voir CursorInfoWindow.onCarouselPhotoChanged) : un
        // marqueur simple garde le comportement d'avant, le balayage n'y déplace jamais le curseur.
        photoPointIndices = if (explicitPhotoIds != null) present.map { photo -> photo.positionPointIndex!! } else emptyList(),
        initialPhotoIndex = present.indexOfFirst { photo -> photo.id == closestId }.coerceAtLeast(0),
    )
}

/**
 * RIC-43 : l'heure de prise de vue telle que la bulle du curseur la montre.
 *
 * Même forme que partout ailleurs dans l'app (JournalScreen.formatTimeOfDay, les jours de trek,
 * les dates de sortie) : heure courte localisée, dans le fuseau du téléphone (« 19:00 » en
 * français, « 7:00 PM » en anglais depuis RIC-187). Rien n'est affiché quand takenAtMillis est nul
 * : une photo sans EXIF exploitable ne doit pas se voir attribuer une heure qui serait celle de son
 * import.
 *
 * Le fuseau est appliqué à chaque appel plutôt que figé dans le formateur : celui-ci vit aussi
 * longtemps que le process, et l'app peut très bien changer de fuseau entre deux (voyage, passage
 * à l'heure d'été) sans être relancée. RIC-187 : la locale l'est aussi, pour la même raison (un
 * changement de langue dans les réglages système n'a pas besoin de relancer l'app pour se voir ici).
 *
 * RIC-245 : [locale] est la locale des dates de l'app (AppLocale.of, l'appelant a un Context), et
 * non plus Locale.getDefault().
 */
internal fun formatPhotoTimeOfDay(takenAtMillis: Long, locale: Locale): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        .withLocale(locale)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(takenAtMillis))

// Negative: lifts the bubble's anchor above the marker's own geo point by roughly the pin's
// rendered height, so the bubble sits above the pin instead of covering it (and blocking drags).
private fun cursorBubbleOffsetY(density: Float): Int = -(CURSOR_MARKER_HEIGHT_DP * density).toInt()

internal data class CursorBubbleContent(
    val text: String,
    // Vide quand aucune photo n'est assez proche. Plusieurs entrées quand plusieurs le sont : la
    // vignette devient alors parcourable, avec un compteur.
    val photoFiles: List<File> = emptyList(),
    // RIC-143/144 : même taille et même ordre que photoFiles, une entrée valant PhotoAdjustments.NONE
    // pour une photo jamais ajustée, c'est-à-dire l'écrasante majorité.
    val photoAdjustments: List<PhotoAdjustments> = emptyList(),
    // Même taille et même ordre que photoFiles, une entrée nulle valant « heure inconnue ». Une
    // liste parallèle plutôt qu'une liste de paires : seule photoFiles est manipulée par le
    // carrousel, et les heures n'y interviennent qu'au moment de composer la ligne de texte.
    val photoTimes: List<String?> = emptyList(),
    // RIC-170 : même taille et même ordre que photoFiles, une entrée nulle ou blanche valant
    // « pas de légende ».
    val photoCaptions: List<String?> = emptyList(),
    // RIC-181 : même taille et même ordre que photoFiles, l'index de trace de chaque photo.
    // Peuplée SEULEMENT quand la bulle vient d'un cluster (voir cursorBubbleContent) : c'est ce qui
    // permet à CursorInfoWindow de déplacer le curseur quand on balaie le carrousel, sans changer le
    // comportement du carrousel d'un marqueur simple (liste vide, voir onCarouselPhotoChanged).
    val photoPointIndices: List<Int> = emptyList(),
    val initialPhotoIndex: Int = 0,
    val photoMissing: Boolean = false,
)

/**
 * RIC-43 : le côté de la vignette dans la bulle du curseur.
 *
 * Elle faisait 48 dp, soit une miniature qui disait « il y a une photo ici » sans permettre de
 * reconnaître laquelle. Or c'est en promenant le curseur le long de la trace qu'on retrouve une
 * photo : la vignette doit être assez grande pour être identifiée d'un coup d'œil, quitte à ce que
 * la bulle prenne de la place. Un tap dessus ouvre la visionneuse plein écran.
 *
 * Calculée en fraction de l'écran plutôt qu'en dp figés, parce que « 20 % de l'écran » est ce qui
 * a du sens ici : la même valeur en dp serait envahissante sur un petit téléphone et timide sur
 * une tablette. Rapportée au plus grand côté, ce qui a la propriété utile de ne pas changer quand
 * le téléphone pivote : la bulle garde exactement la même taille en portrait et en paysage.
 *
 * Bornée aux deux extrémités : en dessous du minimum on retombe sur la miniature qu'on cherchait à
 * quitter, et au-dessus du maximum la bulle mange l'écran d'une tablette au lieu de s'y poser.
 */
private const val CURSOR_BUBBLE_PHOTO_SCREEN_FRACTION = 0.20f
private const val CURSOR_BUBBLE_PHOTO_MIN_DP = 88f
private const val CURSOR_BUBBLE_PHOTO_MAX_DP = 168f

private fun cursorBubblePhotoSidePx(metrics: DisplayMetrics): Int {
    val longestSidePx = max(metrics.widthPixels, metrics.heightPixels).toFloat()
    return (longestSidePx * CURSOR_BUBBLE_PHOTO_SCREEN_FRACTION)
        .coerceIn(CURSOR_BUBBLE_PHOTO_MIN_DP * metrics.density, CURSOR_BUBBLE_PHOTO_MAX_DP * metrics.density)
        .toInt()
}

// Minimal InfoWindow (osmdroid's marker-anchored bubble mechanism: it repositions itself on
// every pan/zoom, so the bubble tracks the marker without any Compose-side involvement) showing
// a distance/altitude readout, plus the thumbnail of the nearest photo when one falls close
// enough to the cursor (RIC-43). Reused across the whole HikeMapView lifetime rather than
// recreated per render, since InfoWindow owns a real child View added to the MapView.
private class CursorInfoWindow(mapView: MapView) : InfoWindow(R.layout.map_cursor_bubble, mapView) {
    // RIC-43 : réassignés à chaque renderTrack (voir plus haut) plutôt que passés au constructeur :
    // cette fenêtre est un remember() unique pour toute la durée de vie de HikeMapView, alors que
    // les callbacks dépendent de currentPhotos/du contexte de la recomposition courante.
    var onPhotoClick: (File) -> Unit = {}
    var onCloseClick: () -> Unit = {}

    // RIC-181 : balayer le carrousel d'un cluster déplace le curseur sur la photo affichée (spec) :
    // c'est cet appel qui prévient renderTrack, exactement comme onCursorChanged le fait pour un
    // glissement du marqueur curseur. Vide (photoPointIndices) pour un carrousel de marqueur simple,
    // voir cursorBubbleContent : ce callback n'y est alors jamais invoqué.
    var onCarouselPhotoChanged: (Int) -> Unit = {}

    // Le lot courant du carrousel et la page affichée. Rechargés à chaque onOpen, c'est-à-dire à
    // chaque déplacement du curseur : changer d'endroit sur la trace, c'est changer de lot.
    private var photoFiles: List<File> = emptyList()
    private var photoAdjustments: List<PhotoAdjustments> = emptyList()
    // RIC-181 : parallèle à photoFiles, voir CursorBubbleContent.photoPointIndices.
    private var photoPointIndices: List<Int> = emptyList()
    private var photoIndex = 0

    // RIC-43 : la ligne distance/altitude nue, et les heures de prise de vue du lot. Retenues
    // séparément parce que le texte affiché est la somme des deux et se recompose à chaque
    // feuilletage : sans la version nue, chaque swipe empilerait une heure de plus.
    private var baseText: String = ""
    private var photoTimes: List<String?> = emptyList()

    // RIC-170 : même raison que photoTimes ci-dessus, pour la légende sous la vignette.
    private var photoCaptions: List<String?> = emptyList()

    private val textView = mView.findViewById<TextView>(R.id.cursor_bubble_text)
    private val photoFrame = mView.findViewById<View>(R.id.cursor_bubble_photo_frame)
    private val photoView = mView.findViewById<ImageView>(R.id.cursor_bubble_photo)
    private val counterView = mView.findViewById<TextView>(R.id.cursor_bubble_counter)
    private val captionView = mView.findViewById<TextView>(R.id.cursor_bubble_caption)

    // Le seuil au-delà duquel un glissement est un feuilletage et non un tap qui a bougé : celui
    // du système, exactement celui qu'utilise un ViewPager, plutôt qu'une valeur inventée ici.
    private val pagingSlop = ViewConfiguration.get(mapView.context).scaledPagingTouchSlop

    // Taille fixée ici et non dans le layout XML : elle se calcule sur l'écran réel (voir
    // cursorBubblePhotoSidePx), ce qu'une dimension figée en dp ne sait pas faire. Une fois, à la
    // construction : la formule ne dépend pas de l'orientation, il n'y a donc rien à recalculer
    // quand le téléphone pivote.
    init {
        val side = cursorBubblePhotoSidePx(mapView.resources.displayMetrics)
        photoView.layoutParams = photoView.layoutParams.apply {
            width = side
            height = side
        }
        // RIC-170 : la légende ne déborde jamais la largeur de la vignette, qui est elle-même
        // calculée sur l'écran réel (voir cursorBubblePhotoSidePx) : une valeur figée en dp ne le
        // pourrait pas.
        captionView.maxWidth = side
        mView.findViewById<View>(R.id.cursor_bubble_close).setOnClickListener { onCloseClick() }
        // Le tap reste un vrai clic de View (accessibilité, retour sonore) ; le listener de touche
        // ci-dessous ne fait que décider si le geste était un tap ou un feuilletage.
        photoView.setOnClickListener { photoFiles.getOrNull(photoIndex)?.let(onPhotoClick) }
        installSwipeGesture()
    }

    /**
     * RIC-43 : le feuilletage du carrousel, à la main.
     *
     * Un ViewPager2 ou un RecyclerView ferait le même travail mieux, mais chacun demanderait
     * d'introduire une dépendance et un adaptateur pour piloter deux ImageView dans une bulle de
     * 150 pixels de côté. Le geste attendu se résume à « quel côté, et assez loin ? » : trois
     * branches d'un onTouch, sans inertie ni animation de page, suffisent à l'exprimer.
     *
     * requestDisallowInterceptTouchEvent : la bulle est une vue enfant du MapView, qui interprète
     * tout glissement horizontal comme un déplacement de carte. Sans ça, feuilleter ferait
     * défiler la carte sous la bulle.
     */
    private fun installSwipeGesture() {
        photoView.setOnTouchListener(object : View.OnTouchListener {
            private var downX = 0f
            private var downY = 0f

            override fun onTouch(view: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP -> {
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                        val dx = event.x - downX
                        val dy = event.y - downY
                        // Horizontal franc et dominant : un glissement vertical appartient à la
                        // carte, et un petit tremblement à un tap.
                        val isSwipe = photoFiles.size > 1 && abs(dx) > pagingSlop && abs(dx) > abs(dy)
                        if (isSwipe) {
                            // Borné plutôt que circulaire : le compteur annonce « 2/5 », donc les
                            // extrémités doivent se sentir comme des extrémités.
                            photoIndex = (photoIndex + if (dx < 0) 1 else -1).coerceIn(photoFiles.indices)
                            showCurrentPhoto()
                            // RIC-181 : carrousel d'un cluster (photoPointIndices non vide, voir
                            // cursorBubbleContent) : le curseur suit la photo affichée. getOrNull et
                            // non l'index direct : un marqueur simple laisse cette liste vide, et
                            // c'est justement ce qui garde son comportement d'avant (rien à suivre).
                            photoPointIndices.getOrNull(photoIndex)?.let(onCarouselPhotoChanged)
                        } else if (abs(dx) <= pagingSlop && abs(dy) <= pagingSlop) {
                            view.performClick()
                        }
                    }
                    MotionEvent.ACTION_CANCEL -> view.parent?.requestDisallowInterceptTouchEvent(false)
                }
                return true
            }
        })
    }

    /**
     * RIC-43 : la ligne du haut de la bulle : distance et altitude du curseur, puis l'heure de la
     * photo montrée en dessous quand on la connaît.
     *
     * Sur la même ligne et non sous la vignette : c'est le même registre d'information (où, à
     * quelle altitude, à quelle heure), et la bulle n'a pas de place à donner à une ligne de plus.
     * Suit le carrousel, d'où l'appel depuis [showCurrentPhoto] et pas seulement depuis [onOpen] :
     * feuilleter change de photo, donc d'heure.
     */
    private fun renderBubbleText() {
        val time = photoTimes.getOrNull(photoIndex)
        textView.text = if (time == null) {
            baseText
        } else {
            mView.context.getString(R.string.map_cursor_bubble_text_with_time_format, baseText, time)
        }
    }

    private fun showCurrentPhoto() {
        renderBubbleText()
        val file = photoFiles.getOrNull(photoIndex) ?: return
        photoView.scaleType = ImageView.ScaleType.CENTER_CROP
        // error() en plus du chemin : le fichier peut avoir disparu entre le relevé de
        // missingPhotoIds et l'ouverture de la bulle, ou être présent mais illisible. Sans ce
        // repli, Coil laisserait simplement la miniature précédente à l'écran.
        // RIC-143/144 : le même mécanisme de rendu que partout ailleurs (voir adjustedBy) : cette
        // bulle est une View et non un composable, mais `load` construit le même ImageRequest.
        photoView.load(file) {
            error(R.drawable.ic_photo_missing)
            adjustedBy(photoAdjustments.getOrNull(photoIndex) ?: PhotoAdjustments.NONE)
        }
        photoView.contentDescription = null
        if (photoFiles.size > 1) {
            counterView.visibility = View.VISIBLE
            counterView.text = mView.context.getString(
                R.string.map_cursor_bubble_photo_counter_format,
                photoIndex + 1,
                photoFiles.size,
            )
        } else {
            counterView.visibility = View.GONE
        }
        // RIC-170 : masquée quand cette photo n'a pas de légende, jamais un texte vide affiché.
        val caption = photoCaptions.getOrNull(photoIndex)?.trim()
        if (caption.isNullOrEmpty()) {
            captionView.visibility = View.GONE
        } else {
            captionView.visibility = View.VISIBLE
            captionView.text = caption
        }
    }

    override fun onOpen(item: Any?) {
        val content = item as? CursorBubbleContent ?: return
        baseText = content.text
        photoFiles = content.photoFiles
        photoAdjustments = content.photoAdjustments
        photoTimes = content.photoTimes
        photoCaptions = content.photoCaptions
        photoPointIndices = content.photoPointIndices
        photoIndex = content.initialPhotoIndex.coerceIn(0, (content.photoFiles.size - 1).coerceAtLeast(0))
        // Posé tout de suite : les deux branches sans photo affichable en restent là, et celle qui
        // en a une le repose avec l'heure via showCurrentPhoto.
        renderBubbleText()
        when {
            content.photoFiles.isNotEmpty() -> {
                photoFrame.visibility = View.VISIBLE
                photoView.isClickable = true
                showCurrentPhoto()
            }
            // RIC-43 : la copie locale a disparu. La bulle le dit au lieu de faire comme s'il n'y
            // avait jamais eu de photo ici : la ligne, elle, survit (voir RIC-151).
            content.photoMissing -> {
                photoFrame.visibility = View.VISIBLE
                counterView.visibility = View.GONE
                captionView.visibility = View.GONE
                photoView.scaleType = ImageView.ScaleType.CENTER_INSIDE
                photoView.setImageResource(R.drawable.ic_photo_missing)
                photoView.contentDescription = mView.context.getString(R.string.photo_msg_missing_photo)
                photoView.isClickable = false
            }
            else -> {
                photoFrame.visibility = View.GONE
                counterView.visibility = View.GONE
                captionView.visibility = View.GONE
                photoView.setImageDrawable(null)
                photoView.contentDescription = null
                photoView.isClickable = false
            }
        }
    }

    override fun onClose() = Unit
}

// The visible pin stays the same 40 dp gabarit as a bivouac, while a modest invisible 56 dp
// touch target makes long-press-and-drag dependable. Only touches beginning in this circle are
// consumed; pan and pinch gestures elsewhere remain MapView's responsibility.
// RIC-23 (lot P1) : [inert] (Planification) : aucun toucher ne le concerne, il ne fait que s'afficher ;
// les gestes qui tombent dessus vont au tracé et aux bivouacs, comme s'il n'était pas là.
private class CursorDragMarker(private val owner: MapView, private val inert: Boolean = false) : Marker(owner) {
    override fun hitTest(event: MotionEvent, mapView: MapView): Boolean {
        if (inert) return false
        if (super.hitTest(event, mapView)) return true
        val center = owner.projection.toPixels(position, Point())
        val radius = CURSOR_HIT_RADIUS_DP * owner.resources.displayMetrics.density
        val dx = event.x - center.x
        val dy = event.y - center.y
        return dx * dx + dy * dy <= radius * radius
    }
}

private fun endpointMarkers(mapView: MapView, points: List<TrackPoint>): List<Marker> {
    val first = points.first()
    val last = points.last()
    val isLoop = TrackGeometry.isLoop(points, LOOP_THRESHOLD_METERS)

    return if (isLoop) {
        listOf(marker(mapView, first, R.drawable.ic_marker_start_finish))
    } else {
        listOf(
            marker(mapView, first, R.drawable.ic_marker_start),
            marker(mapView, last, R.drawable.ic_marker_finish),
        )
    }
}

/**
 * RIC-139 (retouche recette) : une trace est-elle assez longue pour porter des flèches de
 * direction.
 *
 * Ne filtre plus sur [TrackGeometry.isLoop]. Cette restriction, héritée de BIV-46, réservait les
 * flèches aux boucles (départ = arrivée) au motif que c'est là que le marqueur de départ/arrivée
 * confondu laisse la direction ambiguë. C'était en réalité la cause du bug remonté en recette
 * (« aucune flèche sur le détail Journal d'un trek multi-jours ») : ce n'est PAS un défaut du
 * chemin de rendu multi-jours du Journal, [directionArrowMarkers] reçoit toujours `points`/
 * `geoPoints` déjà concaténés sur toute la trace (voir renderTrack, identique pour Planification) ;
 * la trace multi-jours testée en recette n'était simplement pas une boucle au sens global (elle ne
 * revient pas à son point de départ), et une trace point-à-point mono-jour aurait exactement le
 * même sort avec l'ancien filtre. Le sens de parcours est utile sur n'importe quelle trace assez
 * longue pour s'y perdre en cours de route, boucle ou non ; l'ambiguïté départ/arrivée que
 * [TrackGeometry.isLoop] visait reste résolue par endpointMarkers (pins distincts hors boucle).
 */
internal fun directionArrowsEligible(points: List<TrackPoint>): Boolean = points.size >= 3

// [tintColor] recolors the whole icon (losing its white outline in exchange) for multi-trace mode,
// where each trace's arrows need to match its own line color rather than the single-track default
// blue.
private fun directionArrowMarkers(
    mapView: MapView,
    points: List<TrackPoint>,
    geoPoints: List<GeoPoint>,
    tintColor: Int? = null,
    // RIC-146 lot 7 (brief Partie E) : mode Analyse, flèche blanche à liseré sombre plutôt que la
    // teinte bleue par défaut (voir ic_track_arrow_neutral), qui se confondait avec les palettes de
    // coloration du tracé. Exclusif avec [tintColor] : aucun appelant ne passe les deux (le
    // multi-traces, seul à teinter, ne connaît pas le mode Analyse).
    neutral: Boolean = false,
): List<Marker> {
    if (!directionArrowsEligible(points)) return emptyList()
    // RIC-114 : distance brute volontairement, et non la série commune : elle ne sert qu'à
    // orienter les flèches (géométrie), jamais à afficher une statistique.
    val cumulative = TrackGeometry.cumulativeDistancesMeters(points)
    if (cumulative.last() <= 0) return emptyList()

    // RIC-139 : une seule passe de projection pour toute la trace, puis un placement purement
    // écran. Passer par les pixels plutôt que par une résolution en mètres par pixel n'est pas un
    // détour : c'est ce qui rend l'espacement juste sur une trace repliée, où deux points éloignés
    // sur le terrain se retrouvent côte à côte à l'écran.
    val projection = mapView.projection
    val size = geoPoints.size
    val screenX = DoubleArray(size)
    val screenY = DoubleArray(size)
    val scratch = Point()
    for (i in 0 until size) {
        projection.toPixels(geoPoints[i], scratch)
        screenX[i] = scratch.x.toDouble()
        screenY[i] = scratch.y.toDouble()
    }

    val density = mapView.resources.displayMetrics.density
    val indices = directionArrowIndices(
        screenX = screenX,
        screenY = screenY,
        viewportWidthPx = mapView.width.toDouble(),
        viewportHeightPx = mapView.height.toDouble(),
        marginPx = (ARROW_VIEWPORT_MARGIN_DP * density).toDouble(),
        minSeparationPx = (ARROW_MIN_SEPARATION_DP * density).toDouble(),
        maxArrows = ARROW_MAX_VISIBLE,
    )

    return indices.mapNotNull { index ->
        val screenRotation = projectedTangentRotation(mapView, geoPoints, cumulative, index)
            ?: return@mapNotNull null
        Marker(mapView).apply {
            position = geoPoints[index]
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            val iconRes = if (neutral) R.drawable.ic_track_arrow_neutral else R.drawable.ic_track_arrow
            icon = ContextCompat.getDrawable(mapView.context, iconRes)?.mutate()?.also { drawable ->
                if (tintColor != null) DrawableCompat.setTint(drawable, tintColor)
            }
            // Projection pixels already include the current map orientation. A flat marker uses
            // a screen-space rotation; osmdroid applies the negative of the supplied bearing.
            setFlat(true)
            rotation = screenRotation
            // Purely decorative: consume taps instead of popping an empty default info window.
            setInfoWindow(null)
            setOnMarkerClickListener { _, _ -> false }
        }
    }
}

/**
 * RIC-139 : où poser les flèches de direction, en coordonnées écran et rien d'autre.
 *
 * Extraite du composable pour être testable seule : c'est ici que vit toute la règle de placement,
 * [directionArrowMarkers] ne fait plus que projeter la trace et fabriquer les marqueurs.
 *
 * Le parcours se fait le long du tracé DESSINÉ, en additionnant les longueurs écran segment par
 * segment, et une flèche tombe tous les [ARROW_SPACING_SCREEN_FRACTION] de largeur visible. C'est
 * ce qui donne la même densité de flèches à tous les zooms : en zoomant, un même quart d'écran
 * couvre moins de terrain, donc les flèches se rapprochent en mètres et restent aussi lisibles.
 *
 * Trois filtres ensuite :
 *  - hors cadre (moins [marginPx] sur chaque bord) : rien à montrer là, et une flèche coupée par
 *    le bord se lit mal. C'est aussi ce qui borne le coût : zoomé sur un lacet, seule la portion
 *    visible produit des marqueurs, pas les 100 km de la trace.
 *  - trop près de la flèche PRÉCÉDENTE, à moins de [minSeparationPx] : le cas du lacet serré, où
 *    un quart d'écran le long du tracé ne fait que quelques pixels en ligne droite. Comparée à la
 *    précédente retenue seulement, jamais à toutes : sur un aller-retour, les flèches de l'aller et
 *    du retour doivent pouvoir se côtoyer en pointant en sens inverse, c'est voulu.
 *  - au-delà de [maxArrows], on s'arrête.
 *
 * Cas d'une trace plus courte que l'espacement (une petite boucle vue de loin) : le parcours ne
 * franchirait aucun seuil et la trace n'aurait aucune flèche, alors que c'est justement une boucle,
 * donc le cas où la direction est ambiguë. Une flèche unique est alors posée au milieu du tracé.
 *
 * @return les index de points de la trace où poser une flèche, dans l'ordre du parcours.
 */
internal fun directionArrowIndices(
    screenX: DoubleArray,
    screenY: DoubleArray,
    viewportWidthPx: Double,
    viewportHeightPx: Double,
    marginPx: Double,
    minSeparationPx: Double,
    maxArrows: Int,
): List<Int> {
    val size = minOf(screenX.size, screenY.size)
    if (size < 3 || viewportWidthPx <= 0 || viewportHeightPx <= 0 || maxArrows <= 0) return emptyList()
    val spacingPx = viewportWidthPx * ARROW_SPACING_SCREEN_FRACTION
    if (spacingPx <= 0) return emptyList()

    fun visible(i: Int): Boolean =
        screenX[i] >= marginPx && screenX[i] <= viewportWidthPx - marginPx &&
            screenY[i] >= marginPx && screenY[i] <= viewportHeightPx - marginPx

    val result = mutableListOf<Int>()
    var travelled = 0.0
    // Le premier seuil à un demi-intervalle : une flèche posée dès le premier quart d'écran
    // tomberait sur le marqueur de départ/arrivée de la boucle, qui occupe déjà cet endroit.
    var nextThreshold = spacingPx / 2
    var lastKeptIndex = -1

    for (i in 1 until size) {
        travelled += hypot(screenX[i] - screenX[i - 1], screenY[i] - screenY[i - 1])
        if (travelled < nextThreshold) continue
        // Repart de la position réelle et non du seuil franchi : sur un segment GPX très long
        // (points espacés), caler le seuil suivant sur le seuil théorique ferait tomber les
        // flèches suivantes en rafale sur les quelques points d'après.
        nextThreshold = travelled + spacingPx
        if (!visible(i)) continue
        if (lastKeptIndex >= 0) {
            val gap = hypot(screenX[i] - screenX[lastKeptIndex], screenY[i] - screenY[lastKeptIndex])
            if (gap < minSeparationPx) continue
        }
        result += i
        lastKeptIndex = i
        if (result.size >= maxArrows) return result
    }

    if (result.isEmpty()) {
        val middle = indexAtHalfScreenLength(screenX, screenY, size)
        if (middle != null && visible(middle)) result += middle
    }
    return result
}

/** Le point du tracé qui coupe sa longueur écran en deux, ou null si le tracé est ponctuel. */
private fun indexAtHalfScreenLength(screenX: DoubleArray, screenY: DoubleArray, size: Int): Int? {
    var total = 0.0
    for (i in 1 until size) total += hypot(screenX[i] - screenX[i - 1], screenY[i] - screenY[i - 1])
    if (total <= 0.0) return null
    var travelled = 0.0
    for (i in 1 until size) {
        travelled += hypot(screenX[i] - screenX[i - 1], screenY[i] - screenY[i - 1])
        if (travelled >= total / 2) return i
    }
    return size / 2
}

// Looks a fixed distance before/after [index] (rather than at its immediate neighbors) so a
// switchback or GPS jitter right at that point doesn't flip the arrow against the trace's actual
// direction of travel over the surrounding stretch.
private fun projectedTangentRotation(
    mapView: MapView,
    geoPoints: List<GeoPoint>,
    cumulative: DoubleArray,
    index: Int,
): Float? {
    val center = cumulative[index]
    val beforeIndex = nearestIndexForDistance(cumulative, (center - ARROW_BEARING_WINDOW_METERS).coerceAtLeast(0.0))
    val afterIndex = nearestIndexForDistance(cumulative, (center + ARROW_BEARING_WINDOW_METERS).coerceAtMost(cumulative.last()))
    if (beforeIndex == afterIndex) return null
    val beforePx = mapView.projection.toPixels(geoPoints[beforeIndex], Point())
    val afterPx = mapView.projection.toPixels(geoPoints[afterIndex], Point())
    val dx = (afterPx.x - beforePx.x).toDouble()
    val dy = (afterPx.y - beforePx.y).toDouble()
    if (dx * dx + dy * dy < 4.0) return null
    val clockwiseFromUp = Math.toDegrees(atan2(dx, -dy))
    return (-clockwiseFromUp).toFloat()
}

private fun nearestIndexForDistance(cumulative: DoubleArray, targetDistance: Double): Int {
    var lo = 0
    var hi = cumulative.lastIndex
    while (lo < hi) {
        val mid = (lo + hi) / 2
        if (cumulative[mid] < targetDistance) lo = mid + 1 else hi = mid
    }
    if (lo > 0 && abs(cumulative[lo - 1] - targetDistance) <= abs(cumulative[lo] - targetDistance)) return lo - 1
    return lo
}

/** RIC-23 (lots R2 et R3) : un repère « ! » inerte à chacun des [starts], même icône, ancrage et description qu'en création. */
internal fun addDifficultMarkers(mapView: MapView, starts: List<TrackPoint>) {
    if (starts.isEmpty()) return
    val description = mapView.context.getString(R.string.route_difficult_marker_description)
    for (start in starts) {
        mapView.overlays.add(
            marker(mapView, start, R.drawable.ic_marker_difficult, touchTransparent = true).apply {
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                title = description
            },
        )
    }
}

/**
 * RIC-23 : [touchTransparent] pour l'écran de création de parcours : le marqueur ne répond jamais à
 * un toucher (voir [TouchTransparentMarker]). Faux partout ailleurs : comportement inchangé.
 */
internal fun marker(mapView: MapView, point: TrackPoint, iconRes: Int, touchTransparent: Boolean = false): Marker =
    (if (touchTransparent) TouchTransparentMarker(mapView) else Marker(mapView)).apply {
        position = GeoPoint(point.latitude, point.longitude)
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        icon = ContextCompat.getDrawable(mapView.context, iconRes)
        // Endpoint pins are labels, not controls. Let taps near them be handled by the track
        // cursor overlay without opening osmdroid's oversized default speech bubble.
        setInfoWindow(null)
        setOnMarkerClickListener { _, _ -> false }
    }

/**
 * RIC-23 : un Marker ordinaire reçoit les touchers de son rectangle d'icône, et, constaté dans le
 * bytecode d'osmdroid 6.1.20, il en consomme deux même sans écouteur ni glissement : `onLongPress`
 * rend `hitTest` quel que soit [Marker.isDraggable], et `onSingleTapConfirmed` rend la valeur de
 * l'écouteur de clic (un écouteur rendant false laisse passer l'appui court, pas l'appui long).
 * `hitTest` toujours faux rend false aux deux, et à `onTouchEvent` (non glissable) : le toucher
 * descend vers les overlays du dessous. L'overlay d'événements de l'écran de création, ajouté en
 * dernier, reçoit de toute façon les touchers en premier (osmdroid dispatche du dernier overlay au
 * premier, voir le commentaire RIC-185).
 */
private class TouchTransparentMarker(mapView: MapView) : Marker(mapView) {
    override fun hitTest(event: MotionEvent, mapView: MapView): Boolean = false
}

internal fun fitToTrack(mapView: MapView, points: List<GeoPoint>, visibleHeightPx: Int, topInsetPx: Int = 0) {
    val boundingBox = if (points.size == 1) {
        val p = points.first()
        BoundingBox(
            p.latitude + SINGLE_POINT_SPAN_DEGREES,
            p.longitude + SINGLE_POINT_SPAN_DEGREES,
            p.latitude - SINGLE_POINT_SPAN_DEGREES,
            p.longitude - SINGLE_POINT_SPAN_DEGREES,
        )
    } else {
        BoundingBox.fromGeoPoints(points)
    }

    fun applyFit() {
        val borderPx = (minOf(mapView.width, mapView.height) * FIT_MARGIN_RATIO).toInt()
        mapView.zoomToBoundingBox(boundingBox, false, borderPx)

        // zoomToBoundingBox only fits within the full view, with no way to bias the fit towards
        // a sub-rectangle: osmdroid has no asymmetric-border variant. So instead: let it fit and
        // center normally, then correct in two steps (computed by fitAdjustment, in pixels) so the
        // track sits in the usable zone: from topInsetPx (status bar) to visibleHeightPx (sheet).
        //
        // Step 1: the fit above sized the track to the FULL view height, taller than the usable
        // zone: left uncorrected, the top of the track ends up past the zone's top edge once
        // shifted. Zoom out by exactly the ratio needed so the rendered height matches the zone.
        val boxTopPx = mapView.projection.toPixels(GeoPoint(boundingBox.latNorth, boundingBox.centerLongitude), null).y
        val boxBottomPx = mapView.projection.toPixels(GeoPoint(boundingBox.latSouth, boundingBox.centerLongitude), null).y
        val adjustment = fitAdjustment(
            viewHeightPx = mapView.height,
            topInsetPx = topInsetPx,
            visibleHeightPx = visibleHeightPx,
            borderPx = borderPx,
            trackHeightPx = (boxBottomPx - boxTopPx).toDouble(),
        )
        if (adjustment.zoomDelta != 0.0) {
            mapView.controller.setZoom(mapView.zoomLevelDouble + adjustment.zoomDelta)
        }

        // Step 2: re-center on the point currently at the computed ordinate, shifting the (now
        // correctly sized) track to the middle of the usable zone.
        if (adjustment.recenterYPx != mapView.height / 2) {
            val recenterOn = mapView.projection.fromPixels(mapView.width / 2, adjustment.recenterYPx)
            mapView.controller.setCenter(GeoPoint(recenterOn.latitude, recenterOn.longitude))
        }
    }

    if (mapView.width > 0 && mapView.height > 0) {
        applyFit()
    } else {
        mapView.addOnFirstLayoutListener { _, _, _, _, _ -> applyFit() }
    }
}

private fun MapView.currentViewport(): SavedMapPosition {
    val center = mapCenter
    return SavedMapPosition(center.latitude, center.longitude, zoomLevelDouble)
}
