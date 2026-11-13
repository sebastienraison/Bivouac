package com.bivouac.app.ui.route

import android.graphics.Color as AndroidColor
import android.graphics.DashPathEffect
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bivouac.app.R
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.data.prefs.SavedMapPosition
import com.bivouac.app.route.LegMode
import com.bivouac.app.route.LegState
import com.bivouac.app.route.RouteDraft
import com.bivouac.app.route.RoutePoint
import com.bivouac.app.ui.map.DEFAULT_CENTER_LAT
import com.bivouac.app.ui.map.DEFAULT_CENTER_LON
import com.bivouac.app.ui.map.EsriAttributionLink
import com.bivouac.app.ui.map.InertCursorLayer
import com.bivouac.app.ui.map.MAX_ZOOM
import com.bivouac.app.ui.map.MIN_ZOOM
import com.bivouac.app.ui.map.MapLayer
import com.bivouac.app.ui.map.TRACK_TAP_TOLERANCE_DP
import com.bivouac.app.ui.map.WrappingCopyrightOverlay
import com.bivouac.app.ui.map.defaultMapZoom
import com.bivouac.app.ui.map.fitToTrack
import com.bivouac.app.ui.map.marker
import com.bivouac.app.ui.map.trackPolyline
import com.bivouac.app.ui.map.trackPolylineColored
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

private const val POSITION_SAVE_DEBOUNCE_MS = 500L

// Maquette : pastille de 7 dp de rayon, trait de 3,5 dp.
private const val WAYPOINT_RADIUS_DP = 7f
private const val WAYPOINT_STROKE_DP = 3.5f

// Maquette : tronçon surligné, 16 dp sous le tracé de 4 dp.
private const val HIGHLIGHT_WIDTH_DP = 16f
private const val FAILED_LEG_WIDTH_DP = 2f

// Lot G2 : la trace d'origine, sous les tronçons du mode résultat : trait fin et neutre.
private const val ORIGIN_TRACK_WIDTH_DP = 4f

/**
 * RIC-23 (lot D3) : les polylines des tronçons en calcul actuellement sur la carte, dans l'ordre. Vidée
 * et remplie par chaque [renderRoute] ; l'animation ne fait que changer leur décalage de motif, puis
 * redessine la carte : aucun calque n'est reconstruit à chaque image.
 */
private class ComputingLegLines {
    val lines = ArrayList<Polyline>()

    /** Vrai pendant que l'animation tourne : les polylines créées entre deux images partent déjà décalées. */
    var animating = false

    fun phasePx(density: Float): Float =
        ComputingLegDashes.phasePx(SystemClock.uptimeMillis(), density, animating)

    fun applyPhase(density: Float) {
        val effect = dashEffect(density, phasePx(density))
        for (line in lines) line.paint.pathEffect = effect
    }
}

private fun dashEffect(density: Float, phasePx: Float) = DashPathEffect(
    floatArrayOf(ComputingLegDashes.DASH_ON_DP * density, ComputingLegDashes.DASH_OFF_DP * density),
    phasePx,
)

// Lot R2 : tracé estompé d'un autre itinéraire ; zone de toucher d'une étiquette élargie de 4 dp ; repère « ! »
// d'un passage difficile (24 dp, centré). Lot R2b : plus fin que le plein (4 dp sous un liseré de 10 dp), à
// 3 dp sous un liseré de 6 dp, dans la couleur de son itinéraire à 38 % d'opacité (VariantColors.kt).
private const val VARIANT_LINE_WIDTH_DP = 3f
private const val VARIANT_OUTLINE_WIDTH_DP = 6f
private const val LABEL_TOUCH_SLOP_DP = 4f

/** RIC-23 : ce que la carte de création remonte à l'écran. */
internal class RouteMapCallbacks(
    val onShortPress: (location: RoutePoint, action: ShortPressAction) -> Unit,
    val onLongPress: (target: LongPressTarget) -> Unit,
    val onPositionChanged: (SavedMapPosition) -> Unit,
    /** Lot R2 : le toucher d'une étiquette ; aucun point n'est posé. */
    val onVariantTapped: (legIndex: Int, variant: RouteVariant) -> Unit = { _, _ -> },
)

