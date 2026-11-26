package com.bivouac.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.photo.PhotoStorageMode
import com.bivouac.app.route.MarkedLevel
import com.bivouac.app.route.ProposalLevel
import com.bivouac.app.route.RouteVariantDefaults
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

// Backup filename (BIV-66): the whole point of this file being the single DataStore for the
// Réglages screen is that a backup only has to embed this one preferences file alongside
// map_layer_prefs, not enumerate every DataStore the app happens to have.
internal const val SETTINGS_DATASTORE_NAME = "bivouac_settings"

// RIC-204 : ResettableDataStoreHolder plutôt que `by preferencesDataStore(...)` : voir sa kdoc.
private val settingsDataStoreHolder = ResettableDataStoreHolder(SETTINGS_DATASTORE_NAME)
private val Context.settingsDataStore: DataStore<Preferences> get() = settingsDataStoreHolder.getInstance(this)

enum class SpeedCalibrationMode { MANUAL, AUTO, SELECTION }

/**
 * Everything under the Réglages screen (BIV-16): the three Vitesse personnalisée modes and their
 * values, the non-free-features toggle, and the last-backup timestamp shown in Données.
 */
class SettingsPreferences(private val context: Context) {

    private object Keys {
        val MODE = stringPreferencesKey("speed_calibration_mode")
        val MANUAL_SPEED = doublePreferencesKey("manual_walking_speed_kmh")
        val MANUAL_PENALTY = doublePreferencesKey("manual_elevation_gain_penalty")
        val MANUAL_PAUSE = doublePreferencesKey("manual_pause_fraction_percent")
        val AUTO_SPEED = doublePreferencesKey("auto_walking_speed_kmh")
        val AUTO_PENALTY = doublePreferencesKey("auto_elevation_gain_penalty")
        val AUTO_PAUSE = doublePreferencesKey("auto_pause_fraction_percent")
        val SELECTION_SPEED = doublePreferencesKey("selection_walking_speed_kmh")
        val SELECTION_PENALTY = doublePreferencesKey("selection_elevation_gain_penalty")
        val SELECTION_PAUSE = doublePreferencesKey("selection_pause_fraction_percent")
        val SELECTED_TRACK_IDS = stringPreferencesKey("selection_track_ids")
        val NON_FREE_DISABLED = booleanPreferencesKey("non_free_features_disabled")
        val LAST_BACKUP_AT = longPreferencesKey("last_backup_at_millis")
        val PHOTOS_ENABLED = booleanPreferencesKey("journal_photos_enabled")
        val PHOTO_STORAGE_MODE = stringPreferencesKey("journal_photo_storage_mode")
        val CALIBRATION_STATS_VERSION = intPreferencesKey("calibration_stats_version")
        val ROUTE_MARKED_LEVEL = stringPreferencesKey("route_marked_level")
        val ROUTE_PROPOSAL_LEVEL = stringPreferencesKey("route_proposal_level")
        val ROUTE_DEFAULT_VARIANT = stringPreferencesKey("route_default_variant")
        val ROUTE_HELP_HIDDEN = booleanPreferencesKey("route_help_hidden")
    }

    // RIC-115 : contrairement à AUTO_PAUSE/SELECTION_PAUSE (repli sur SpeedCalibration.DEFAULT.
    // pauseFractionPercent = 0.0, valeur neutre "jamais réglé, aucune provision"), la toute
    // première fois que le mode Manuel est actif sans que l'utilisateur ait touché le curseur, la
    // provision doit valoir 15 %, légèrement au-dessus de la médiane réelle mesurée (12,9 %),
    // choix délibérément prudent tranché par le pilotage (mieux vaut surestimer un peu la pause
    // par défaut que sous-estimer une durée de rando avec bivouac à la clé). Rien n'est écrit
    // proactivement : ce repli suffit à produire l'effet voulu dès la première lecture, exactement
    // comme MANUAL_SPEED/MANUAL_PENALTY se replient déjà sur SpeedCalibration.DEFAULT sans jamais
    // écrire cette valeur par défaut en avance de phase.
    private val MANUAL_PAUSE_INITIAL_PERCENT = 15.0

