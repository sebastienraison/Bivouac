package com.bivouac.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bivouac.app.ui.map.MapLayer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Exposed so BackupManager (BIV-66) can name this file explicitly instead of guessing.
internal const val MAP_LAYER_DATASTORE_NAME = "map_layer_prefs"

// RIC-204 : ResettableDataStoreHolder plutôt que `by preferencesDataStore(...)` : voir sa kdoc
// dans SettingsPreferences.kt, qui a le même besoin pour le même motif (BackupManager restaure
// aussi ce fichier).
private val mapLayerDataStoreHolder = ResettableDataStoreHolder(MAP_LAYER_DATASTORE_NAME)
private val Context.mapLayerDataStore: DataStore<Preferences> get() = mapLayerDataStoreHolder.getInstance(this)

/** RIC-23 : centre (degrés WGS84) et zoom d'une carte, tels qu'ils étaient à la dernière fermeture. */
data class SavedMapPosition(val latitude: Double, val longitude: Double, val zoom: Double)

// Randonnée (OpenTopoMap) stays the fallback default when nothing is stored yet: matches the
// V1.1 choice of the more useful default for hiking, before this preference existed.
class MapLayerPreferences(private val context: Context) {
    private val key = stringPreferencesKey("selected_map_layer")

    val selectedLayer: Flow<MapLayer> = context.mapLayerDataStore.data.map { prefs ->
        prefs[key]?.let { name -> MapLayer.entries.find { it.name == name } } ?: MapLayer.HIKING
    }

    suspend fun setSelectedLayer(layer: MapLayer) {
        context.mapLayerDataStore.edit { it[key] = layer.name }
    }

    private val creationLatKey = doublePreferencesKey("route_creation_map_lat")
    private val creationLonKey = doublePreferencesKey("route_creation_map_lon")
    private val creationZoomKey = doublePreferencesKey("route_creation_map_zoom")

    /**
     * RIC-23 (Q48) : la dernière position de la carte de création de parcours ; null tant qu'aucune
     * n'a été gardée (tout premier usage : l'écran prend le cadrage par défaut de HikeMapView).
     */
    val creationMapPosition: Flow<SavedMapPosition?> = context.mapLayerDataStore.data.map { prefs ->
        val lat = prefs[creationLatKey]
        val lon = prefs[creationLonKey]
        val zoom = prefs[creationZoomKey]
        if (lat == null || lon == null || zoom == null) null else SavedMapPosition(lat, lon, zoom)
    }

    suspend fun setCreationMapPosition(position: SavedMapPosition) {
        context.mapLayerDataStore.edit {
            it[creationLatKey] = position.latitude
            it[creationLonKey] = position.longitude
            it[creationZoomKey] = position.zoom
        }
    }

    companion object {
        // RIC-204 : même rôle que SettingsPreferences.resetCache(), appelé au même instant par
        // BackupManager.restore().
        fun resetCache() = mapLayerDataStoreHolder.reset()
    }
}