/**
 * RIC-23 : la carte de l'écran de création de parcours. Propre à l'écran, sans paramètre ajouté à
 * HikeMapView ; elle partage avec lui les couches de tuiles, le trait de trace (liseré blanc), les
 * fabriques de marqueurs, le cadrage et la tolérance de toucher.
 *
 * **Touchers.** osmdroid distribue un toucher du dernier overlay ajouté au premier et s'arrête au
 * premier qui consomme. L'overlay d'événements est donc ajouté EN DERNIER (il reçoit tout en
 * premier), et les marqueurs sont transparents aux touchers : voir `marker(..., touchTransparent)`.
 * C'est cet overlay qui résout appui court et appui long, en pixels, par [RouteTouchResolver].
 *
 * La carte est recomposée à chaque brouillon : les overlays sont reconstruits, comme le fait
 * HikeMapView, sans toucher au cadrage (la position est celle de l'utilisateur).
 */
@Composable
internal fun RouteCreationMap(
    draft: RouteDraft,
    bivouacs: List<TrackPoint>,
    highlightedLeg: Int?,
    selectedLayer: MapLayer,
    recenterSignal: Int,
    initialPosition: SavedMapPosition?,
    attributionTopInset: Dp,
    callbacks: RouteMapCallbacks,
    modifier: Modifier = Modifier,
    // Lot L : hauteur de carte visible au-dessus du panneau du bas, en pixels ; le cadrage « tout voir »
    // s'y fait (même principe que visibleHeightPx de HikeMapView). Int.MAX_VALUE : toute la carte.
    visibleHeightPx: Int = Int.MAX_VALUE,
    // Lot N : hauteur couverte en haut par la barre d'état (voir HikeMapView.topInsetPx).
    topInsetPx: Int = 0,
    // Lot G2, mode résultat : la trace d'origine, dessinée en gris sous les tronçons ; vide ailleurs.
    originTrack: List<TrackPoint> = emptyList(),
    // RIC-23 (lot P2) : le curseur du profil, un index dans [cursorPoints] (la liste dont le profil est
    // tiré). Le repère est inerte : aucun toucher, aucun déplacement ; la croix de la bulle appelle
    // [onCursorCleared].
    cursorPoints: List<TrackPoint> = emptyList(),
    cursorIndex: Int? = null,
    onCursorCleared: () -> Unit = {},
    // RIC-258 (lot R2) : les autres itinéraires proposés (tracé estompé et étiquette) et les points de départ
    // des passages difficiles des tracés retenus (repère « ! », inerte). [labelsTouchable] : faux en mode
    // Insérer ou Déplacer, où tout toucher donne la position demandée.
    variantLabels: List<VariantLabel> = emptyList(),
    difficultMarkers: List<TrackPoint> = emptyList(),
    labelsTouchable: Boolean = true,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val mapView = remember {
        MapView(context).apply {
            setTileSource(selectedLayer.tileSource)
            setMultiTouchControls(true)
            // RIC-23, lot E : pas de boutons de zoom osmdroid, ils chevauchaient le bouton du bas
            // sur l'écran de création et le tiroir les recouvrait en Planification.
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setMinZoomLevel(MIN_ZOOM)
            setMaxZoomLevel(MAX_ZOOM)
            if (initialPosition != null) {
                controller.setZoom(initialPosition.zoom)
                controller.setCenter(GeoPoint(initialPosition.latitude, initialPosition.longitude))
            } else {
                controller.setZoom(defaultMapZoom())
                controller.setCenter(GeoPoint(DEFAULT_CENTER_LAT, DEFAULT_CENTER_LON))
            }
        }
    }
    val copyrightOverlay = remember(mapView) { WrappingCopyrightOverlay(context) }

    // Lus par l'overlay d'événements, créé une fois : toujours les dernières valeurs.
    val latest = remember { LatestRouteMapState() }
    latest.draft = draft
    latest.callbacks = callbacks
    latest.visibleHeightPx = visibleHeightPx
    latest.topInsetPx = topInsetPx
    latest.labelsTouchable = labelsTouchable

    val lastLayer = remember { mutableStateOf(selectedLayer) }
    val lastRecenterSignal = remember { mutableIntStateOf(recenterSignal) }
    val eventsOverlay = remember(mapView) { routeEventsOverlay(mapView, latest, TRACK_TAP_TOLERANCE_DP * density, LABEL_TOUCH_SLOP_DP * density) }
    val computingLines = remember(mapView) { ComputingLegLines() }
    val cursorLayer = remember(mapView) { InertCursorLayer(mapView) }
    // Lot R2 : les étiquettes sont dessinées sur la carte ; cette aide les rend lisibles et activables par TalkBack.
    val labelsAccessibility = remember(mapView) {
        VariantLabelsAccessibility(
            host = mapView,
            labels = { latest.labelsOverlay },
            touchable = { latest.labelsTouchable },
            onTake = { target -> latest.callbacks?.onVariantTapped?.invoke(target.legIndex, target.variant) },
        ).also { mapView.accessibilityDelegate = it }
    }

    // Lot D3 : l'indicateur de calcul. Ne tourne que pendant qu'un tronçon calcule (la clé change
    // dès que le dernier a répondu : l'effet est annulé, plus rien ne bouge ni ne se redessine) et
    // seulement si Android autorise les animations (échelle de durée > 0, relue à chaque calcul).
    val hasComputingLeg = ComputingLegDashes.hasComputingLeg(draft)
    LaunchedEffect(mapView, hasComputingLeg) {
        val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        if (!ComputingLegDashes.shouldAnimate(hasComputingLeg, scale)) return@LaunchedEffect
        computingLines.animating = true
        try {
            while (true) {
                computingLines.applyPhase(density)
                mapView.invalidate()
                delay(ComputingLegDashes.FRAME_INTERVAL_MS)
            }
        } finally {
            computingLines.animating = false
        }
    }

    val coroutineScope = rememberCoroutineScope()
    DisposableEffect(mapView) {
        var debounceJob: Job? = null
        fun report() {
            val center = mapView.mapCenter
            latest.callbacks?.onPositionChanged?.invoke(SavedMapPosition(center.latitude, center.longitude, mapView.zoomLevelDouble))
        }
        val listener = object : MapListener {
            private fun schedule() {
                debounceJob?.cancel()
                debounceJob = coroutineScope.launch {
                    delay(POSITION_SAVE_DEBOUNCE_MS)
                    report()
                }
            }

            override fun onScroll(event: ScrollEvent?): Boolean {
                schedule()
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                schedule()
                return false
            }
        }
        mapView.addMapListener(listener)
        onDispose {
            mapView.removeMapListener(listener)
            debounceJob?.cancel()
            // Dernière position, même si l'écran se ferme avant la fin du délai.
            if (mapView.width > 0) report()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, mapView, cursorLayer) {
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
            cursorLayer.dispose()
            mapView.onDetach()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize().clipToBounds(),
            factory = { mapView },
            update = { view ->
                if (selectedLayer != lastLayer.value) {
                    view.setTileSource(selectedLayer.tileSource)
                    lastLayer.value = selectedLayer
                }
                val cursorMarker = cursorLayer.render(cursorPoints, cursorIndex, onCursorCleared)
                renderRoute(
                    view, draft, bivouacs, originTrack, highlightedLeg, copyrightOverlay, eventsOverlay, attributionTopInset.value,
                    computingLines, cursorMarker, variantLabels, difficultMarkers,
                ) { latest.labelsOverlay = it }
                labelsAccessibility.labelsChanged()
                if (recenterSignal != lastRecenterSignal.intValue) {
                    lastRecenterSignal.intValue = recenterSignal
                    if (draft.points.isNotEmpty()) {
                        fitToTrack(view, draft.fitPoints().map { GeoPoint(it.latitude, it.longitude) }, latest.visibleHeightPx, latest.topInsetPx)
                    }
                }
            },
        )
        // Satellite : la mention Esri est un vrai texte Compose avec lien (BIV-63), à gauche des contrôles.
        if (selectedLayer == MapLayer.SATELLITE) {
            EsriAttributionLink(Modifier.align(Alignment.TopStart).padding(top = attributionTopInset, end = 56.dp))
        }
    }
}