    val speedCalibrationMode: Flow<SpeedCalibrationMode> = context.settingsDataStore.data.map { prefs ->
        prefs[Keys.MODE]?.let { name -> runCatching { SpeedCalibrationMode.valueOf(name) }.getOrNull() }
            ?: SpeedCalibrationMode.MANUAL
    }

    val manualCalibration: Flow<SpeedCalibration> = context.settingsDataStore.data.map { prefs ->
        SpeedCalibration(
            walkingSpeedKmh = prefs[Keys.MANUAL_SPEED] ?: SpeedCalibration.DEFAULT.walkingSpeedKmh,
            elevationGainPenaltyMetersPerKm = prefs[Keys.MANUAL_PENALTY]
                ?: SpeedCalibration.DEFAULT.elevationGainPenaltyMetersPerKm,
            pauseFractionPercent = prefs[Keys.MANUAL_PAUSE] ?: MANUAL_PAUSE_INITIAL_PERCENT,
        )
    }

    val autoCalibration: Flow<SpeedCalibration> = context.settingsDataStore.data.map { prefs ->
        SpeedCalibration(
            walkingSpeedKmh = prefs[Keys.AUTO_SPEED] ?: SpeedCalibration.DEFAULT.walkingSpeedKmh,
            elevationGainPenaltyMetersPerKm = prefs[Keys.AUTO_PENALTY]
                ?: SpeedCalibration.DEFAULT.elevationGainPenaltyMetersPerKm,
            pauseFractionPercent = prefs[Keys.AUTO_PAUSE] ?: SpeedCalibration.DEFAULT.pauseFractionPercent,
        )
    }

    val selectionCalibration: Flow<SpeedCalibration> = context.settingsDataStore.data.map { prefs ->
        SpeedCalibration(
            walkingSpeedKmh = prefs[Keys.SELECTION_SPEED] ?: SpeedCalibration.DEFAULT.walkingSpeedKmh,
            elevationGainPenaltyMetersPerKm = prefs[Keys.SELECTION_PENALTY]
                ?: SpeedCalibration.DEFAULT.elevationGainPenaltyMetersPerKm,
            pauseFractionPercent = prefs[Keys.SELECTION_PAUSE] ?: SpeedCalibration.DEFAULT.pauseFractionPercent,
        )
    }

    val selectedTrackIds: Flow<Set<String>> = context.settingsDataStore.data.map { prefs ->
        prefs[Keys.SELECTED_TRACK_IDS]?.split(",")?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
    }

    // Whichever mode is active, resolved to the single calibration that should drive
    // TrackStatsCalculator everywhere a duration estimate is computed.
    val effectiveCalibration: Flow<SpeedCalibration> =
        combine(speedCalibrationMode, manualCalibration, autoCalibration, selectionCalibration) { mode, manual, auto, selection ->
            when (mode) {
                SpeedCalibrationMode.MANUAL -> manual
                SpeedCalibrationMode.AUTO -> auto
                SpeedCalibrationMode.SELECTION -> selection
            }
        }

    // BIV-13 (F-Droid review): Satellite (Esri) and the Meteoblue link both flagged NonFreeNet.
    val nonFreeFeaturesDisabled: Flow<Boolean> = context.settingsDataStore.data.map { it[Keys.NON_FREE_DISABLED] ?: false }

    val lastBackupAtMillis: Flow<Long?> = context.settingsDataStore.data.map { it[Keys.LAST_BACKUP_AT] }

    // RIC-152 : débrayage de toute la fonctionnalité photos du Journal. Activée par défaut,
    // contrairement à nonFreeFeaturesDisabled ci-dessus, et pour une raison inverse : celle-là
    // protège d'un service tiers qu'on peut ne pas vouloir joindre, celle-ci ne concerne que des
    // données locales et n'existe que pour qui ne veut pas de photos dans son journal.
    //
    // Désactiver ne supprime jamais rien, ni ligne ni fichier : les photos existantes cessent
    // seulement d'être montrées, et réapparaissent telles quelles en réactivant.
    val photosEnabled: Flow<Boolean> = context.settingsDataStore.data.map { it[Keys.PHOTOS_ENABLED] ?: true }

