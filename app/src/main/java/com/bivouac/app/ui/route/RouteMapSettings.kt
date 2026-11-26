package com.bivouac.app.ui.route

import android.content.Context
import com.bivouac.app.data.prefs.MapLayerPreferences
import com.bivouac.app.data.prefs.SavedMapPosition
import com.bivouac.app.data.prefs.SettingsPreferences
import com.bivouac.app.ui.map.MapLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** RIC-23 : ce qu'il faut connaître pour ouvrir la carte : la couche et la dernière position. */
internal data class RouteMapStart(val layer: MapLayer, val position: SavedMapPosition?)

/**
 * RIC-23 : les préférences de la carte de création : la couche active, la MÊME que dans le reste de
 * l'app (mêmes préférences, même repli hors Satellite quand les fonctions non libres sont
 * désactivées que GpxImportViewModel), et la dernière position (Q48, décidée par Seb le 07/11).
 */
internal class RouteMapSettings(context: Context) {
    private val appContext = context.applicationContext
    private val layerPreferences = MapLayerPreferences(appContext)
    private val settingsPreferences = SettingsPreferences(appContext)

    val selectedLayer: Flow<MapLayer> = combine(
        layerPreferences.selectedLayer,
        settingsPreferences.nonFreeFeaturesDisabled,
    ) { layer, nonFreeDisabled ->
        if (nonFreeDisabled && layer == MapLayer.SATELLITE) MapLayer.HIKING else layer
    }

    val nonFreeFeaturesDisabled: Flow<Boolean> = settingsPreferences.nonFreeFeaturesDisabled

    suspend fun readStart(): RouteMapStart =
        RouteMapStart(selectedLayer.first(), layerPreferences.creationMapPosition.first())

    fun setLayer(layer: MapLayer) {
        scope.launch { layerPreferences.setSelectedLayer(layer) }
    }

    /** Écrite hors de la composition : la dernière position doit survivre à la fermeture de l'écran. */
    fun savePosition(position: SavedMapPosition) {
        scope.launch { layerPreferences.setCreationMapPosition(position) }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