/** RIC-23 : les dernières valeurs que l'overlay d'événements (créé une fois) doit lire. */
private class LatestRouteMapState {
    var draft: RouteDraft = RouteDraft.EMPTY
    var callbacks: RouteMapCallbacks? = null
    var visibleHeightPx: Int = Int.MAX_VALUE
    var topInsetPx: Int = 0

    /** Lot R2 : l'overlay des étiquettes du dernier rendu (ses rectangles servent au toucher), et si elles se touchent. */
    var labelsOverlay: VariantLabelsOverlay? = null
    var labelsTouchable: Boolean = true
}

/** Lot R2 : un appui court résolu, remis à l'écran : retenir l'itinéraire d'une étiquette (aucun point), ou l'action de la carte. */
internal fun deliverTap(resolution: TapResolution, location: RoutePoint, callbacks: RouteMapCallbacks?) {
    when (resolution) {
        is TapResolution.TakeVariant -> callbacks?.onVariantTapped?.invoke(resolution.legIndex, resolution.variant)
        is TapResolution.OnMap -> callbacks?.onShortPress?.invoke(location, resolution.action)
    }
}

private fun routeEventsOverlay(mapView: MapView, latest: LatestRouteMapState, tolerancePx: Float, labelSlopPx: Float): MapEventsOverlay =
    MapEventsOverlay(object : MapEventsReceiver {
        override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
            val draft = latest.draft
            val projection = mapView.projection
            // Lot R2 : le toucher d'une étiquette est résolu avant celui de la carte.
            val resolution = RouteTouchResolver.tap(
                touch = projection.pixel(p),
                labels = if (latest.labelsTouchable) latest.labelsOverlay?.targets.orEmpty() else emptyList(),
                points = draft.points.map { projection.pixel(it) },
                isLoop = draft.isLoop,
                tolerancePx = tolerancePx,
                slopPx = labelSlopPx,
            )
            deliverTap(resolution, RoutePoint(p.latitude, p.longitude), latest.callbacks)
            return true
        }

        override fun longPressHelper(p: GeoPoint): Boolean {
            val draft = latest.draft
            val projection = mapView.projection
            val target = RouteTouchResolver.longPress(
                touch = projection.pixel(p),
                points = draft.points.map { projection.pixel(it) },
                legs = draft.legs.indices.map { i -> legGeometry(draft, i).map { projection.pixel(it.latitude, it.longitude) } },
                tolerancePx = tolerancePx,
            )
            latest.callbacks?.onLongPress?.invoke(target)
            return true
        }
    })