    /**
     * RIC-157 : le mode de stockage des photos CHOISI par l'utilisateur, ou `null` s'il n'a jamais
     * tranché.
     *
     * Nullable exprès, et c'est la seule préférence de ce fichier à l'être : « jamais choisi » n'est
     * pas un état transitoire dont il faudrait cacher l'existence derrière un défaut, c'est
     * précisément ce que la proposition post-mise à jour va demander de lever (voir
     * PhotoStorageChoicePrompt). Un défaut posé ici rendrait cette question inexprimable.
     *
     * Le mode réellement appliqué à un import se résout par PhotoStoragePolicy.resolve, qui a
     * besoin d'une information que ce fichier n'a pas : y a-t-il déjà des photos en base.
     *
     * Une valeur illisible (préférence restaurée depuis une sauvegarde d'une version future, où le
     * jeu de valeurs aurait changé) compte comme « jamais choisi » plutôt que de faire lever la
     * lecture, même prudence que speedCalibrationMode ci-dessus.
     */
    val photoStorageModeDecision: Flow<PhotoStorageMode?> = context.settingsDataStore.data.map { prefs ->
        prefs[Keys.PHOTO_STORAGE_MODE]?.let { name -> runCatching { PhotoStorageMode.valueOf(name) }.getOrNull() }
    }

    /**
     * RIC-114 lot 2 (conception §5.2/§5.5) : version de [com.bivouac.app.data.gpx.
     * TrackStatsParameters.ALGORITHM_VERSION] qui a produit les calibrations Auto et Sélection
     * actuellement stockées. 0 par défaut (préférence absente, jamais recalibré sous ce marqueur) :
     * même convention que `statsVersion` des entités, une préférence pour la même raison que sa
     * kdoc donne (le marqueur vit avec la donnée qu'il décrit, pas avec les traces).
     */
    val calibrationStatsVersion: Flow<Int> =
        context.settingsDataStore.data.map { it[Keys.CALIBRATION_STATS_VERSION] ?: 0 }

    /**
     * RIC-258 (lot R2) : « Préférence pour le balisé », le niveau passé à BRouter pour l'itinéraire
     * « Préférer le balisé ». Jamais écrit tant que l'utilisateur n'a rien choisi : le défaut est
     * [RouteVariantDefaults.MARKED_LEVEL]. Une valeur illisible (sauvegarde d'une version future)
     * compte comme le défaut, même prudence que [speedCalibrationMode].
     */
    val routeMarkedLevel: Flow<MarkedLevel> = context.settingsDataStore.data.map { prefs ->
        prefs[Keys.ROUTE_MARKED_LEVEL]?.let { name -> runCatching { MarkedLevel.valueOf(name) }.getOrNull() }
            ?: RouteVariantDefaults.MARKED_LEVEL
    }

    /** Lot R2 : « Itinéraires proposés », le seuil de la règle de proposition ; défaut [RouteVariantDefaults.PROPOSAL_LEVEL]. */
    val routeProposalLevel: Flow<ProposalLevel> = context.settingsDataStore.data.map { prefs ->
        prefs[Keys.ROUTE_PROPOSAL_LEVEL]?.let { name -> runCatching { ProposalLevel.valueOf(name) }.getOrNull() }
            ?: RouteVariantDefaults.PROPOSAL_LEVEL
    }

    /**
     * Lot R2b : « Itinéraire par défaut », le mode en cours de tout brouillon qui commence. Lecture non
     * bloquante (Flow) ; une valeur illisible (sauvegarde d'une version future) compte comme le défaut,
     * [RouteVariantDefaults.DEFAULT_VARIANT].
     */
    val routeDefaultVariant: Flow<RouteVariant> = context.settingsDataStore.data.map { prefs ->
        prefs[Keys.ROUTE_DEFAULT_VARIANT]?.let { name -> runCatching { RouteVariant.valueOf(name) }.getOrNull() }
            ?: RouteVariantDefaults.DEFAULT_VARIANT
    }

    /** Lot R2b : « Ne plus afficher » de l'aide des itinéraires a été touché ; faux tant que rien n'est écrit. */
    val routeHelpHidden: Flow<Boolean> = context.settingsDataStore.data.map { prefs ->
        prefs[Keys.ROUTE_HELP_HIDDEN] ?: RouteVariantDefaults.HELP_HIDDEN
    }