private fun org.osmdroid.views.Projection.pixel(p: GeoPoint): PixelPoint = pixel(p.latitude, p.longitude)

private fun org.osmdroid.views.Projection.pixel(p: RoutePoint): PixelPoint = pixel(p.latitude, p.longitude)

private fun org.osmdroid.views.Projection.pixel(latitude: Double, longitude: Double): PixelPoint {
    val point = toPixels(GeoPoint(latitude, longitude), null)
    return PixelPoint(point.x.toFloat(), point.y.toFloat())
}

/** Géométrie d'un tronçon : celle du calcul, ou à défaut le segment droit entre ses deux points. */
private fun legGeometry(draft: RouteDraft, legIndex: Int): List<RoutePoint> {
    val state = draft.legs[legIndex].state
    return if (state is LegState.Computed && state.points.size >= 2) {
        state.points.map { RoutePoint(it.latitude, it.longitude) }
    } else {
        listOf(draft.points[legIndex], draft.points[legIndex + 1])
    }
}

private fun renderRoute(
    mapView: MapView,
    draft: RouteDraft,
    bivouacs: List<TrackPoint>,
    originTrack: List<TrackPoint>,
    highlightedLeg: Int?,
    copyrightOverlay: WrappingCopyrightOverlay,
    eventsOverlay: MapEventsOverlay,
    attributionTopInsetDp: Float,
    computingLines: ComputingLegLines,
    cursorMarker: Marker? = null,
    variantLabels: List<VariantLabel> = emptyList(),
    difficultMarkers: List<TrackPoint> = emptyList(),
    onLabelsOverlay: (VariantLabelsOverlay?) -> Unit = {},
) {
    val context = mapView.context
    val density = context.resources.displayMetrics.density
    mapView.overlays.clear()
    computingLines.lines.clear()

    // Mention de la couche : sous le bandeau du haut et à gauche des contrôles. Satellite : voir
    // EsriAttributionLink (la mention est alors un texte Compose).
    if (mapView.tileProvider.tileSource?.name() != MapLayer.SATELLITE.tileSource.name()) {
        mapView.overlays.add(copyrightOverlay)
    }
    val statusBarInsetPx = ViewCompat.getRootWindowInsets(mapView)
        ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
    val margin = (8 * density).toInt()
    copyrightOverlay.setOffset(margin, statusBarInsetPx + ((attributionTopInsetDp + 8) * density).toInt())
    copyrightOverlay.endInsetPx = (56 * density).toInt()

    fun geo(points: List<RoutePoint>) = points.map { GeoPoint(it.latitude, it.longitude) }

    // Lot G2, mode résultat : la trace d'origine sous tout le reste, non interactive (l'overlay
    // d'événements, ajouté en dernier, reçoit tous les touchers).
    if (originTrack.size >= 2) {
        val origin = originTrack.map { GeoPoint(it.latitude, it.longitude) }
        mapView.overlays.add(trackPolyline(mapView, origin, R.color.route_origin_track, ORIGIN_TRACK_WIDTH_DP, dashed = false))
    }

    // Lots R2 et R2b : les autres itinéraires proposés, estompés (leur couleur à 38 %), SOUS les tracés pleins.
    for (label in variantLabels) {
        val faded = label.points.map { GeoPoint(it.latitude, it.longitude) }
        mapView.overlays.add(trackPolyline(mapView, faded, R.color.route_variant_line_outline, VARIANT_OUTLINE_WIDTH_DP, dashed = false))
        mapView.overlays.add(trackPolylineColored(mapView, faded, fadedVariantColor(context, label.variant), VARIANT_LINE_WIDTH_DP, dashed = false))
    }

    draft.legs.forEachIndexed { i, leg ->
        val geometry = geo(legGeometry(draft, i))
        if (i == highlightedLeg) {
            mapView.overlays.add(trackPolyline(mapView, geometry, R.color.route_leg_highlight, HIGHLIGHT_WIDTH_DP, dashed = false))
        }
        when (val state = leg.state) {
            // Lot D3 : un calcul peut durer plusieurs secondes. Pointillés gris droits entre les deux
            // points, animés par RouteCreationMap (seul leur décalage change) ; voir ComputingLegDashes.
            LegState.Computing -> mapView.overlays.add(
                trackPolyline(mapView, geometry, R.color.marker_tail_neutral, ComputingLegDashes.WIDTH_DP, dashed = true).apply {
                    paint.pathEffect = dashEffect(density, computingLines.phasePx(density))
                    computingLines.lines.add(this)
                },
            )
            // Trait droit fin et neutre : les deux points restent reliés.
            is LegState.Failed ->
                mapView.overlays.add(trackPolyline(mapView, geometry, R.color.marker_tail_neutral, FAILED_LEG_WIDTH_DP, dashed = false))
            is LegState.Computed -> if (leg.mode == LegMode.STRAIGHT) {
                mapView.overlays.add(trackPolyline(mapView, geometry, R.color.track_line, 4f, dashed = true))
            } else {
                // Comme une trace (liseré blanc, 4 dp), dans la couleur de son itinéraire (lot R2b).
                mapView.overlays.add(trackPolyline(mapView, geometry, R.color.track_line_outline, 10f, dashed = false))
                mapView.overlays.add(trackPolyline(mapView, geometry, state.variant.colorRes(), 4f, dashed = false))
            }
        }
    }

    // Lot R2 : le repère « ! » au départ de chaque passage difficile des tracés retenus. Inerte (transparent
    // aux touchers, comme les autres marqueurs) : il ne capte ni le toucher ni l'appui long.
    val difficultDescription = context.getString(R.string.route_difficult_marker_description)
    for (start in difficultMarkers) {
        mapView.overlays.add(
            marker(mapView, start, R.drawable.ic_marker_difficult, touchTransparent = true).apply {
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                title = difficultDescription
            },
        )
    }

    // Mode modification : les bivouacs de l'entrée, à leur position d'origine, sous les autres
    // marqueurs. Comme eux, transparents aux touchers : ils ne se modifient pas ici.
    for (bivouac in bivouacs) {
        mapView.overlays.add(marker(mapView, bivouac, R.drawable.ic_marker_bivouac, touchTransparent = true))
    }

    // Marqueurs : départ, arrivée dès le 2e point, départ-arrivée d'une boucle fermée, et des
    // pastilles pour les points intermédiaires. Tous transparents aux touchers.
    val points = draft.points
    if (points.isNotEmpty()) {
        val first = points.first().toTrackPoint()
        if (draft.isLoop) {
            mapView.overlays.add(marker(mapView, first, R.drawable.ic_marker_start_finish, touchTransparent = true))
        } else {
            mapView.overlays.add(marker(mapView, first, R.drawable.ic_marker_start, touchTransparent = true))
            if (points.size >= 2) {
                mapView.overlays.add(marker(mapView, points.last().toTrackPoint(), R.drawable.ic_marker_finish, touchTransparent = true))
            }
        }
        for (i in 1 until points.lastIndex) {
            mapView.overlays.add(waypointMarker(mapView, points[i].toTrackPoint()))
        }
    }

    // RIC-23 (lot P2) : le repère du curseur du profil, au-dessus des marqueurs, inerte aux touchers.
    if (cursorMarker != null) mapView.overlays.add(cursorMarker)

    // Lot R2 : les étiquettes, par-dessus tout le reste ; elles ne dessinent que, leur toucher est résolu
    // par l'overlay d'événements ci-dessous.
    val labelsOverlay = if (variantLabels.isEmpty()) null else VariantLabelsOverlay(context, variantLabels)
    if (labelsOverlay != null) mapView.overlays.add(labelsOverlay)
    onLabelsOverlay(labelsOverlay)

    // En dernier : reçoit tout toucher en premier.
    mapView.overlays.add(eventsOverlay)
    mapView.invalidate()
}

private fun RoutePoint.toTrackPoint() = TrackPoint(latitude, longitude, null, null)

/** Pastille d'un point intermédiaire : disque blanc cerclé de bleu (maquette). */
private fun waypointMarker(mapView: MapView, point: TrackPoint): Marker {
    val context = mapView.context
    val density = context.resources.displayMetrics.density
    val sizePx = ((WAYPOINT_RADIUS_DP * 2 + WAYPOINT_STROKE_DP) * density).toInt()
    val drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(AndroidColor.WHITE)
        setStroke((WAYPOINT_STROKE_DP * density).toInt(), ContextCompat.getColor(context, R.color.track_line))
        setSize(sizePx, sizePx)
    }
    return marker(mapView, point, R.drawable.ic_marker_start, touchTransparent = true).apply {
        icon = drawable
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
    }
}