    suspend fun setRouteDefaultVariant(variant: RouteVariant) {
        context.settingsDataStore.edit { it[Keys.ROUTE_DEFAULT_VARIANT] = variant.name }
    }

    suspend fun setRouteHelpHidden(hidden: Boolean) {
        context.settingsDataStore.edit { it[Keys.ROUTE_HELP_HIDDEN] = hidden }
    }

    suspend fun setRouteMarkedLevel(level: MarkedLevel) {
        context.settingsDataStore.edit { it[Keys.ROUTE_MARKED_LEVEL] = level.name }
    }

    suspend fun setRouteProposalLevel(level: ProposalLevel) {
        context.settingsDataStore.edit { it[Keys.ROUTE_PROPOSAL_LEVEL] = level.name }
    }

    suspend fun setCalibrationStatsVersion(version: Int) {
        context.settingsDataStore.edit { it[Keys.CALIBRATION_STATS_VERSION] = version }
    }

    suspend fun setPhotoStorageMode(mode: PhotoStorageMode) {
        context.settingsDataStore.edit { it[Keys.PHOTO_STORAGE_MODE] = mode.name }
    }

    suspend fun setSpeedCalibrationMode(mode: SpeedCalibrationMode) {
        context.settingsDataStore.edit { it[Keys.MODE] = mode.name }
    }

    // RIC-115 : pauseFractionPercent est un paramètre à part entière, pas un défaut : un défaut
    // écraserait silencieusement la provision de pause persistée à chaque appel de
    // setManualSpeed/setManualPenalty (SettingsViewModel), qui n'ont eux-mêmes que speed/penalty à
    // faire varier. Les trois appelants (setManualSpeed, setManualPenalty, setManualPause) passent
    // donc chacun les trois valeurs, en ne faisant varier que celle qui les concerne, même
    // discipline que manualCalibration.value déjà utilisé pour recomposer les deux champs existants.
    suspend fun setManualCalibration(walkingSpeedKmh: Double, elevationGainPenaltyMetersPerKm: Double, pauseFractionPercent: Double) {
        context.settingsDataStore.edit {
            it[Keys.MANUAL_SPEED] = walkingSpeedKmh
            it[Keys.MANUAL_PENALTY] = elevationGainPenaltyMetersPerKm
            it[Keys.MANUAL_PAUSE] = pauseFractionPercent
        }
    }

    suspend fun setAutoCalibration(calibration: SpeedCalibration) {
        context.settingsDataStore.edit {
            it[Keys.AUTO_SPEED] = calibration.walkingSpeedKmh
            it[Keys.AUTO_PENALTY] = calibration.elevationGainPenaltyMetersPerKm
            it[Keys.AUTO_PAUSE] = calibration.pauseFractionPercent
        }
    }

    // Selection ids are persisted together with their resulting calibration: they're only ever
    // written back together (see JournalViewModel.confirmCalibrationSelection), so there's no
    // window where one could be stale relative to the other.
    suspend fun setSelectionCalibration(calibration: SpeedCalibration, trackIds: Set<String>) {
        context.settingsDataStore.edit {
            it[Keys.SELECTION_SPEED] = calibration.walkingSpeedKmh
            it[Keys.SELECTION_PENALTY] = calibration.elevationGainPenaltyMetersPerKm
            it[Keys.SELECTION_PAUSE] = calibration.pauseFractionPercent
            it[Keys.SELECTED_TRACK_IDS] = trackIds.joinToString(",")
        }
    }

    suspend fun setNonFreeFeaturesDisabled(disabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.NON_FREE_DISABLED] = disabled }
    }

    suspend fun setLastBackupAtMillis(millis: Long) {
        context.settingsDataStore.edit { it[Keys.LAST_BACKUP_AT] = millis }
    }

    suspend fun setPhotosEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.PHOTOS_ENABLED] = enabled }
    }

    companion object {
        // RIC-204 : appelé par BackupManager.restore() juste après avoir remplacé
        // bivouac_settings.preferences_pb, pour que la prochaine lecture (un ViewModel neuf y
        // compris) rouvre le fichier fraîchement restauré au lieu de servir le cache d'avant.
        fun resetCache() = settingsDataStoreHolder.reset()
    }
}
