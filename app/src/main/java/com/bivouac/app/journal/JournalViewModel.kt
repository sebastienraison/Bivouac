package com.bivouac.app.journal

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bivouac.app.R
import com.bivouac.app.bilan.BilanRecord
import com.bivouac.app.bilan.BilanStatsCalculator
import com.bivouac.app.bilan.JournalOpenRequest
import com.bivouac.app.data.db.CalibrationRefresh
import com.bivouac.app.data.db.DuplicateMatch
import com.bivouac.app.data.db.LoggedTrackDayEntity
import com.bivouac.app.data.db.LoggedTrackEntity
import com.bivouac.app.data.db.LoggedTrackPhotoEntity
import com.bivouac.app.data.db.LoggedTrackRepository
import com.bivouac.app.data.db.PendingPhotoAdd
import com.bivouac.app.data.db.PhotoAddReport
import com.bivouac.app.data.db.PhotoDisplayOrder
import com.bivouac.app.data.db.PhotoPositionUpdate
import com.bivouac.app.data.db.PreparedImport
import com.bivouac.app.data.db.SystemTag
import com.bivouac.app.data.db.refusedStops
import com.bivouac.app.data.gpx.BIVOUAC_REVIEW_VERSION
import com.bivouac.app.data.gpx.DetectedBivouac
import com.bivouac.app.data.gpx.RealDurationCalculator
import com.bivouac.app.data.gpx.SpeedCalibration
import com.bivouac.app.data.gpx.SpeedCalibrationCalculator
import com.bivouac.app.data.gpx.TrackAnalysis
import com.bivouac.app.data.gpx.TrackAnalysisCalculator
import com.bivouac.app.data.model.BivouacPoint
import com.bivouac.app.data.model.DayJunctions
import com.bivouac.app.data.model.HikeTrack
import com.bivouac.app.data.model.Segment
import com.bivouac.app.data.model.TrekDayDates
import com.bivouac.app.data.operations.ExclusiveOperation
import com.bivouac.app.data.operations.ExclusiveOperations
import com.bivouac.app.data.operations.exclusiveOperationRefusalMessage
import com.bivouac.app.data.photo.MediaStorePhotoQuery
import com.bivouac.app.data.photo.PhotoAdjustments
import com.bivouac.app.data.photo.PhotoOriginalResolution
import com.bivouac.app.data.photo.PhotoPickerScope
import com.bivouac.app.data.photo.PhotoPositionCorrelator
import com.bivouac.app.data.photo.PhotoStorageMode
import com.bivouac.app.data.photo.PhotoStoragePolicy
import com.bivouac.app.data.photo.adjustments
import com.bivouac.app.data.photo.withAdjustments
import com.bivouac.app.data.prefs.MapLayerPreferences
import com.bivouac.app.data.prefs.SettingsPreferences
import com.bivouac.app.ui.components.WriteFailure
import com.bivouac.app.ui.components.runWriting
import com.bivouac.app.ui.map.MapLayer
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface JournalUiState {
    data object Overview : JournalUiState
    data object Loading : JournalUiState
    // daySegments (RIC-41) : la trace redécoupée par jour importé, pour la ventilation
    // « Total » + « Jour N » : voir LoggedTrackRepository.openDetail.
    //
    // initialCursorIndex (RIC-19) : non nul quand l'ouverture vient d'un record du Bilan portant
    // sur un jour précis d'un trek multi-jours (trek le plus long, bivouac le plus haut) : voir
    // openTrackById. Réutilise le curseur déjà affiché sur l'ElevationProfile (BIV-52) plutôt que
    // de construire une nouvelle navigation day-level, comme demandé par le ticket.
    data class Detail(
        val entry: LoggedTrackEntity,
        val track: HikeTrack,
        val daySegments: List<Segment>,
        val initialCursorIndex: Int? = null,
        // RIC-209 (brief Partie B) : mêmes lignes que daySegments (même ordre/taille), pour la
        // durée réelle (elapsedSeconds/pausedSeconds, lot 1) ; voir LoggedTrackRepository.LoggedTrackDetail.
        val days: List<LoggedTrackDayEntity> = emptyList(),
        // RIC-226 : arrêts des nuits détectées à l'intérieur d'un jour, en index de [track] ; voir
        // LoggedTrackRepository.LoggedTrackDetail.bivouacStopIndices.
        val bivouacStopIndices: List<Int> = emptyList(),
    ) : JournalUiState
    // BIV-48: a contemplative overview of several traces at once, entries in the order they
    // should get their (rotating) legend color, each paired with its parsed track.
    data class MultiTrack(val entries: List<Pair<LoggedTrackEntity, HikeTrack>>) : JournalUiState
    data class Error(val message: String) : JournalUiState
}

/**
 * RIC-146 lot 3 : résultat complet du mode Analyse d'un détail du Journal (conception section 5,
 * "Records" du cran Détails), rendu par [JournalViewModel.computeAnalysis]. [records] vient de
 * [BilanStatsCalculator.recordsHeldBy] : les records du Bilan détenus par cette rando précise.
 * [timeline] (RIC-146 lot 7) : part de marche, résumé par nature de terrain et chiffres de la
 * conception 2 (section 4), calculés par [com.bivouac.app.data.gpx.TrackTimelineCalculator] sur ce
 * même [analysis].
 */
data class JournalAnalysisResult(
    val analysis: TrackAnalysis,
    val records: List<BilanRecord>,
    val timeline: com.bivouac.app.data.gpx.TrackTimeline,
)

// RIC-65 écran 3 : le sélecteur a renvoyé plusieurs fichiers, et rien ne permet de deviner s'il
// s'agit d'un trek en plusieurs jours ou de plusieurs sorties indépendantes : l'utilisateur
// tranche explicitement à chaque fois, sans heuristique de date ni de proximité.
data class MultiFileImportChoice(val fileCount: Int)

// Bilan d'un import « sorties séparées » : chaque fichier est traité indépendamment, donc l'échec
// ou le doublon de l'un n'empêche pas les autres d'entrer, d'où ce compte rendu de fin de lot,
// là où un import d'une seule sortie se contente d'ouvrir la trace importée.
// probableDuplicateNames : les traces importées malgré une ressemblance avec une sortie déjà
// présente (cf. processNextSeparateImport). Nommées, et pas seulement comptées : « 3 doublons
// possibles » n'est pas actionnable, l'utilisateur ne saurait pas lesquelles aller vérifier.
data class SeparateImportReport(
    val imported: Int,
    val duplicatesSkipped: Int,
    val failed: Int,
    val probableDuplicateNames: List<String> = emptyList(),
)

// Non nul du premier fichier lu jusqu'à la toute fin de l'opération, calibration comprise. Sert à
// bloquer l'écran : pouvoir ouvrir une autre trace pendant qu'un import écrit en base est un
// risque d'état incohérent, pas seulement un inconfort. La calibration en fait partie parce
// qu'elle est, aujourd'hui, l'étape la plus lente des deux (voir refreshAutoCalibration).
sealed interface ImportProgress {
    // done vaut 0 pour un trek en plusieurs jours : prepareImport lit ses fichiers d'un bloc, il
    // n'y a pas d'étape intermédiaire à montrer. Un lot de sorties séparées, lui, avance fichier
    // par fichier et peut donc compter.
    data class Reading(val done: Int, val total: Int) : ImportProgress

    data object Calibrating : ImportProgress
}

/**
 * Ce que la liste du Journal sait des jours d'une trace. [dates] peut être vide ou incomplète, un
 * GPX pouvant n'avoir aucun horodatage, alors que [dayCount] est toujours juste.
 *
 * D'où [bivouacCount] tiré de [dayCount] et non du nombre de dates : sur une trace importée, une
 * nuit dehors est exactement une coupure entre deux fichiers, connue même sans horodatage.
 */
data class JournalDayInfo(
    val dayCount: Int,
    val dates: List<LocalDate>,
    // RIC-209 (brief Partie B) : durée réelle de la rando entière (somme des elapsedSeconds de ses
    // jours, nuits exclues) ; `null` si au moins un jour n'a pas d'horodatage exploitable (brief
    // "rando sans horodatage" : l'app n'a pas de durée réelle, repli sur l'estimation ailleurs).
    val realDuration: RealDurationCalculator.RealDuration? = null,
    // RIC-231 : faux si au moins un jour de la rando n'a pas d'altitude exploitable
    // (logged_track_day.elevationAvailable) : on n'affiche pas un D+ partiel, la liste dit
    // « indisponible ». Calculé sur les jours déjà chargés pour la liste, sans rien reparser. Une
    // colonne encore nulle (pas rattrapée) se lit comme disponible.
    val elevationAvailable: Boolean = true,
) {
    val bivouacCount: Int get() = (dayCount - 1).coerceAtLeast(0)
}

// RIC-40 : tout ce dont la Planification a besoin pour ouvrir cette trace du Journal comme un
// nouveau plan éditable : construit ici, et pas dans GpxImportViewModel, parce que seul le côté
// Journal connaît les frontières entre jours. La trace du Journal, elle, n'est jamais touchée :
// elle est immuable une fois importée. bivouacPoints porte déjà un point par jonction de fichiers
// (vide pour une trace d'un seul jour) ; l'écran d'arrivée le charge comme n'importe quelle autre
// sélection de bivouacs.
data class DuplicatePlanRequest(
    val track: HikeTrack,
    val bivouacPoints: List<BivouacPoint>,
    val suggestedName: String,
    // RIC-121 : le nom de la sortie du Journal, tel qu'il s'y affiche. [suggestedName] vaut déjà
    // « Copie de ... » : le dialogue de remplacement côté Planification a besoin de l'original.
    val sourceName: String,
)

/**
 * RIC-149 : laquelle des deux opérations photo longues est en cours.
 *
 * Les deux se comptent en secondes sur un lot réel et méritent le même dialogue bloquant, mais
 * elles ne racontent pas la même chose à l'utilisateur : [IMPORT] copie ce qu'il vient de choisir,
 * [COMMIT] écrit ce qu'il vient d'enregistrer. Seul le titre du dialogue les distingue.
 *
 * L'import est de loin la plus longue des deux (lecture EXIF, empreinte et copie complète des
 * octets, par photo), là où l'enregistrement se résume à un renommage et un insert : c'est
 * pourtant lui qui n'avait qu'un discret indicateur en marge du bandeau, pendant que la croix de
 * l'écran restait cliquable. Voir JournalScreen.
 */
enum class PhotoOperationPhase { IMPORT, COMMIT }

/**
 * RIC-149 : où en est l'opération photo en cours, quelle qu'elle soit.
 *
 * Non nul du geste qui la déclenche (validation du sélecteur pour [PhotoOperationPhase.IMPORT],
 * disquette ou « Enregistrer » du dialogue de sortie pour [PhotoOperationPhase.COMMIT]) jusqu'à la
 * dernière photo traitée. L'écran s'en sert pour bloquer, voir JournalScreen : tant que ce compte
 * avance, plus rien n'est manipulable et la sortie n'a pas lieu.
 *
 * Un seul flux pour les deux phases, et non deux flux parallèles : elles ne peuvent pas se
 * chevaucher (l'une comme l'autre bloque l'écran d'où part le geste qui lancerait la seconde), et
 * un flux unique est ce qui garantit qu'un seul dialogue existe, sans arbitrage à écrire côté UI.
 *
 * En phase [PhotoOperationPhase.COMMIT], [total] additionne les suppressions et les ajouts, dans
 * cet ordre : ce sont les deux moitiés du même geste, et les compter séparément donnerait deux
 * barres qui se succèdent pour une seule attente.
 */
data class PhotoOperationProgress(val phase: PhotoOperationPhase, val done: Int, val total: Int)

/**
 * RIC-170/171/166 : les trois brouillons du lot 2 combinés en une seule valeur. Voir
 * [JournalViewModel] (`_pendingPhotoPlacementEdits`) pour la raison (rester à cinq flux combinés
 * dans [JournalViewModel.currentPhotos]) : cette classe n'est qu'un panier de transport, elle ne
 * porte aucune règle.
 */
/**
 * RIC-166/178 : une position en attente, glissement manuel OU retour à la position automatique du
 * menu Position. [approximate] doit voyager avec l'index depuis RIC-178 : un simple `Map<Long, Int>`
 * ne pouvait porter qu'un repositionnement manuel (toujours confirmé, donc toujours certain) ; « …
 * selon l'heure de prise de vue » écrit désormais une position que la carte doit pouvoir afficher
 * comme approximative (voir positionUncertain).
 */
private data class PendingPosition(val pointIndex: Int, val approximate: Boolean)

private data class PendingPhotoPlacementEdits(
    val captions: Map<Long, String?> = emptyMap(),
    val shownOnMap: Map<Long, Boolean> = emptyMap(),
    val positions: Map<Long, PendingPosition> = emptyMap(),
)

/** RIC-149/170/171/166 : le panier intermédiaire de [JournalViewModel.currentPhotos], même raison. */
private data class PhotoOverlayState(
    val photos: List<LoggedTrackPhotoEntity>,
    val pendingAdds: List<PendingPhotoAdd>,
    val pendingDeletions: Set<Long>,
    val pendingAdjustments: Map<Long, PhotoAdjustments>,
    val placementEdits: PendingPhotoPlacementEdits,
)

/**
 * RIC-227 : une série de questions « Arrêt prolongé détecté » en cours, avec les réponses déjà données
 * (dans l'ordre de [questions]). [Import] : un import en attente d'enregistrement, rien n'est écrit
 * avant la dernière réponse.
 */
private sealed class BivouacSession {
    abstract val questions: List<BivouacReview.Question>
    val answers: MutableList<BivouacReview.Answer> = mutableListOf()

    /** La question de rang [index] telle que l'écran l'affiche ; sans nom de rando par défaut. */
    open fun questionAt(index: Int): BivouacQuestion =
        BivouacQuestion(trackName = null, bivouac = questions[index].bivouac, number = index + 1, total = questions.size)

    class Import(val prepared: PreparedImport, override val questions: List<BivouacReview.Question>) : BivouacSession()

    /**
     * Action de menu « Détecter les bivouacs » sur la rando [entry] ouverte, dont les jours avaient
     * les identifiants [dayIds] (dans l'ordre) au moment de la détection.
     */
    class Menu(
        val entry: LoggedTrackEntity,
        val dayIds: List<Long>,
        override val questions: List<BivouacReview.Question>,
    ) : BivouacSession()

    /**
     * Questions d'après le rapport d'un import en sorties séparées : plusieurs randos déjà
     * enregistrées (clé : leur identifiant), nom de la rando dans le titre, compteur global,
     * réponses d'une rando appliquées dès sa dernière question.
     */
    class SeparateImports(val batch: BivouacReviewBatch<String>) : BivouacSession() {
        override val questions: List<BivouacReview.Question> = batch.tracks.flatMap { it.questions }
        override fun questionAt(index: Int): BivouacQuestion = batch.questionAt(index)
    }
}

class JournalViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = LoggedTrackRepository(application)
    // Resolver de l'application, et pas celui passé par l'écran : un import peut s'étaler sur
    // plusieurs allers-retours avec l'utilisateur (avertissement de doublon), il ne doit pas
    // garder une référence vers un Context d'Activity pendant ce temps. Les permissions de
    // lecture accordées par le sélecteur valent pour tout le process.
    private val contentResolver = application.contentResolver
    private val mapLayerPreferences = MapLayerPreferences(application)
    private val settingsPreferences = SettingsPreferences(application)

    private val _tracks = MutableStateFlow<List<LoggedTrackEntity>>(emptyList())
    // RIC-65 : liste non filtrée, pour distinguer « aucune trace jamais importée » (écran 1, CTA
    // plein écran) d'un « filtre à zéro résultat » (écran 3, la banque n'est pas vide) : filteredTracks
    // seul ne permet pas cette distinction une fois un filtre actif.
    val tracks: StateFlow<List<LoggedTrackEntity>> = _tracks.asStateFlow()

    // La toute première lecture de la base n'est pas instantanée : tant qu'elle n'a pas abouti,
    // _tracks vaut encore emptyList() par construction, indiscernable d'un journal vraiment vide.
    // Sans ce drapeau, un démarrage à froid sur le Journal (RIC-106) avec une base déjà bien
    // remplie affichait une bouffée de l'écran « aucune rando pour l'instant » avant de basculer
    // sur la liste réelle. Passe à true une fois pour de bon dès la première lecture aboutie ;
    // les rafraîchissements suivants (refresh() est rappelé après le rattrapage ci-dessous, et à
    // chaque import) n'ont plus besoin d'y retoucher.
    private val _tracksLoaded = MutableStateFlow(false)
    val tracksLoaded: StateFlow<Boolean> = _tracksLoaded.asStateFlow()

    // trackId -> its tags, for every track that has at least one; drives both the filter chips
    // (distinct values across all tracks) and which entries a filter selection keeps.
    private val _tagsByTrackId = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val tagsByTrackId: StateFlow<Map<String, List<String>>> = _tagsByTrackId.asStateFlow()

    // Le brut, jamais exposé : une sélection peut porter sur un tag libre qui disparaît ensuite
    // (dernière trace qui le portait démarquée) sans que rien ici ne le sache spontanément : voir
    // selectedFilterTags plus bas, qui recale contre les tags encore réellement présents.
    private val _selectedFilterTags = MutableStateFlow<Set<String>>(emptySet())

    // Recalée contre les tags qui existent encore quelque part (système, toujours offerts, ou
    // portés par au moins une trace) : sans ça, démarquer la dernière trace d'un tag libre filtré
    // faisait disparaître ce tag de la rangée de chips tout en laissant la liste filtrée dessus,
    // donc vide sans aucun chip actif ne l'expliquant. Seul un aller-retour sur l'écran (qui
    // recrée le ViewModel) remettait les pendules à l'heure.
    val selectedFilterTags: StateFlow<Set<String>> = combine(_selectedFilterTags, _tagsByTrackId) { selected, tagsByTrackId ->
        val stillValid = SystemTag.entries.map { it.value }.toSet() + tagsByTrackId.values.flatten()
        selected intersect stillValid
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    // trackId -> ce que la liste doit savoir de ses jours, pour distinguer un trek d'une sortie
    // d'un jour : leurs dates, et leur nombre. Les dates manquent tant que le rattrapage n'a pas
    // relevé celles d'une trace, auquel cas la liste se contente de la date de départ, comme
    // avant ; le nombre de jours, lui, est toujours connu.
    private val _dayInfoByTrackId = MutableStateFlow<Map<String, JournalDayInfo>>(emptyMap())
    val dayInfoByTrackId: StateFlow<Map<String, JournalDayInfo>> = _dayInfoByTrackId.asStateFlow()

    /**
     * RIC-141 : les traces qui ont au moins une photo, pour le picto de la liste. Une requête pour
     * toute la banque au rafraîchissement, sur le modèle de [tagsByTrackId], puis mise à jour au
     * point d'écriture (voir saveDetails) : la liste ne se relit pas après une sauvegarde de
     * détail, et un picto qui n'apparaît qu'au prochain lancement serait pire que pas de picto.
     *
     * RIC-152 : vide quand les photos sont débrayées dans les Réglages, comme [currentPhotos] :
     * annoncer des photos qu'aucun écran ne montrera n'aurait aucun sens. Rien n'est perdu, la
     * base est intacte et réactiver fait tout revenir.
     */
    private val _trackIdsWithPhotos = MutableStateFlow<Set<String>>(emptySet())
    val trackIdsWithPhotos: StateFlow<Set<String>> =
        combine(_trackIdsWithPhotos, settingsPreferences.photosEnabled) { ids, enabled ->
            if (enabled) ids else emptySet()
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    // OR semantics: a track matching any one selected tag is kept; narrows what's browsable,
    // doesn't require an exact combination match. Sur selectedFilterTags (déjà recalée) et non sur
    // le brut, pour que ce que la liste montre et ce que les chips montrent racontent la même chose.
    val filteredTracks: StateFlow<List<LoggedTrackEntity>> =
        combine(_tracks, _tagsByTrackId, selectedFilterTags) { tracks, tagsByTrackId, selected ->
            if (selected.isEmpty()) {
                tracks
            } else {
                tracks.filter { entry -> tagsByTrackId[entry.id]?.any { it in selected } == true }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow<JournalUiState>(JournalUiState.Overview)
    val uiState: StateFlow<JournalUiState> = _uiState.asStateFlow()

    // Tags of whichever track is currently open, kept separate from
    // tagsByTrackId's bulk map so editing one track doesn't need re-querying every track's tags.
    private val _currentTags = MutableStateFlow<List<String>>(emptyList())
    val currentTags: StateFlow<List<String>> = _currentTags.asStateFlow()

    // RIC-43 : photos de la trace actuellement ouverte, telles qu'elles sont en base : même raison
    // d'être séparée que currentTags ci-dessus.
    //
    // RIC-149 : ce flux ne bouge plus qu'aux sauvegardes. Ce que l'écran affiche pendant une
    // édition, c'est currentPhotos plus bas, qui y superpose les ajouts en transit et retranche les
    // suppressions en attente.
    private val _currentPhotos = MutableStateFlow<List<LoggedTrackPhotoEntity>>(emptyList())

    /**
     * RIC-149 : les photos choisies pendant l'édition en cours, copiées en zone de transit et pas
     * encore enregistrées. Voir [PendingPhotoAdd].
     */
    private val _pendingPhotoAdds = MutableStateFlow<List<PendingPhotoAdd>>(emptyList())

    /**
     * RIC-149 : les photos que l'utilisateur a demandé à supprimer pendant l'édition en cours.
     * Elles disparaissent immédiatement de l'affichage, mais leur ligne et leur fichier ne sont
     * touchés qu'à la sauvegarde : abandonner l'édition les rend telles qu'elles étaient.
     */
    private val _pendingPhotoDeletions = MutableStateFlow<Set<Long>>(emptySet())

    /**
     * RIC-143 / RIC-144 : les ajustements posés dans l'éditeur « Ajuster » pendant l'édition en
     * cours, par identifiant d'affichage.
     *
     * Une seule carte pour les photos déjà enregistrées ET pour les ajouts encore en transit : les
     * deux s'affichent de la même façon dans le bandeau, donc les deux s'ajustent de la même façon.
     * C'est à la sauvegarde qu'elles se séparent : les premières deviennent un UPDATE, les secondes
     * partent avec l'insert de leur ligne (voir [saveDetails]).
     *
     * ⚠️ Leçon RIC-149, et elle vaut un test à elle seule (JournalPhotoAdjustmentsTest) : cette
     * carte DOIT compter dans [photosDirty]. Sans ça, une édition qui n'aurait fait que recadrer
     * sortirait par « rien à enregistrer », et le travail serait perdu sans un mot.
     */
    private val _pendingPhotoAdjustments = MutableStateFlow<Map<Long, PhotoAdjustments>>(emptyMap())

    /**
     * RIC-170 : les légendes posées pendant l'édition en cours, par identifiant d'affichage. Une
     * valeur nulle veut dire « légende retirée », distincte d'une absence de clé (« rien de changé
     * ici »), exactement comme [PendingPhotoAdd.caption] côté transit.
     *
     * Même patron que [_pendingPhotoAdjustments], y compris la leçon RIC-149 : voir [photosDirty].
     */
    private val _pendingPhotoCaptions = MutableStateFlow<Map<Long, String?>>(emptyMap())

    /**
     * RIC-171 : « Retirer de la carte » / « Replacer sur la carte » posé pendant l'édition en
     * cours. Même patron que [_pendingPhotoAdjustments].
     */
    private val _pendingPhotoShownOnMap = MutableStateFlow<Map<Long, Boolean>>(emptyMap())

    /**
     * RIC-166 : le nouvel index de point posé par un glissement dans le mode placement, pendant
     * l'édition en cours. Même patron que [_pendingPhotoAdjustments] : chaque position intermédiaire
     * du glissement réécrit directement cette carte (pas de distinction aperçu/validé, voir
     * [requestPhotoPlacementDrag]), et c'est la disquette qui la rend définitive.
     */
    private val _pendingPhotoPositions = MutableStateFlow<Map<Long, PendingPosition>>(emptyMap())

    // RIC-170/171/166 : les trois cartes du lot 2 combinées en une seule fois, pour que
    // currentPhotos ci-dessous reste à cinq flux combinés (limite de l'overload combine() à cinq
    // paramètres typés) plutôt que huit.
    private val _pendingPhotoPlacementEdits = combine(
        _pendingPhotoCaptions,
        _pendingPhotoShownOnMap,
        _pendingPhotoPositions,
    ) { captions, shownOnMap, positions -> PendingPhotoPlacementEdits(captions, shownOnMap, positions) }

    // RIC-152 : le débrayage est appliqué ici, à la source, et pas seulement en cachant le bandeau
    // côté écran. Tout ce qui montre des photos part de ce flux : bandeau, galerie, marqueurs de
    // la carte, bulle du curseur, visionneuse : le rendre vide quand la fonctionnalité est
    // désactivée est ce qui garantit qu'il n'en reste nulle part, sans avoir à se souvenir de
    // poser une condition à chaque point d'affichage.
    //
    // _currentPhotos, lui, continue de porter la vérité de la base : rien n'est supprimé, et
    // réactiver fait tout revenir sans relire quoi que ce soit.
    //
    // RIC-149 : les ajouts en attente sont rendus comme des photos ordinaires (voir
    // toDisplayEntity).
    //
    // Ils étaient concaténés en fin de liste, dans l'ordre où ils avaient été choisis, en pariant
    // que personne n'attend d'une photo qu'on vient d'ajouter qu'elle se glisse ailleurs sous ses
    // yeux. La recette a tranché l'inverse : une photo du matin ajoutée en fin d'édition se posait
    // en bout de bandeau, puis sautait à sa place chronologique à la sauvegarde : le bandeau
    // racontait deux histoires différentes à quelques secondes d'écart. La liste combinée est donc
    // triée exactement comme la requête DAO l'aurait rendue, voir PhotoDisplayOrder.
    //
    // RIC-143/144 : les ajustements en attente sont superposés ici, au même endroit et pour la même
    // raison. Toutes les surfaces (bandeau, grille, bulle, visionneuse) partent de ce flux : poser
    // la superposition une fois ici suffit à ce qu'un recadrage se voie partout AVANT même d'être
    // enregistré, et à ce qu'un abandon le fasse disparaître partout d'un coup.
    val currentPhotos: StateFlow<List<LoggedTrackPhotoEntity>> =
        combine(
            combine(
                _currentPhotos,
                _pendingPhotoAdds,
                _pendingPhotoDeletions,
                _pendingPhotoAdjustments,
                _pendingPhotoPlacementEdits,
            ) { photos, pendingAdds, pendingDeletions, pendingAdjustments, placementEdits ->
                PhotoOverlayState(photos, pendingAdds, pendingDeletions, pendingAdjustments, placementEdits)
            },
            settingsPreferences.photosEnabled,
        ) { state, enabled ->
            if (!enabled) {
                emptyList()
            } else {
                val kept = state.photos.filterNot { it.id in state.pendingDeletions }
                // Un ajout dont l'empreinte est déjà en base vient d'être enregistré : la liste
                // relue le porte désormais, la version en transit ferait double emploi. C'est ce
                // qui permet à la sauvegarde de publier la nouvelle liste AVANT de vider les
                // attentes, donc sans que les vignettes clignotent : l'ordre inverse les ferait
                // disparaître le temps d'un aller-retour disque.
                val savedHashes = kept.mapTo(mutableSetOf()) { it.contentHash }
                (kept + state.pendingAdds.filterNot { it.contentHash in savedHashes }.map { it.toDisplayEntity() })
                    .map { photo ->
                        var overlaid = state.pendingAdjustments[photo.id]?.let(photo::withAdjustments) ?: photo
                        // RIC-170/171/166 : même superposition que les ajustements ci-dessus, pour
                        // les trois nouveautés du lot 2. containsKey et non `?:` : une légende
                        // retirée vaut null, ce que `?:` prendrait pour « rien à superposer ».
                        if (photo.id in state.placementEdits.captions) {
                            overlaid = overlaid.copy(caption = state.placementEdits.captions[photo.id])
                        }
                        state.placementEdits.shownOnMap[photo.id]?.let {
                            overlaid = overlaid.copy(shownOnMap = it)
                        }
                        state.placementEdits.positions[photo.id]?.let {
                            overlaid = overlaid.copy(positionPointIndex = it.pointIndex, positionApproximate = it.approximate)
                        }
                        overlaid
                    }
                    .sortedWith(PhotoDisplayOrder)
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * RIC-149 : non nul pendant qu'un import ou un enregistrement de photos est en cours. Voir
     * [PhotoOperationProgress], [addPhotos] et [saveDetails] pour ce qui le pose et le retire.
     */
    private val _photoOperationProgress = MutableStateFlow<PhotoOperationProgress?>(null)
    val photoOperationProgress: StateFlow<PhotoOperationProgress?> = _photoOperationProgress.asStateFlow()

    /**
     * RIC-149 : y a-t-il, côté photos, quelque chose que la disquette enregistrerait ? L'écran
     * l'agrège avec ses propres brouillons (tags, note) pour décider de l'icône de sauvegarde et de
     * l'avertissement de sortie : voir ThreeStopJournalDetail.
     */
    val photosDirty: StateFlow<Boolean> =
        combine(
            _pendingPhotoAdds,
            _pendingPhotoDeletions,
            _pendingPhotoAdjustments,
            _pendingPhotoPlacementEdits,
        ) { adds, deletions, adjustments, placementEdits ->
            // RIC-143/144 : les ajustements comptent, au même titre qu'un ajout ou une suppression.
            // C'est la condition pour que la croix propose « Enregistrer » et que la disquette
            // s'allume après un simple recadrage.
            // RIC-170/171/166 : leçon RIC-149 répétée pour les trois nouveautés du lot 2 : une
            // légende, un retrait de la carte ou un repositionnement DOIVENT compter ici, sans quoi
            // l'édition sortirait par « rien à enregistrer » et le geste serait perdu sans un mot.
            adds.isNotEmpty() || deletions.isNotEmpty() || adjustments.isNotEmpty() ||
                placementEdits.captions.isNotEmpty() || placementEdits.shownOnMap.isNotEmpty() ||
                placementEdits.positions.isNotEmpty()
        }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // Lu par l'écran pour masquer le bandeau Photos lui-même, ce qu'une liste vide ne suffirait
    // pas à faire (elle donnerait « Aucune photo pour l'instant » et un bouton d'ajout).
    val photosEnabled: StateFlow<Boolean> = settingsPreferences.photosEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    // RIC-43 : les photos de la trace ouverte dont la copie locale a disparu. Dérivé de
    // currentPhotos plutôt que recalculé dans chacune des cinq fonctions qui l'écrivent, et
    // recalculé sur Dispatchers.IO parce que c'est un stat par photo. La carte s'en sert pour ne
    // pas planter de marqueur sur une photo qu'elle ne peut pas montrer, les vignettes pour
    // afficher « photo absente » : la ligne, elle, n'est jamais supprimée (voir
    // LoggedTrackRepository.missingPhotoFileIds).
    val missingPhotoIds: StateFlow<Set<Long>> = _currentPhotos
        .map { photos -> withContext(Dispatchers.IO) { repository.missingPhotoFileIds(photos) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    // RIC-43 : erreur d'une action photo, exposée à l'UI sur le modèle de _importError plus bas.
    // Toutes les actions photo touchent des Uri de sélecteur et des fichiers : une Uri révoquée
    // entre la sélection et l'ajout, une permission retirée pendant qu'on lit MediaStore, un
    // fichier disparu : autant de cas réels qui remontaient jusqu'ici hors de viewModelScope,
    // donc en crash de l'app.
    private val _photoError = MutableStateFlow<String?>(null)
    val photoError: StateFlow<String?> = _photoError.asStateFlow()

    // RIC-23 (lot D2) : l'échec d'une écriture demandée par l'utilisateur dans le Journal (renommer
    // une sortie, étiquettes et note d'une sortie), message commun à toute l'app : voir
    // WriteFailure. Distinct de photoError, dont les messages propres ne changent pas.
    private val _writeFailure = MutableStateFlow<WriteFailure?>(null)
    val writeFailure: StateFlow<WriteFailure?> = _writeFailure.asStateFlow()

    fun dismissWriteFailure() {
        _writeFailure.value = null
    }

    // Non nul quand un lot d'ajout s'est terminé avec quelque chose à signaler : voir addPhotos
    // pour ce qui compte comme tel.
    private val _photoAddReport = MutableStateFlow<PhotoAddReport?>(null)
    val photoAddReport: StateFlow<PhotoAddReport?> = _photoAddReport.asStateFlow()

    // Confirmation par dialogue avant suppression d'une photo (décidé en séance de conception) :
    // même mécanique que _deleteTarget pour une trace entière, plus bas.
    private val _photoDeleteTarget = MutableStateFlow<LoggedTrackPhotoEntity?>(null)
    val photoDeleteTarget: StateFlow<LoggedTrackPhotoEntity?> = _photoDeleteTarget.asStateFlow()

    // RIC-143/144 : non nul pendant que l'éditeur « Ajuster » est ouvert, et porte la photo qu'il
    // édite. Même mécanique que _photoDeleteTarget ci-dessus.
    private val _photoAdjustTarget = MutableStateFlow<LoggedTrackPhotoEntity?>(null)
    val photoAdjustTarget: StateFlow<LoggedTrackPhotoEntity?> = _photoAdjustTarget.asStateFlow()

    // RIC-170 : non nul pendant que le champ de saisie de la légende est ouvert. Même mécanique que
    // _photoAdjustTarget ci-dessus.
    private val _photoCaptionTarget = MutableStateFlow<LoggedTrackPhotoEntity?>(null)
    val photoCaptionTarget: StateFlow<LoggedTrackPhotoEntity?> = _photoCaptionTarget.asStateFlow()

    // RIC-166 : non nul pendant que la carte du détail Journal est en mode placement pour cette
    // photo. Un seul mode placement à la fois : poser une nouvelle cible en remplace une
    // éventuelle précédente plutôt que d'empiler.
    private val _photoPlacementTarget = MutableStateFlow<LoggedTrackPhotoEntity?>(null)
    val photoPlacementTarget: StateFlow<LoggedTrackPhotoEntity?> = _photoPlacementTarget.asStateFlow()

    // RIC-183 : l'entrée du brouillon de position que portait la cible AU MOMENT d'entrer dans le
    // mode placement courant (absente : null). C'est ce que « Annuler » restaure : rien de plus
    // ancien (un Terminé précédent dans la même édition reste acquis, voir cancelPhotoPlacement),
    // rien de la base (un glissement validé par la disquette n'existe déjà plus comme brouillon).
    // Un var simple et non un StateFlow : pure bookkeeping interne, aucun écran ne l'observe.
    private var photoPlacementEntrySnapshot: PendingPosition? = null

    // RIC-43 : non nul pendant que le sélecteur interne est ouvert, porte les candidats trouvés
    // par MediaStorePhotoQuery (éventuellement une liste vide, un vrai résultat « rien trouvé »
    // différent de « pas encore cherché »). Voir openPhotoPicker.
    private val _photoPickerCandidates = MutableStateFlow<List<Uri>?>(null)
    val photoPickerCandidates: StateFlow<List<Uri>?> = _photoPickerCandidates.asStateFlow()
    private val _photoPickerLoading = MutableStateFlow(false)
    val photoPickerLoading: StateFlow<Boolean> = _photoPickerLoading.asStateFlow()
    private var photoPickerJob: Job? = null

    // Périmètre courant du sélecteur. Remis à TRACK_DATES à chaque ouverture plutôt que conservé
    // d'une fois sur l'autre : c'est le mode qui a du sens dans le cas général, et le retrouver
    // ouvert sur toute la galerie parce qu'on y était allé une fois serait une régression
    // silencieuse du confort qu'il apporte.
    private val _photoPickerScope = MutableStateFlow(PhotoPickerScope.TRACK_DATES)
    val photoPickerScope: StateFlow<PhotoPickerScope> = _photoPickerScope.asStateFlow()

    // Shared with Planification: one "which map style" preference for the whole app, not a
    // per-screen setting. Satellite falls back to the free default while non-free features are
    // disabled (BIV-16), same as Planification's own selectedLayer.
    val selectedLayer: StateFlow<MapLayer> = combine(
        mapLayerPreferences.selectedLayer,
        settingsPreferences.nonFreeFeaturesDisabled,
    ) { layer, nonFreeDisabled ->
        if (nonFreeDisabled && layer == MapLayer.SATELLITE) MapLayer.HIKING else layer
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MapLayer.HIKING)

    val nonFreeFeaturesDisabled: StateFlow<Boolean> = settingsPreferences.nonFreeFeaturesDisabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // BIV-16 Vitesse personnalisée: whichever calibration is currently active, applied when
    // importing a new hike (existing entries keep the duration they were imported with).
    val activeCalibration: StateFlow<SpeedCalibration> = settingsPreferences.effectiveCalibration
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SpeedCalibration.DEFAULT)

    private val _importError = MutableStateFlow<String?>(null)
    val importError: StateFlow<String?> = _importError.asStateFlow()

    // Le match entier et pas seulement la trace ressemblante : l'avertissement ne dit pas la même
    // chose selon qu'il s'agit d'une sortie qui ressemble à une autre ou d'un jour déjà présent.
    private val _duplicateWarning = MutableStateFlow<DuplicateMatch?>(null)
    val duplicateWarning: StateFlow<DuplicateMatch?> = _duplicateWarning.asStateFlow()
    private var pendingImport: PreparedImport? = null

    // RIC-227 (lot 3 de la 2.7.0, conception RIC-222 §3.1 et §3.2) : la question « Bivouac
    // détecté » en cours, posée à l'import ou par l'action de menu « Détecter les bivouacs », une
    // à la fois, dans l'ordre de [BivouacReview.questions]. Non nulle tant qu'une réponse est
    // attendue ; les réponses sont mémorisées dans [bivouacSession] et appliquées ensemble une fois
    // la dernière donnée.
    private val _bivouacQuestion = MutableStateFlow<BivouacQuestion?>(null)
    val bivouacQuestion: StateFlow<BivouacQuestion?> = _bivouacQuestion.asStateFlow()
    private var bivouacSession: BivouacSession? = null

    // RIC-227 : résultat de l'action de menu quand il n'y a rien à demander (bivouac_detect_none
    // ou bivouac_detect_all_split), affiché dans un dialogue à un bouton.
    private val _bivouacDetectMessage = MutableStateFlow<String?>(null)
    val bivouacDetectMessage: StateFlow<String?> = _bivouacDetectMessage.asStateFlow()
    private var bivouacDetectionRunning = false

    // RIC-65 écran 3 : non nul tant que l'utilisateur n'a pas tranché entre trek multi-jours et
    // sorties séparées. Aucun fichier n'est lu avant ce choix : « Abandonner » ne peut donc pas
    // laisser d'import partiel derrière lui.
    private val _multiFileImportChoice = MutableStateFlow<MultiFileImportChoice?>(null)
    val multiFileImportChoice: StateFlow<MultiFileImportChoice?> = _multiFileImportChoice.asStateFlow()
    private var pendingChoiceUris: List<Uri> = emptyList()

    private val _separateImportReport = MutableStateFlow<SeparateImportReport?>(null)
    val separateImportReport: StateFlow<SeparateImportReport?> = _separateImportReport.asStateFlow()

    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    val importProgress: StateFlow<ImportProgress?> = _importProgress.asStateFlow()
    private var separateTotal = 0

    // File d'attente de l'import « sorties séparées » : non nulle du premier fichier au bilan de
    // fin. Elle survit à l'avertissement de doublon, qui la suspend puis la relance.
    private var separateQueue: ArrayDeque<Uri>? = null
    private var separateImported = 0
    private var separateDuplicatesSkipped = 0
    private var separateFailed = 0
    private val separateProbableNames = mutableListOf<String>()

    // RIC-227 : les randos du lot enregistrées à la version 0 parce qu'elles contiennent des
    // bivouacs, dans l'ordre d'import, avec leurs questions (déjà connues par prepareImport) :
    // posées une fois le rapport fermé (dismissSeparateImportReport).
    private val separateBivouacReviews = mutableListOf<BivouacReviewBatch.Track<String>>()

    private val _deleteTarget = MutableStateFlow<LoggedTrackEntity?>(null)
    val deleteTarget: StateFlow<LoggedTrackEntity?> = _deleteTarget.asStateFlow()

    // BIV-47: entered via long-press on a list row; while active, tapping a row toggles it
    // instead of opening it. Cleared automatically once the multi-trace map view is shown.
    private val _selectionModeActive = MutableStateFlow(false)
    val selectionModeActive: StateFlow<Boolean> = _selectionModeActive.asStateFlow()

    private val _selectedTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedTrackIds: StateFlow<Set<String>> = _selectedTrackIds.asStateFlow()

    // BIV-16: same selection mechanics as BIV-47 above, reused rather than duplicated, but
    // entered from Réglages ("Choisir les traces") to pick the Sélection calibration's tracks
    // instead of the map. While true, JournalScreen swaps "Afficher la sélection" for "Confirmer
    // la sélection" and confirming writes into SettingsPreferences instead of opening the map.
    private val _calibrationSelectionActive = MutableStateFlow(false)
    val calibrationSelectionActive: StateFlow<Boolean> = _calibrationSelectionActive.asStateFlow()

    init {
        refresh()
        // RIC-141 : le picto « a des photos » se périme sans que ce ViewModel n'en sache rien. Il
        // survit au changement de section (NavHost avec saveState/restoreState) et les photos
        // bougent depuis ailleurs : l'enregistrement d'une sortie ici, mais aussi la purge globale
        // des Réglages (RIC-152) et une restauration de sauvegarde. Sans ce recalage, la liste
        // annoncerait des photos supprimées jusqu'au prochain lancement de l'app.
        //
        // La fin d'une opération du registre d'exclusion (RIC-156) est le signal qui les couvre
        // toutes : tout ce qui touche en masse aux fichiers de photos y passe par construction, et
        // le relevé est une seule requête sur une colonne indexée. Pas besoin de distinguer
        // laquelle vient de finir : recompter est moins cher que raisonner dessus.
        viewModelScope.launch {
            ExclusiveOperations.current.collect { operation ->
                if (operation != null) return@collect
                val ids = withContext(Dispatchers.IO) {
                    runCatching { repository.trackIdsWithPhotos() }.getOrNull()
                }
                if (ids != null) _trackIdsWithPhotos.value = ids
            }
        }
        // RIC-149 : les fichiers de transit qu'un process tué en pleine édition a laissés derrière
        // lui. Ici, à l'ouverture du Journal : c'est le seul endroit d'où un transit peut naître,
        // et à cet instant précis aucune édition n'est en cours dans ce process, donc tout ce qui
        // s'y trouve est par construction périmé.
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // keptPaths et non un balayage aveugle : quitter le Journal puis y revenir aussitôt
                // détruit le ViewModel précédent alors que son enregistrement, lui, se poursuit
                // (NonCancellable, voir saveDetails). Ses fichiers de transit ne sont périmés qu'aux
                // yeux d'un ViewModel qui ne les connaît pas, d'où la liste partagée.
                runCatching { repository.purgePhotoTransit(keptPaths = transitPathsBeingCommitted.toSet()) }
                    .onFailure { Log.w("JournalViewModel", "Nettoyage des photos en transit interrompu", it) }
            }
        }
        // Rattrapage des colonnes dénormalisées, sans effet une fois la banque à jour. Lancé ici
        // plutôt qu'à l'ouverture de la base : c'est le seul endroit où le travail a un scope qui
        // s'annule (quitter le Journal l'interrompt) et où il ne retarde l'affichage de rien.
        viewModelScope.launch {
            val backfilled = withContext(Dispatchers.IO) {
                runCatching { repository.backfillDenormalizedFields() }
                    .onFailure { Log.w("JournalViewModel", "Rattrapage interrompu", it) }
                    .isSuccess
            }
            // Les plages de dates de la liste viennent des colonnes que le rattrapage remplit :
            // sans ce second passage, elles n'apparaîtraient qu'au prochain lancement.
            if (backfilled) refresh()
        }
    }

    private fun refresh() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                _tracks.value = repository.list()
                _tagsByTrackId.value = repository.tagsByTrackId()
                _trackIdsWithPhotos.value = repository.trackIdsWithPhotos()
                val zone = ZoneId.systemDefault()
                // RIC-209 (brief Partie B) : allDaysByTrackId() (RIC-19) donne aussi
                // elapsedSeconds/pausedSeconds (lot 1), nécessaires à la durée réelle de la liste et
                // des totaux ; remplace l'ancien daySummariesByTrackId, qui n'avait plus qu'un
                // appelant et ne portait pas ces deux colonnes (fondu dans allDaysByTrackId, voir
                // son commentaire).
                _dayInfoByTrackId.value = repository.allDaysByTrackId()
                    .mapValues { (_, days) ->
                        JournalDayInfo(
                            dayCount = days.size,
                            // Les jours sans horodatage exploitable, et ceux que le rattrapage n'a
                            // pas encore traités, sont absents : afficher les dates connues vaut
                            // mieux qu'inventer les autres. dayCount, lui, est toujours juste.
                            // RIC-233 : date de début ET date de fin de chaque jour, la fin
                            // dérivée de startedAtMillis + elapsedSeconds (TrekDayDates).
                            dates = TrekDayDates.ofStartAndElapsed(days.map { it.startedAtMillis to it.elapsedSeconds }, zone),
                            realDuration = RealDurationCalculator.forDays(days),
                            elevationAvailable = days.all { it.elevationAvailable != false },
                        )
                    }
            }
            _tracksLoaded.value = true
        }
    }

    fun setSelectedLayer(layer: MapLayer) {
        viewModelScope.launch { mapLayerPreferences.setSelectedLayer(layer) }
    }

    fun toggleFilterTag(tag: String) {
        _selectedFilterTags.value = _selectedFilterTags.value.let { if (tag in it) it - tag else it + tag }
    }

    fun openTrack(entry: LoggedTrackEntity) = openTrackInternal(entry, dayIndex = null)

    /**
     * RIC-19 §6 : point d'entrée depuis un record du Bilan (autre écran, autre ViewModel), même
     * boîte aux lettres que [onDuplicateToPlanification][com.bivouac.app.journal.DuplicatePlanRequest]
     * portée par MainActivity, voir BilanScreen/MainActivity). [dayIndex] non nul positionne le
     * curseur au premier point du jour correspondant une fois la trace chargée ; laissé nul pour
     * les records mono-jour, qui ouvrent la trace sans marquage particulier (RIC-19 §6).
     */
    fun openTrackById(id: String, dayIndex: Int? = null) {
        val entry = _tracks.value.find { it.id == id } ?: run {
            Log.w("JournalViewModel", "openTrackById: trace $id introuvable (supprimée depuis ?)")
            _uiState.value = JournalUiState.Error(string(R.string.journal_error_track_not_found))
            return
        }
        openTrackInternal(entry, dayIndex)
    }

    private fun openTrackInternal(entry: LoggedTrackEntity, dayIndex: Int?) {
        // RIC-149 : ouvrir une autre trace abandonne ce qui n'a pas été enregistré sur la
        // précédente : l'écran ne laisse pas partir une édition sale sans le demander (voir
        // ThreeStopJournalDetail.requestExit), mais l'état des photos ne doit dépendre d'aucune
        // promesse tenue ailleurs.
        discardPhotoEdits()
        _uiState.value = JournalUiState.Loading
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    repository.openDetail(entry.id) to repository.listPhotos(entry.id)
                }
            }.onSuccess { (detail, photos) ->
                _uiState.value = if (detail != null) {
                    _currentTags.value = _tagsByTrackId.value[entry.id].orEmpty()
                    _currentPhotos.value = photos
                    // Point du premier point du jour demandé : somme des tailles des jours qui le
                    // précèdent, la trace concaténée listant les jours dans cet ordre (voir
                    // LoggedTrackRepository.openDetail). coerceIn par prudence si le jour demandé
                    // n'existe plus (trace modifiée entre le calcul du record et le clic).
                    val cursor = dayIndex?.let { idx ->
                        detail.daySegments.take(idx).sumOf { it.points.size }
                            .coerceIn(0, (detail.track.points.size - 1).coerceAtLeast(0))
                    }
                    JournalUiState.Detail(entry, detail.track, detail.daySegments, cursor, detail.days, detail.bivouacStopIndices)
                } else {
                    JournalUiState.Error(string(R.string.journal_error_track_not_found))
                }
            }.onFailure {
                Log.e("JournalViewModel", "Échec de l'ouverture d'une trace du journal", it)
                _uiState.value = JournalUiState.Error(string(R.string.journal_error_track_unreadable))
            }
        }
    }

    /**
     * RIC-40 : null quand il n'y a rien à dupliquer (on n'est pas sur la vue détail). Les points
     * de bivouac tombent aux jonctions entre jours, voir [DayJunctions] : liste vide pour une
     * trace d'un seul jour, que la Planification ouvre alors comme n'importe quelle trace sans
     * bivouac. Rien n'est écrit ici : la trace du Journal reste telle qu'elle a été importée.
     *
     * RIC-265 : la copie remise à la Planification n'a plus d'heures (positions et altitudes
     * gardées) : un parcours y est purement géométrique, comme après « Inverser le parcours ».
     */
    fun buildDuplicateForPlanification(): DuplicatePlanRequest? {
        val state = _uiState.value as? JournalUiState.Detail ?: return null
        // RIC-227 : les nuits restées à l'intérieur d'un jour deviennent aussi des bivouacs, en plus
        // des jonctions entre jours.
        val bivouacIndices = JournalBivouacPoints.trackPointIndices(state.daySegments.map { it.points.size }, state.bivouacStopIndices)
        return DuplicatePlanRequest(
            track = state.track.copy(points = state.track.points.map { it.copy(time = null) }),
            bivouacPoints = bivouacIndices.map { BivouacPoint(id = UUID.randomUUID().toString(), trackPointIndex = it) },
            suggestedName = string(R.string.journal_detail_duplicate_name_prefix, state.entry.name),
            sourceName = state.entry.name,
        )
    }

    fun closeTrack() {
        // RIC-149 : même filet qu'à l'ouverture d'une autre trace : quitter la vue détail ne peut
        // pas laisser un transit vivant derrière lui.
        discardPhotoEdits()
        _uiState.value = JournalUiState.Overview
    }

    fun enterSelectionMode(initialId: String) {
        _selectionModeActive.value = true
        _selectedTrackIds.value = setOf(initialId)
    }

    fun exitSelectionMode() {
        _selectionModeActive.value = false
        _calibrationSelectionActive.value = false
        _selectedTrackIds.value = emptySet()
    }

    // Pre-checks whatever is already saved as the Sélection calibration's tracks, so reopening
    // this flow shows the current choice rather than starting from empty.
    fun enterCalibrationSelectionMode() {
        _calibrationSelectionActive.value = true
        _selectionModeActive.value = true
        viewModelScope.launch { _selectedTrackIds.value = settingsPreferences.selectedTrackIds.first() }
    }

    // The caller (JournalScreen) navigates back to Réglages immediately after calling this:
    // that pops this screen's NavBackStackEntry, which clears this ViewModel and cancels
    // viewModelScope. Without NonCancellable, that race routinely won the race against the write
    // below (calibrationSamples() parses GPX, never instant), so the confirmed selection just
    // never made it to disk; this is why "Confirmer la sélection (N)" wasn't reliably updating
    // Réglages' count. NonCancellable keeps this specific write alive past that cancellation.
    // JournalListContent already disables the confirm button below this: guarded again here in
    // case that ever gets bypassed, since a 1-trace Sélection can't be told apart from a genuine
    // 2+ fit (see SpeedCalibrationCalculator's MIN_TRACKS_FOR_CALIBRATION).
    fun confirmCalibrationSelection() {
        val ids = _selectedTrackIds.value
        if (ids.size < SpeedCalibrationCalculator.MIN_TRACKS_FOR_CALIBRATION) return
        exitSelectionMode()
        viewModelScope.launch {
            withContext(NonCancellable + Dispatchers.IO) {
                // RIC-114 : factorisé dans CalibrationRefresh (voir sa kdoc).
                CalibrationRefresh.refreshSelection(repository, settingsPreferences, ids)
            }
        }
    }

    fun toggleTrackSelection(id: String) {
        _selectedTrackIds.value = _selectedTrackIds.value.let { if (id in it) it - id else it + id }
    }

    // Standard "select all if not all selected yet, else clear" checkbox behavior, no partial
    // (indeterminate) visual state, just a plain toggle.
    fun toggleYearSelection(ids: List<String>) {
        _selectedTrackIds.value = if (_selectedTrackIds.value.containsAll(ids)) {
            _selectedTrackIds.value - ids.toSet()
        } else {
            _selectedTrackIds.value + ids
        }
    }

    // Nothing selected → everything currently listed (already tag-filtered if a filter is
    // active); a selection → just that. Either way, selection mode resets once the map opens.
    fun showOnMap() {
        val idsToShow = _selectedTrackIds.value.ifEmpty { filteredTracks.value.map { it.id }.toSet() }
        val entriesToShow = _tracks.value.filter { it.id in idsToShow }
        exitSelectionMode()
        _uiState.value = JournalUiState.Loading
        viewModelScope.launch {
            // RIC-127 : même filet que openTrack : un GPX illisible parmi la sélection ne doit
            // pas crasher l'app. Tout-ou-rien pour l'instant (comme openTrack), pas un skip
            // silencieux des traces en échec : à revoir si ça s'avère trop strict à l'usage.
            runCatching {
                withContext(Dispatchers.IO) {
                    entriesToShow.mapNotNull { entry -> repository.open(entry.id)?.let { entry to it } }
                }
            }.onSuccess { loaded ->
                _uiState.value = JournalUiState.MultiTrack(loaded)
            }.onFailure {
                Log.e("JournalViewModel", "Échec de l'affichage multi-traces sur la carte", it)
                _uiState.value = JournalUiState.Error(string(R.string.journal_error_track_unreadable))
            }
        }
    }

    fun closeMultiTrack() {
        _uiState.value = JournalUiState.Overview
    }

    fun renameCurrentTrack(name: String) {
        val entry = currentEntry() ?: return
        val trimmed = name.trim().ifBlank { return }
        viewModelScope.launch {
            // RIC-23 (lot D2) : un échec d'écriture affiche le message commun, l'ancien nom reste
            // affiché (rien n'est modifié en mémoire avant que l'écriture ait réussi).
            runWriting(TAG, "Échec du renommage d'une sortie du Journal") { // i18n-ok : message de journal, jamais affiché
                withContext(Dispatchers.IO) { repository.rename(entry.id, trimmed) }
            }.onFailure {
                _writeFailure.value = WriteFailure.of(it)
                return@launch
            }
            _tracks.value = _tracks.value.map { if (it.id == entry.id) it.copy(name = trimmed) else it }
            val state = _uiState.value as? JournalUiState.Detail
            if (state != null && state.entry.id == entry.id) {
                _uiState.value = JournalUiState.Detail(state.entry.copy(name = trimmed), state.track, state.daySegments, days = state.days, bivouacStopIndices = state.bivouacStopIndices)
            }
        }
    }

    /**
     * Commits a whole edit-mode draft at once (tags + note together): nothing is written while
     * the user is merely toggling chips or typing; editing this "détails" data isn't a frequent
     * operation, so it gets an explicit save/discard step rather than writing through on every tap
     * like the rest of the app does for more routine actions.
     *
     * RIC-149 : les photos ont rejoint ce même geste. Suppressions d'abord, ajouts ensuite : une
     * photo supprimée puis réajoutée dans la même édition (ce que la déduplication autorise
     * justement, voir addPhotos) doit finir présente, pas écartée en doublon par la ligne qu'on
     * s'apprête à effacer.
     *
     * [onFinished] est appelé quand tout est écrit, jamais avant, et c'est ce qui rend son sens au
     * bouton « Enregistrer » du dialogue de sortie : c'est lui qui porte la fermeture de l'écran.
     * Signalé en recette, ce chemin-là perdait une partie des photos ajoutées alors que la
     * disquette les enregistrait toutes. La cause tenait à l'enchaînement, sur le même clic, de
     * cette sauvegarde puis de closeTrack : celui-ci appelle discardPhotoEdits, dont la boucle de
     * suppression (un unlink par photo) rattrapait la boucle d'enregistrement, plus lente (un
     * déplacement plus un insert par photo), et effaçait les fichiers de transit qu'il restait à
     * enregistrer. La disquette ne quittant pas l'écran ne déclenchait rien de tout ça : toute
     * l'asymétrie était là. Voir JournalPhotoCommitRaceTest.
     *
     * Trois verrous plutôt qu'un, parce que perdre des photos est irréversible :
     * - la sortie attend [onFinished], donc la course n'a plus lieu d'être ;
     * - les chemins en cours d'écriture sont déclarés dans [transitPathsBeingCommitted], que
     *   [discardPhotoEdits], [onCleared] et le balayage de démarrage épargnent ;
     * - l'écriture est NonCancellable, donc la mort du ViewModel pendant l'enregistrement (retour
     *   vers un autre onglet) ne la coupe pas en deux.
     */
    fun saveDetails(tags: Set<String>, note: String, onFinished: () -> Unit = {}) {
        val entry = currentEntry() ?: return onFinished()
        // RIC-156 : le verrou est pris avant tout le reste, et le refus ne consomme RIEN : ni les
        // ajouts en transit, ni les suppressions en attente, et surtout pas [onFinished] : l'écran
        // ne doit pas se fermer sur une sauvegarde qui n'a pas eu lieu. L'utilisateur retrouve son
        // brouillon intact et peut réessayer une fois l'autre opération terminée.
        if (!ExclusiveOperations.tryStart(ExclusiveOperation.PHOTO_COMMIT)) {
            _photoError.value = exclusiveOperationRefusalMessage()
            return
        }
        val previousTags = _currentTags.value.toSet()
        val deletions = _pendingPhotoDeletions.value
        val pendingAdjustments = _pendingPhotoAdjustments.value
        val pendingCaptions = _pendingPhotoCaptions.value
        val pendingShownOnMap = _pendingPhotoShownOnMap.value
        val pendingPositions = _pendingPhotoPositions.value
        // RIC-143/144/170/171/166 : tout ce qui a été posé sur un ajout encore en transit part avec
        // son insert plutôt que par une mise à jour d'après coup : la ligne n'aura jamais existé
        // sans ça. containsKey et non `?:` pour la légende : une légende retirée vaut null, ce que
        // `?:` prendrait pour « rien à superposer ».
        val additions = _pendingPhotoAdds.value.map { add ->
            var updated = pendingAdjustments[add.displayId]?.let { add.copy(adjustments = it) } ?: add
            if (add.displayId in pendingCaptions) updated = updated.copy(caption = pendingCaptions[add.displayId])
            pendingShownOnMap[add.displayId]?.let { updated = updated.copy(shownOnMap = it) }
            pendingPositions[add.displayId]?.let {
                updated = updated.copy(positionPointIndex = it.pointIndex, positionApproximate = it.approximate)
            }
            updated
        }
        // Ceux qui restent visent des lignes déjà en base. Une photo marquée pour suppression est
        // écartée : ajuster puis supprimer dans la même édition ne doit pas écrire des colonnes sur
        // une ligne qui s'apprête à disparaître.
        val savedAdjustments = pendingAdjustments
            .filterKeys { id -> id > 0 && id !in deletions }
        val savedCaptions = pendingCaptions.filterKeys { id -> id > 0 && id !in deletions }
        val savedShownOnMap = pendingShownOnMap.filterKeys { id -> id > 0 && id !in deletions }
        val savedPositions = pendingPositions.filterKeys { id -> id > 0 && id !in deletions }
            .mapValues { (_, pending) -> PhotoPositionUpdate(pending.pointIndex, pending.approximate) }
        val photoWork = deletions.size + additions.size + savedAdjustments.size +
            savedCaptions.size + savedShownOnMap.size + savedPositions.size
        val inFlightPaths = additions.map { it.transitPath }
        // Posés avant le launch, donc avant que quoi que ce soit d'autre ne puisse s'exécuter : la
        // protection ne doit pas dépendre du moment où la coroutine sera ordonnancée, c'est
        // exactement ce qui manquait.
        transitPathsBeingCommitted += inFlightPaths
        if (photoWork > 0) {
            _photoOperationProgress.value =
                PhotoOperationProgress(PhotoOperationPhase.COMMIT, done = 0, total = photoWork)
        }
        viewModelScope.launch {
            // RIC-156 : le verrou est levé dans un finally couvrant tout le corps : l'écriture est
            // NonCancellable, mais la coroutine qui la suit ne l'est pas, et un verrou resté posé
            // paralyserait sauvegarde et restauration jusqu'au prochain lancement de l'app.
            try {
                // RIC-23 (lot D2) : posé par le bloc ci-dessous quand l'écriture des étiquettes ou de
                // la note échoue (jamais les photos, qui gardent leur traitement).
                var detailsError: Throwable? = null
                val photoFailures = withContext(NonCancellable + Dispatchers.IO) {
                    detailsError = runWriting(TAG, "Échec de l'enregistrement des étiquettes et de la note") { // i18n-ok : message de journal, jamais affiché
                        (tags - previousTags).forEach { repository.addTag(entry.id, it) }
                        (previousTags - tags).forEach { repository.removeTag(entry.id, it) }
                        repository.updateNote(entry.id, note)
                    }.exceptionOrNull()
                    // Rien d'autre n'est écrit : les photos attendent le prochain essai.
                    if (detailsError != null) return@withContext 0
                    var failures = 0
                    if (photoWork > 0) {
                        var done = 0
                        val advance = {
                            done++
                            _photoOperationProgress.value =
                                PhotoOperationProgress(PhotoOperationPhase.COMMIT, done, photoWork)
                        }
                        runCatching {
                            repository.deletePhotos(deletions, onProgress = advance)
                            repository.updatePhotoAdjustments(savedAdjustments, onProgress = advance)
                            repository.updatePhotoCaptions(savedCaptions, onProgress = advance)
                            repository.updatePhotoShownOnMap(savedShownOnMap, onProgress = advance)
                            repository.updatePhotoPositions(savedPositions, onProgress = advance)
                            failures = repository.commitPendingPhotos(entry.id, additions, onProgress = advance)
                            _currentPhotos.value = repository.listPhotos(entry.id)
                        }.onFailure {
                            Log.e("JournalViewModel", "Échec de l'enregistrement des photos", it)
                            failures = additions.size
                        }
                    }
                    failures
                }
                transitPathsBeingCommitted -= inFlightPaths.toSet()
                _photoOperationProgress.value = null
                // Lot D2 : l'état d'avant le geste est conservé (brouillon intact, écran d'édition
                // ouvert, [onFinished] non appelé), le message commun s'affiche : réessayer est possible
                // (ajout d'étiquette ignoré s'il existe déjà, suppression et note idempotentes).
                detailsError?.let {
                    _writeFailure.value = WriteFailure.of(it)
                    return@launch
                }
                // Vidées après l'écriture, jamais avant : les vignettes en transit tiennent
                // l'affichage jusqu'à ce que la liste relue prenne le relais, sinon elles
                // disparaîtraient le temps d'un aller-retour disque. Le doublon que ce recouvrement
                // pourrait produire est écarté par empreinte dans currentPhotos.
                _pendingPhotoDeletions.value = emptySet()
                _pendingPhotoAdds.value = emptyList()
                // Vidés au même moment et pour la même raison : les lignes relues portent désormais
                // les colonnes, la superposition ferait double emploi.
                _pendingPhotoAdjustments.value = emptyMap()
                _pendingPhotoCaptions.value = emptyMap()
                _pendingPhotoShownOnMap.value = emptyMap()
                _pendingPhotoPositions.value = emptyMap()
                // RIC-166 : quitter l'édition en mode placement le termine proprement, disquette
                // comprise : la position posée par le glissement vient d'être écrite ci-dessus.
                _photoPlacementTarget.value = null
                photoPlacementEntrySnapshot = null
                if (photoFailures > 0) {
                    // RIC-191 (lot 4 i18n) : vrai <plurals> et non plus un if sur le compte, la
                    // règle d'accord n'étant pas la même d'une langue à l'autre.
                    _photoError.value = getApplication<Application>().resources.getQuantityString(
                        R.plurals.journal_error_photo_save_failed,
                        photoFailures,
                        photoFailures,
                    )
                }
                _currentTags.value = tags.toList()
                _tagsByTrackId.value = _tagsByTrackId.value + (entry.id to tags.toList())
                refreshCurrentEntry(entry.id, note = note)
                onFinished()
            } finally {
                ExclusiveOperations.finish(ExclusiveOperation.PHOTO_COMMIT)
            }
        }
    }

    /**
     * RIC-156 : ce que l'utilisateur lit quand un geste est refusé parce qu'une autre opération
     * longue tourne. Voir ExclusiveOperations pour ce que ce verrou protège.
     *
     * RIC-191 (lot 4 i18n) : la phrase et le libellé de l'opération viennent des ressources ; la
     * composition est commune aux cinq points d'appel de l'app.
     */
    private fun exclusiveOperationRefusalMessage(): String =
        exclusiveOperationRefusalMessage(getApplication())

    /**
     * RIC-191 (lot 4 i18n) : raccourci de résolution des textes de ce ViewModel.
     *
     * Il reste un AndroidViewModel qui expose des `String` à son écran, plutôt que d'exposer des
     * couples (ressource, arguments) que JournalScreen aurait à résoudre : les messages d'erreur
     * d'ici traversent trois états d'IHM différents (uiState.Error, _photoError, _importError) et
     * le changement aurait touché tout l'écran, hors périmètre de ce lot.
     *
     * Limite connue et acceptée : un message déjà émis reste dans la langue qu'avait l'appareil au
     * moment de son émission, jusqu'à ce qu'il soit refermé.
     */
    private fun string(@StringRes id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private fun currentEntry(): LoggedTrackEntity? = when (val state = _uiState.value) {
        is JournalUiState.Detail -> state.entry
        else -> null
    }

    /**
     * RIC-149 : un ajout en attente, vu comme une photo ordinaire.
     *
     * C'est ce qui permet au bandeau, à la galerie, à la visionneuse, aux marqueurs de la carte et à
     * la bulle du curseur de le montrer sans rien savoir du transit : le chemin porte son propre
     * marqueur et LoggedTrackPhotoStore.resolve sait où aller le chercher.
     *
     * addedAtMillis vaut l'instant de la copie en transit ([PendingPhotoAdd.stagedAtMillis]) : cette
     * valeur ne sert qu'au tri, et un instant figé une fois pour toutes est ce qui donne au bandeau
     * un ordre qui ne bouge pas d'une recomposition à l'autre. Le vrai addedAtMillis sera posé à
     * l'insert, plus tard mais dans le même ordre.
     */
    private fun PendingPhotoAdd.toDisplayEntity(): LoggedTrackPhotoEntity = LoggedTrackPhotoEntity(
        id = displayId,
        trackId = currentEntry()?.id.orEmpty(),
        filePath = transitPath,
        addedAtMillis = stagedAtMillis,
        takenAtMillis = takenAtMillis,
        latitude = latitude,
        longitude = longitude,
        positionPointIndex = positionPointIndex,
        positionApproximate = positionApproximate,
        takenAtZoneCertain = takenAtZoneCertain,
        contentHash = contentHash,
        // RIC-170/171 : une photo encore en transit affiche sa légende et son état « sur la carte »
        // exactement comme une photo enregistrée, même raisonnement que les ajustements plus haut
        // (withAdjustments, appelé côté currentPhotos).
        caption = caption,
        shownOnMap = shownOnMap,
        sourceDisplayName = source.displayName,
        sourceRelativePath = source.relativePath,
        sourceDateTakenMillis = source.dateTakenMillis,
    )

    private fun refreshCurrentEntry(id: String, note: String) {
        _tracks.value = _tracks.value.map { if (it.id == id) it.copy(note = note) else it }
        val state = _uiState.value as? JournalUiState.Detail
        if (state != null && state.entry.id == id) {
            _uiState.value = JournalUiState.Detail(state.entry.copy(note = note), state.track, state.daySegments, days = state.days, bivouacStopIndices = state.bivouacStopIndices)
        }
    }

    fun requestDelete() {
        _deleteTarget.value = currentEntry()
    }

    fun dismissDeleteConfirmation() {
        _deleteTarget.value = null
    }

    fun confirmDelete() {
        val target = _deleteTarget.value ?: return
        // La trace part avec ses photos (CASCADE + fichiers, voir LoggedTrackRepository.delete) :
        // ce qui était en attente d'enregistrement sur elle n'a plus de destination.
        discardPhotoEdits()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repository.delete(target.id) }
            _deleteTarget.value = null
            _uiState.value = JournalUiState.Overview
            refresh()
        }
    }

    /**
     * RIC-43/149 : sélection faite dans le sélecteur interne, une ou plusieurs photos à la fois.
     * Rien n'entre en base ici : les photos rejoignent la zone de transit et s'affichent dans le
     * bandeau comme les autres, en attente de la disquette.
     *
     * Le bilan de fin de lot n'est affiché que s'il a quelque chose à dire (un doublon écarté, un
     * échec) : quand tout est entré, les vignettes qui apparaissent le disent déjà, et un dialogue
     * à acquitter après chaque ajout serait une friction pour rien. C'est la différence avec le
     * bilan d'import de sorties séparées, qui est toujours montré parce que son résultat n'est
     * visible nulle part ailleurs.
     *
     * Son moment ne bouge pas : il reste celui de la sélection, seul instant où l'on sait qu'une
     * photo était un doublon ou illisible ; mais son libellé, si : « ajoutées » sous-entendrait
     * enregistrées. Voir formatPhotoAddReport côté écran.
     *
     * C'est la phase longue du cycle photo : par image, une lecture complète des octets pour
     * l'empreinte, une lecture EXIF, une corrélation avec la trace, puis une copie complète en
     * transit. Elle n'avait qu'un indicateur circulaire en marge du bandeau, que la recette a
     * jugé insuffisant : rien ne disait où en était le lot, et la croix de l'écran restait
     * cliquable pendant tout ce temps. Elle passe donc sous le même dialogue bloquant que
     * l'enregistrement, voir [PhotoOperationProgress].
     */
    fun addPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val entry = currentEntry() ?: return
        // RIC-156 : même exclusion mutuelle que l'enregistrement : un import recopie des fichiers
        // dans photos/, répertoire qu'une restauration remplace en bloc et qu'une sauvegarde est en
        // train de parcourir.
        if (!ExclusiveOperations.tryStart(ExclusiveOperation.PHOTO_IMPORT)) {
            _photoError.value = exclusiveOperationRefusalMessage()
            return
        }
        // Posé avant le launch, exactement comme dans saveDetails : le dialogue doit être à
        // l'écran du fait même du clic, sans dépendre du moment où la coroutine sera
        // ordonnancée. C'est aussi ce qui ferme la fenêtre pendant laquelle la croix serait
        // encore atteignable.
        _photoOperationProgress.value =
            PhotoOperationProgress(PhotoOperationPhase.IMPORT, done = 0, total = uris.size)
        viewModelScope.launch {
            try {
                val batch = runCatching {
                    withContext(Dispatchers.IO) {
                        repository.stagePhotosFromPicker(
                            trackId = entry.id,
                            resolver = contentResolver,
                            uris = uris,
                            // RIC-157 : résolu au moment du lot, pas capturé au chargement de
                            // l'écran : l'utilisateur peut être passé par les Réglages entre les
                            // deux, et c'est le geste d'ajout qui doit refléter son choix.
                            storageMode = resolvePhotoStorageMode(),
                            // Le contrôle d'empreinte couvre le persisté ET le transit : deux
                            // passages successifs dans le sélecteur sur la même photo, sans
                            // sauvegarde entre les deux, doivent se comporter comme deux passages
                            // séparés par une sauvegarde.
                            alreadyStagedHashes = _pendingPhotoAdds.value.mapTo(mutableSetOf()) { it.contentHash },
                            // À l'inverse, une photo marquée pour suppression ne sera plus là après
                            // la sauvegarde : la refuser en doublon enfermerait l'utilisateur dans
                            // un état où il ne peut ni la garder ni la reprendre.
                            ignoredHashes = hashesOfPendingDeletions(),
                            // Photo par photo, doublons et échecs compris : le compteur suit le
                            // lot tel qu'il est traité, pas seulement ce qui en ressort.
                            onProgress = { done ->
                                _photoOperationProgress.value = PhotoOperationProgress(
                                    PhotoOperationPhase.IMPORT,
                                    done = done,
                                    total = uris.size,
                                )
                            },
                        )
                    }
                }.onSuccess { batch ->
                    _pendingPhotoAdds.value = _pendingPhotoAdds.value + batch.staged
                }.onFailure {
                    Log.e("JournalViewModel", "Échec de l'ajout de photos", it)
                    _photoError.value = string(R.string.journal_error_photo_add_failed)
                }.getOrNull()
                val report = batch?.report
                if (report != null && (report.duplicatesSkipped > 0 || report.failed > 0)) {
                    _photoAddReport.value = report
                }
            } finally {
                // Le bilan de lot est posé avant : il s'ouvre donc en remplacement du dialogue
                // bloquant, jamais derrière lui.
                _photoOperationProgress.value = null
                ExclusiveOperations.finish(ExclusiveOperation.PHOTO_IMPORT)
            }
        }
    }

    /**
     * RIC-157 : le mode de stockage à appliquer à ce lot d'import, et le seul endroit où un défaut
     * implicite est verrouillé.
     *
     * Les deux règles sont pures et testées ailleurs (PhotoStoragePolicy.resolve et
     * shouldPersistAsDecision) : il ne reste ici que leur branchement sur les préférences et sur la
     * base. Le COUNT n'est fait que faute de décision : le reste du temps, un lot d'import ne
     * touche pas la table des photos avant d'y écrire.
     */
    private suspend fun resolvePhotoStorageMode(): PhotoStorageMode {
        val decision = settingsPreferences.photoStorageModeDecision.first()
        if (decision != null) return decision
        val resolved = PhotoStoragePolicy.resolve(
            decision = null,
            hasExistingPhotos = repository.countAllPhotos() > 0,
        )
        if (PhotoStoragePolicy.shouldPersistAsDecision(decision, resolved)) {
            settingsPreferences.setPhotoStorageMode(resolved)
        }
        return resolved
    }

    private fun hashesOfPendingDeletions(): Set<String> {
        val deleted = _pendingPhotoDeletions.value
        return _currentPhotos.value.filter { it.id in deleted }.mapTo(mutableSetOf()) { it.contentHash }
    }

    /**
     * RIC-149 : l'abandon d'une édition, côté photos : les ajouts en transit sont effacés du disque,
     * les suppressions en attente sont simplement oubliées, donc les photos concernées reviennent.
     *
     * Appelé aussi bien quand l'utilisateur choisit « Ne pas enregistrer » qu'à la fermeture de
     * l'écran ou à l'ouverture d'une autre trace : il n'y a pas d'état d'édition photo qui survive à
     * la sortie du mode édition.
     */
    fun discardPhotoEdits() {
        // Les fichiers qu'un enregistrement est en train de déplacer sont épargnés : ils ne
        // sont plus à l'abandon, ils sont en route. C'est le filet qui manquait quand la sortie
        // d'écran suivait immédiatement la sauvegarde, voir saveDetails.
        val discarded = _pendingPhotoAdds.value.filterNot { it.transitPath in transitPathsBeingCommitted }
        _pendingPhotoAdds.value = emptyList()
        _pendingPhotoDeletions.value = emptySet()
        // RIC-143/144 : les ajustements en attente s'oublient comme les suppressions, sans rien à
        // effacer sur le disque : ils n'ont jamais touché un fichier. Les photos retrouvent le
        // cadrage qu'elles avaient, y compris celles qu'on venait de recadrer.
        _pendingPhotoAdjustments.value = emptyMap()
        // RIC-170/171/166 : même sort pour les trois brouillons du lot 2, et fermeture de la
        // saisie de légende / du mode placement s'ils étaient restés ouverts.
        _pendingPhotoCaptions.value = emptyMap()
        _pendingPhotoShownOnMap.value = emptyMap()
        _pendingPhotoPositions.value = emptyMap()
        _photoCaptionTarget.value = null
        _photoPlacementTarget.value = null
        photoPlacementEntrySnapshot = null
        if (discarded.isEmpty()) return
        viewModelScope.launch {
            withContext(NonCancellable + Dispatchers.IO) { repository.discardPendingPhotos(discarded) }
        }
    }

    /**
     * RIC-149 : le ViewModel est détruit (retour vers un autre onglet, mort du process) alors qu'une
     * édition tenait des transits. viewModelScope est déjà annulé à ce moment-là, donc la
     * suppression se fait ici même, en synchrone : c'est une poignée d'appels unlink, et le seul
     * moyen de ne pas dépendre d'une coroutine qui ne partira jamais. Ce que ce filet manque (mort
     * brutale du process) est rattrapé au prochain démarrage, voir purgePhotoTransit.
     */
    override fun onCleared() {
        // Même exception que discardPhotoEdits : un enregistrement lancé juste avant la destruction
        // survit à celle-ci (il est NonCancellable), ses fichiers ne sont donc pas des orphelins.
        val pending = _pendingPhotoAdds.value.filterNot { it.transitPath in transitPathsBeingCommitted }
        if (pending.isNotEmpty()) {
            runCatching { repository.discardPendingPhotos(pending) }
                .onFailure { Log.w("JournalViewModel", "Photos en transit non nettoyées", it) }
        }
        super.onCleared()
    }

    fun dismissPhotoError() {
        _photoError.value = null
    }

    fun dismissPhotoAddReport() {
        _photoAddReport.value = null
    }

    /**
     * RIC-157 : l'URI de l'original de [photo] dans la galerie, ou null s'il n'est pas retrouvé.
     *
     * Sert la montée en qualité de la visionneuse, et rien d'autre : la copie réduite s'affiche
     * instantanément, puis l'original la remplace quand (et seulement si) il est CONFIRMÉ par son
     * empreinte. Un échec est un non-évènement, d'où le null plutôt qu'une erreur exposée à
     * l'écran : la copie locale reste affichée, l'utilisateur n'a rien demandé et n'a rien à
     * apprendre.
     *
     * `suspend` et non un launch dans le viewModelScope : c'est l'appelant (la visionneuse) qui
     * porte le cycle de vie de cette résolution, pour qu'un swipe l'annule au lieu de la laisser
     * courir jusqu'au bout pour une photo qui n'est plus à l'écran.
     *
     * Passe par le repository et non directement par PhotoOriginalResolver : c'est lui qui
     * mémorise l'URI quand la recherche profonde a dû retrouver la photo ailleurs, ce qui rend la
     * consultation suivante immédiate.
     */
    suspend fun resolveOriginalUri(photo: LoggedTrackPhotoEntity): Uri? =
        (repository.resolvePhotoOriginal(photo) as? PhotoOriginalResolution.Found)?.uri

    /**
     * RIC-43 : ouvre le sélecteur interne : appelé seulement après vérification de la permission
     * galerie côté écran (voir PhotoLibraryPermission), jamais avant, et jamais du tout quand la
     * fonctionnalité photos est désactivée.
     */
    fun openPhotoPicker() {
        _photoPickerScope.value = PhotoPickerScope.TRACK_DATES
        queryPhotoCandidates()
    }

    /** Changement de périmètre depuis le sélecteur ouvert : même requête, autre portée. */
    fun setPhotoPickerScope(scope: PhotoPickerScope) {
        if (_photoPickerScope.value == scope) return
        _photoPickerScope.value = scope
        queryPhotoCandidates()
    }

    /**
     * Relance la requête sans changer de périmètre : ce dont le sélecteur a besoin au retour du
     * dialogue système de re-sélection (accès partiel Android 14+), où la liste de photos visibles
     * par l'app vient de changer sous ses pieds.
     */
    fun reloadPhotoPicker() {
        queryPhotoCandidates()
    }

    /**
     * La plage TRACK_DATES vient des horodatages réels de la trace ouverte (premier/dernier point),
     * pas de startedAt seul : plus précis sur une sortie multi-jours, et MediaStorePhotoQuery
     * ajoute déjà sa propre marge. Une trace sans horodatage rend une liste vide, résultat honnête
     * que le sélecteur sait présenter en proposant d'élargir à toute la galerie.
     */
    private fun queryPhotoCandidates() {
        val scope = _photoPickerScope.value
        val track = (_uiState.value as? JournalUiState.Detail)?.track ?: return
        val start = track.points.firstOrNull()?.time
        val end = track.points.lastOrNull()?.time
        if (scope == PhotoPickerScope.TRACK_DATES && (start == null || end == null)) {
            _photoPickerCandidates.value = emptyList()
            _photoPickerLoading.value = false
            return
        }
        // Avant le launch, pas dedans : c'est ce drapeau qui ouvre le dialogue (voir JournalScreen),
        // et l'ouvrir seulement une fois la coroutine ordonnancée, c'est ne rien montrer pendant
        // la requête MediaStore, soit exactement la seconde ou deux qu'il s'agit de couvrir. Le
        // CircularProgressIndicator du dialogue n'était jamais atteint pour cette raison.
        _photoPickerLoading.value = true
        photoPickerJob?.cancel()
        photoPickerJob = viewModelScope.launch {
            try {
                val candidates = withContext(Dispatchers.IO) {
                    when (scope) {
                        PhotoPickerScope.TRACK_DATES ->
                            MediaStorePhotoQuery.findInRange(contentResolver, start!!.toEpochMilli(), end!!.toEpochMilli())
                        PhotoPickerScope.WHOLE_GALLERY -> MediaStorePhotoQuery.findAll(contentResolver)
                    }
                }
                _photoPickerCandidates.value = candidates
            } catch (e: CancellationException) {
                // L'utilisateur a fermé le dialogue pendant la requête : rien à signaler, et
                // surtout pas de résultat à publier. Relancée telle quelle pour ne pas transformer
                // une annulation en succès aux yeux de la coroutine parente.
                throw e
            } catch (e: Exception) {
                // SecurityException réelle : la permission galerie peut avoir été retirée entre la
                // vérification faite par l'écran et cette requête (retrait manuel, ou révocation
                // automatique d'une app inutilisée).
                Log.e("JournalViewModel", "Échec de la recherche de photos", e)
                _photoPickerCandidates.value = null
                _photoError.value = string(R.string.journal_error_gallery_browse_failed)
            } finally {
                _photoPickerLoading.value = false
            }
        }
    }

    fun closePhotoPicker() {
        // La requête est annulée avec le dialogue : sans ça, une recherche encore en cours
        // republiait ses candidats à son terme et rouvrait le dialogue tout seul.
        photoPickerJob?.cancel()
        photoPickerJob = null
        _photoPickerCandidates.value = null
        _photoPickerLoading.value = false
    }

    fun confirmPhotoSelection(uris: List<Uri>) {
        // Fermeture complète et non simple mise à null des candidats : depuis que le périmètre est
        // changeable sans quitter le sélecteur, une requête peut être encore en cours au moment où
        // l'utilisateur valide (il valide ce qu'il avait déjà coché, la nouvelle liste n'étant pas
        // arrivée). Sans annulation, cette requête publiait ses résultats à son terme et rouvrait
        // le sélecteur par-dessus l'ajout qui venait d'être lancé.
        closePhotoPicker()
        addPhotos(uris)
    }

    fun requestDeletePhoto(photo: LoggedTrackPhotoEntity) {
        _photoDeleteTarget.value = photo
    }

    /**
     * RIC-143 / RIC-144 : ouvrir l'éditeur « Ajuster » sur une photo.
     *
     * Même mécanique que [requestDeletePhoto] : le ViewModel porte la cible, l'écran monte le
     * dialogue quand elle est non nulle. La photo passée est celle du bandeau, donc celle de
     * `currentPhotos` : elle porte déjà les ajustements en attente, et l'éditeur repart de là où on
     * s'était arrêté même sans avoir enregistré.
     */
    fun requestAdjustPhoto(photo: LoggedTrackPhotoEntity) {
        _photoAdjustTarget.value = photo
    }

    fun dismissPhotoAdjust() {
        _photoAdjustTarget.value = null
    }

    /**
     * RIC-143 / RIC-144 : « OK » dans l'éditeur. Rien n'entre en base ici : l'ajustement rejoint le
     * brouillon d'édition, exactement comme une note tapée ou une photo choisie, et attend la
     * disquette.
     *
     * Un ajustement identique à celui que la photo porte déjà est RETIRÉ de la carte plutôt
     * qu'inscrit : sans ça, ouvrir l'éditeur et valider sans rien toucher marquerait l'écran comme
     * modifié, et l'utilisateur se verrait proposer d'enregistrer un geste qu'il n'a pas fait.
     */
    fun applyPhotoAdjustments(photoId: Long, adjustments: PhotoAdjustments) {
        _photoAdjustTarget.value = null
        val current = _pendingPhotoAdjustments.value
        _pendingPhotoAdjustments.value = if (adjustments == storedAdjustments(photoId)) {
            current - photoId
        } else {
            current + (photoId to adjustments)
        }
    }

    // Ce que la photo porte hors brouillon : ses colonnes si elle est enregistrée, ce qui voyage
    // avec elle si elle est encore en transit.
    private fun storedAdjustments(photoId: Long): PhotoAdjustments =
        _currentPhotos.value.find { it.id == photoId }?.adjustments
            ?: _pendingPhotoAdds.value.find { it.displayId == photoId }?.adjustments
            ?: PhotoAdjustments.NONE

    /**
     * RIC-170 : ouvrir la saisie de légende sur une photo (bulle de la carte ou visionneuse en
     * édition). Même mécanique que [requestAdjustPhoto].
     */
    fun requestPhotoCaptionEdit(photo: LoggedTrackPhotoEntity) {
        _photoCaptionTarget.value = photo
    }

    fun dismissPhotoCaptionEdit() {
        _photoCaptionTarget.value = null
    }

    /**
     * RIC-170 : validation du champ de légende. Une chaîne blanche vaut absence de légende, comme
     * si le champ n'avait jamais été rempli : voir [storedCaption] pour le symétrique en lecture.
     * Même retrait-si-identique que [applyPhotoAdjustments], pour la même raison.
     */
    fun applyPhotoCaption(photoId: Long, caption: String) {
        _photoCaptionTarget.value = null
        val trimmed = caption.trim().ifBlank { null }
        val current = _pendingPhotoCaptions.value
        _pendingPhotoCaptions.value = if (trimmed == storedCaption(photoId)) {
            current - photoId
        } else {
            current + (photoId to trimmed)
        }
    }

    private fun storedCaption(photoId: Long): String? =
        _currentPhotos.value.find { it.id == photoId }?.caption
            ?: _pendingPhotoAdds.value.find { it.displayId == photoId }?.caption

    /**
     * RIC-171 : « Retirer de la carte » / « Replacer sur la carte », bascule de [photo.shownOnMap].
     * La position (positionPointIndex) n'est jamais touchée : replacer retrouve le même point.
     */
    fun togglePhotoShownOnMap(photo: LoggedTrackPhotoEntity) {
        val target = !photo.shownOnMap
        val current = _pendingPhotoShownOnMap.value
        _pendingPhotoShownOnMap.value = if (target == storedShownOnMap(photo.id)) {
            current - photo.id
        } else {
            current + (photo.id to target)
        }
    }

    private fun storedShownOnMap(photoId: Long): Boolean =
        _currentPhotos.value.find { it.id == photoId }?.shownOnMap
            ?: _pendingPhotoAdds.value.find { it.displayId == photoId }?.shownOnMap
            ?: true

    /**
     * RIC-166 : « Repositionner sur la trace ». N'ouvre que le mode placement côté carte : la
     * fermeture de la visionneuse est un geste d'écran (voir JournalScreen), ce ViewModel ne porte
     * que la cible.
     *
     * RIC-183 : mémorise au passage l'entrée de brouillon de la photo à cet instant précis
     * (présente ou absente), pour que [cancelPhotoPlacement] sache quoi restaurer.
     */
    fun requestPhotoPlacement(photo: LoggedTrackPhotoEntity) {
        photoPlacementEntrySnapshot = _pendingPhotoPositions.value[photo.id]
        _photoPlacementTarget.value = photo
    }

    /**
     * RIC-166 : chaque position instantanée du glissement, posée directement dans le brouillon.
     * Pas de distinction aperçu/validé (contrairement aux bivouacs de la Planification, dont le
     * marqueur est en lecture seule ici) : la spec est explicite, « pas de Valider/Annuler propre,
     * la disquette valide, quitter l'édition sans enregistrer annule ». Fonction pure testée :
     * [pagerIndexAfterRemoval] côté visionneuse suit le même principe (voir PhotoViewerDialog).
     */
    fun updatePhotoPlacementPosition(photoId: Long, pointIndex: Int) {
        setPendingPosition(photoId, PendingPosition(pointIndex, approximate = false))
    }

    /**
     * RIC-178 : « Replacer à la position GPS » / « Replacer selon l'heure de prise de vue », menu
     * Position de la visionneuse (option C décidée par Seb). Rejoue [PhotoPositionCorrelator] sur
     * les métadonnées d'origine de [photo] (latitude/longitude/takenAtMillis, jamais touchées par un
     * repositionnement manuel, voir LoggedTrackPhotoEntity) : rien à relire en base au-delà de ce
     * qui l'est déjà, la routine rend exactement le résultat qu'aurait donné l'import.
     *
     * Même brouillon que le glissement manuel (_pendingPhotoPositions) : Annuler restaure, la
     * disquette rend définitif. Ne fait rien si la routine ne trouve aucune position
     * (PhotoPositionCorrelator.Position.NONE) : l'entrée correspondante est alors absente du menu
     * (voir PhotoViewerDialog.autoPositionMenuEntry), cette fonction ne devrait donc jamais être
     * appelée dans ce cas ; le garde-fou est silencieux plutôt qu'une exception, comme le reste des
     * actions photo de ce ViewModel.
     */
    fun restorePhotoAutoPosition(photo: LoggedTrackPhotoEntity) {
        val track = (_uiState.value as? JournalUiState.Detail)?.track ?: return
        val position = PhotoPositionCorrelator.correlate(track.points, photo.latitude, photo.longitude, photo.takenAtMillis)
        val pointIndex = position.pointIndex ?: return
        setPendingPosition(photo.id, PendingPosition(pointIndex, position.approximate))
    }

    /**
     * RIC-166/178 : les deux sources d'un brouillon de position (glissement manuel, retour
     * automatique) convergent ici. Retire l'entrée en attente plutôt que d'écrire un no-op quand la
     * position ET son marquage approximatif/certain retombent EXACTEMENT sur ce que la photo porte
     * déjà hors brouillon : sans le marquage dans cette comparaison, reposer par horodatage une
     * photo déjà à ce point de trace (mais confirmée manuellement, donc certaine) aurait semblé
     * n'avoir rien à enregistrer alors que la pastille d'approximation, elle, doit apparaître.
     */
    private fun setPendingPosition(photoId: Long, position: PendingPosition) {
        val current = _pendingPhotoPositions.value
        val alreadyThere = position.pointIndex == storedPositionIndex(photoId) &&
            position.approximate == storedPositionApproximate(photoId)
        _pendingPhotoPositions.value = if (alreadyThere) current - photoId else current + (photoId to position)
    }

    private fun storedPositionIndex(photoId: Long): Int? =
        _currentPhotos.value.find { it.id == photoId }?.positionPointIndex
            ?: _pendingPhotoAdds.value.find { it.displayId == photoId }?.positionPointIndex

    private fun storedPositionApproximate(photoId: Long): Boolean =
        _currentPhotos.value.find { it.id == photoId }?.positionApproximate
            ?: _pendingPhotoAdds.value.find { it.displayId == photoId }?.positionApproximate
            ?: false

    /**
     * RIC-166 : sortie du mode placement, sans rien perdre : le brouillon de position déjà posé par
     * le glissement reste tel quel, seule la carte redevient normale. Appelée par le bouton
     * « Terminé » et par tout ce qui termine l'édition (voir discardPhotoEdits, saveDetails).
     */
    fun exitPhotoPlacement() {
        _photoPlacementTarget.value = null
        photoPlacementEntrySnapshot = null
    }

    /**
     * RIC-183 : « Annuler » du mode placement. Restaure le brouillon de position exactement comme
     * il était à l'entrée DE CE mode (voir requestPhotoPlacement) : remis à sa valeur d'alors s'il y
     * en avait une, retiré du brouillon sinon. Un déplacement déjà validé par un « Terminé »
     * précédent dans la même édition n'est pas concerné, seul le dernier geste l'est.
     */
    fun cancelPhotoPlacement() {
        val target = _photoPlacementTarget.value ?: return
        val snapshot = photoPlacementEntrySnapshot
        _pendingPhotoPositions.value = if (snapshot != null) {
            _pendingPhotoPositions.value + (target.id to snapshot)
        } else {
            _pendingPhotoPositions.value - target.id
        }
        exitPhotoPlacement()
    }

    fun dismissPhotoDeleteConfirmation() {
        _photoDeleteTarget.value = null
    }

    /**
     * RIC-149 : la suppression est enregistrée comme une intention, pas exécutée. La photo quitte
     * l'affichage tout de suite (c'est ce que l'utilisateur demande), mais sa ligne et son fichier
     * ne bougent qu'à la sauvegarde, et reviennent intacts si l'édition est abandonnée.
     *
     * Une photo encore en transit (ajoutée dans la même édition, jamais enregistrée) n'a rien à
     * marquer : elle est simplement retirée du lot en attente, et ses octets partent avec elle.
     */
    fun confirmDeletePhoto() {
        val target = _photoDeleteTarget.value ?: return
        _photoDeleteTarget.value = null
        // RIC-143/144 : une photo supprimée n'a plus d'ajustement en attente à porter, qu'elle
        // parte tout de suite (transit) ou à la sauvegarde (ligne existante).
        _pendingPhotoAdjustments.value = _pendingPhotoAdjustments.value - target.id
        // RIC-170/171/166 : même raisonnement pour les trois brouillons du lot 2, et pour le mode
        // placement s'il visait justement la photo qu'on supprime.
        _pendingPhotoCaptions.value = _pendingPhotoCaptions.value - target.id
        _pendingPhotoShownOnMap.value = _pendingPhotoShownOnMap.value - target.id
        _pendingPhotoPositions.value = _pendingPhotoPositions.value - target.id
        if (_photoPlacementTarget.value?.id == target.id) {
            _photoPlacementTarget.value = null
            photoPlacementEntrySnapshot = null
        }
        val pendingAdd = _pendingPhotoAdds.value.find { it.displayId == target.id }
        if (pendingAdd != null) {
            _pendingPhotoAdds.value = _pendingPhotoAdds.value - pendingAdd
            viewModelScope.launch {
                withContext(NonCancellable + Dispatchers.IO) {
                    repository.discardPendingPhotos(listOf(pendingAdd))
                }
            }
            return
        }
        _pendingPhotoDeletions.value = _pendingPhotoDeletions.value + target.id
    }

    /**
     * Point d'entrée unique de l'import depuis le sélecteur de fichiers. Un seul fichier passe
     * directement (il n'y a rien à trancher) ; plusieurs déclenchent le choix de RIC-65 écran 3,
     * avant toute lecture de fichier.
     */
    fun importTracks(uris: List<Uri>) {
        when {
            uris.isEmpty() -> return
            uris.size == 1 -> importAsSingleTrack(uris)
            else -> {
                pendingChoiceUris = uris
                _multiFileImportChoice.value = MultiFileImportChoice(uris.size)
            }
        }
    }

    /** « Un seul trek en plusieurs jours » : un fichier = un jour d'une même entrée du Journal. */
    fun chooseMultiDayImport() {
        val uris = consumeImportChoice() ?: return
        importAsSingleTrack(uris)
    }

    /**
     * « Sorties séparées » : N entrées indépendantes du Journal, traitées une par une.
     *
     * RIC-158 : verrou pris une seule fois pour tout le lot, et non fichier par fichier : laisser
     * une sauvegarde s'intercaler entre deux fichiers du même lot la ferait courir sur un import
     * à moitié écrit, incohérence que le registre existe justement pour fermer. Levé dans
     * [finishSeparateImports], une fois le dernier fichier traité.
     */
    fun chooseSeparateImports() {
        val uris = consumeImportChoice() ?: return
        if (!ExclusiveOperations.tryStart(ExclusiveOperation.JOURNAL_IMPORT)) {
            _importError.value = exclusiveOperationRefusalMessage()
            return
        }
        separateQueue = ArrayDeque(uris)
        separateTotal = uris.size
        separateImported = 0
        separateDuplicatesSkipped = 0
        separateFailed = 0
        separateProbableNames.clear()
        separateBivouacReviews.clear()
        processNextSeparateImport()
    }

    /** « Abandonner » : rien n'a encore été lu ni écrit, il n'y a donc rien à défaire. */
    fun cancelMultiFileImport() {
        consumeImportChoice()
    }

    private fun consumeImportChoice(): List<Uri>? {
        val uris = pendingChoiceUris.takeIf { it.isNotEmpty() }
        pendingChoiceUris = emptyList()
        _multiFileImportChoice.value = null
        return uris
    }

    /**
     * RIC-41 : plusieurs fichiers ici forment une seule sortie de plusieurs jours (un fichier =
     * un jour) : c'est [LoggedTrackRepository.prepareImport] qui ordonne les jours et agrège les
     * statistiques.
     *
     * Import tout-ou-rien : un fichier illisible fait échouer le lot entier plutôt que de laisser
     * une sortie multi-jours amputée d'un jour, plus trompeuse qu'une absence d'import. C'est
     * exactement l'inverse du mode « sorties séparées » ci-dessous, où l'indépendance des
     * fichiers est justement ce qui a été demandé.
     *
     * RIC-158 : entre au registre d'exclusion : [LoggedTrackRepository.commitImport] écrit dans
     * gpx/, exactement ce qu'une sauvegarde zippe et qu'une restauration remplace en bloc. Verrou
     * pris avant le launch, comme les opérations photo (voir addPhotos), et levé dans un finally
     * couvrant tout le corps. Sur un doublon probable, le verrou est relâché en attendant la
     * décision de l'utilisateur (voir confirmImportAnyway) plutôt que tenu indéfiniment sur une
     * question qui peut rester sans réponse arbitrairement longtemps.
     */
    private fun importAsSingleTrack(uris: List<Uri>) {
        if (!ExclusiveOperations.tryStart(ExclusiveOperation.JOURNAL_IMPORT)) {
            _importError.value = exclusiveOperationRefusalMessage()
            return
        }
        _importProgress.value = ImportProgress.Reading(done = 0, total = uris.size)
        viewModelScope.launch {
            try {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val prepared = repository.prepareImport(contentResolver, uris, activeCalibration.value)
                        prepared to repository.findDuplicate(prepared)
                    }
                }.onSuccess { (prepared, duplicate) ->
                    when (duplicate) {
                        is DuplicateMatch.Exact ->
                            _importError.value = string(
                                R.string.journal_error_duplicate_track_name,
                                duplicate.existing.name,
                            )
                        is DuplicateMatch.Probable, is DuplicateMatch.SharedDay -> {
                            pendingImport = prepared
                            _duplicateWarning.value = duplicate
                        }
                        // RIC-227 : s'il y a des bivouacs dans les fichiers, les questions d'abord ;
                        // le verrou est relâché pendant l'attente (finally ci-dessous), comme pour
                        // l'avertissement de doublon, et repris à la dernière réponse.
                        null -> if (importBivouacQuestions(prepared).isEmpty()) {
                            commitReportingFailure(prepared, reviewed = true)
                        } else {
                            startImportBivouacQuestions(prepared)
                        }
                    }
                }.onFailure {
                    Log.e("JournalViewModel", "Échec de l'import GPX (Journal)", it)
                    _importError.value = string(R.string.journal_error_track_unreadable)
                }
                // Après le commit et sa calibration, donc après l'opération entière : ce qui suit
                // (avertissement de doublon, erreur, vue détail) est de nouveau manipulable.
                _importProgress.value = null
            } finally {
                ExclusiveOperations.finish(ExclusiveOperation.JOURNAL_IMPORT)
            }
        }
    }

    // Un fichier à la fois, mais sans jamais rendre la main : rien dans ce mode n'interrompt le lot
    // pour poser une question (les bivouacs sont demandés après le rapport, RIC-227). Le suivant
    // n'est lu qu'une fois le précédent écrit, pour ne pas
    // paralléliser des écritures en base sur un lot de plusieurs dizaines de fichiers.
    private fun processNextSeparateImport() {
        val queue = separateQueue ?: return
        val uri = queue.removeFirstOrNull() ?: return finishSeparateImports()
        _importProgress.value = ImportProgress.Reading(done = separateTotal - queue.size - 1, total = separateTotal)
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val prepared = repository.prepareImport(contentResolver, listOf(uri), activeCalibration.value)
                    prepared to repository.findDuplicate(prepared)
                }
            }.onSuccess { (prepared, duplicate) ->
                when (duplicate) {
                    // Écarté sans dialogue, contrairement à l'import d'une sortie seule : c'est le
                    // bilan de fin de lot qui le rapporte, sans interrompre les fichiers suivants.
                    is DuplicateMatch.Exact -> {
                        separateDuplicatesSkipped++
                        processNextSeparateImport()
                    }
                    // Importé quand même, et signalé dans le bilan de fin plutôt que par une
                    // question bloquante : sur un import de masse, une erreur visible et
                    // réversible (un doublon apparaît dans la liste, se supprime en deux taps)
                    // vaut mieux qu'un oubli silencieux, et se faire arrêter plusieurs fois au
                    // milieu de 66 fichiers est exactement la friction que ce mode doit éviter.
                    // La politique devient au passage cohérente entre les deux niveaux de
                    // détection : doublon certain écarté en silence, doublon probable importé
                    // puis signalé.
                    is DuplicateMatch.Probable, is DuplicateMatch.SharedDay -> {
                        if (commitSeparate(prepared)) {
                            separateImported++
                            separateProbableNames += prepared.entity.name
                        } else {
                            separateFailed++
                        }
                        processNextSeparateImport()
                    }
                    // RIC-227 : aucune question pendant le lot (voir plus haut) ; voir commitSeparate.
                    null -> {
                        if (commitSeparate(prepared)) separateImported++ else separateFailed++
                        processNextSeparateImport()
                    }
                }
            }.onFailure {
                Log.e("JournalViewModel", "Échec de l'import GPX (Journal, sorties séparées)", it)
                separateFailed++
                processNextSeparateImport()
            }
        }
    }

    /**
     * RIC-227 : enregistrement d'un fichier du lot « sorties séparées ». Sans bivouac, la rando est
     * marquée examinée ; avec, elle reste à la version 0 et ses questions sont gardées pour après
     * le rapport (dismissSeparateImportReport). Si l'app est tuée avant, le crible du lancement
     * suivant la proposera.
     *
     * Rend faux si l'enregistrement a échoué (disque plein...) : l'appelant compte alors le fichier
     * en échec dans le rapport, comme un fichier illisible, et le lot continue avec le suivant, au
     * lieu d'un échec qui remonterait non rattrapé dans viewModelScope. L'annulation se propage.
     */
    private suspend fun commitSeparate(prepared: PreparedImport): Boolean {
        val questions = importBivouacQuestions(prepared)
        try {
            commit(prepared, openAfterCommit = false, refreshCalibration = false, reviewed = questions.isEmpty())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("JournalViewModel", "Échec de l'enregistrement d'un import GPX (Journal, sorties séparées)", e)
            return false
        }
        if (questions.isNotEmpty()) {
            separateBivouacReviews += BivouacReviewBatch.Track(prepared.entity.id, prepared.entity.name, questions)
        }
        return true
    }

    private fun finishSeparateImports() {
        separateQueue = null
        val imported = separateImported
        val report = SeparateImportReport(
            imported = imported,
            duplicatesSkipped = separateDuplicatesSkipped,
            failed = separateFailed,
            probableDuplicateNames = separateProbableNames.toList(),
        )
        // Une seule fois pour tout le lot, et pas après chaque fichier : recalculer la calibration
        // Auto reparse le GPX de tout le Journal, donc la faire N fois d'affilée coûte N passes
        // complètes pour un résultat que seule la dernière détermine.
        //
        // Le bilan n'est posé qu'après : sur une banque un peu fournie cette passe se compte en
        // secondes, et afficher « Import terminé » par-dessus un traitement encore en cours
        // reviendrait à rendre l'écran manipulable au pire moment.
        viewModelScope.launch {
            try {
                if (imported > 0) {
                    _importProgress.value = ImportProgress.Calibrating
                    withContext(Dispatchers.IO) { refreshAutoCalibration() }
                }
            } finally {
                // RIC-158 : le verrou pris par chooseSeparateImports() couvre tout le lot, il se
                // lève donc ici, une fois le dernier fichier traité, jamais plus tôt.
                _importProgress.value = null
                ExclusiveOperations.finish(ExclusiveOperation.JOURNAL_IMPORT)
            }
            _separateImportReport.value = report
        }
    }

    /**
     * RIC-227 (décision de Seb du 15/10) : une fois le rapport fermé, les questions « Bivouac
     * détecté dans « nom » » des randos du lot restées à la version 0, dans l'ordre d'import.
     */
    fun dismissSeparateImportReport() {
        _separateImportReport.value = null
        val batch = BivouacReviewBatch(separateBivouacReviews.toList())
        separateBivouacReviews.clear()
        if (batch.total == 0 || bivouacSession != null) return
        val session = BivouacSession.SeparateImports(batch)
        bivouacSession = session
        publishBivouacQuestion(session)
    }

    /**
     * RIC-227 : réponse à une question d'après le rapport d'import en sorties séparées. Dès la
     * dernière question d'une rando, ses découpages et sa version du crible sont écrits
     * ([LoggedTrackRepository.applyBivouacReviewByDayPosition]), même patron que le crible du
     * premier lancement : un échec est journalisé et laisse la rando à la version 0 (le crible du
     * lancement suivant la reproposera), sans bloquer les questions des randos suivantes.
     *
     * RIC-229 : les réponses « Pause » sont écrites aussi (chiffres de la rando recalculés), puis la
     * calibration Auto est recalculée, comme après un import : elle a été calculée avant le rapport,
     * donc avant ces réponses.
     */
    private fun answerSeparateImportsQuestion(session: BivouacSession.SeparateImports, answer: BivouacReview.Answer) {
        session.answers += answer
        session.batch.completedBy(session.answers)?.let { completed ->
            viewModelScope.launch {
                try {
                    val changed = withContext(Dispatchers.IO) {
                        repository.applyBivouacReviewByDayPosition(
                            completed.track.key,
                            completed.outcome.splits,
                            completed.outcome.reviewVersion,
                            completed.outcome.pauses,
                        ).also { changed -> if (changed) refreshAutoCalibration() }
                    }
                    if (changed) refresh()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("JournalViewModel", "Découpage aux bivouacs de la rando ${completed.track.key} en échec", e)
                }
            }
        }
        if (session.answers.size < session.questions.size) {
            publishBivouacQuestion(session)
        } else {
            bivouacSession = null
            _bivouacQuestion.value = null
        }
    }

    /**
     * L'avertissement de doublon probable ne concerne plus que l'import d'une sortie seule : une
     * question pour un fichier ne coûte rien, et l'utilisateur a le contexte pour y répondre. Un
     * lot de sorties séparées, lui, ne pose jamais la question (cf. processNextSeparateImport).
     *
     * RIC-158 : ré-acquiert le verrou relâché par importAsSingleTrack() en attendant cette
     * décision : le commit qui suit écrit dans gpx/ comme n'importe quel autre import. En cas de
     * refus (une autre opération a démarré pendant l'attente), rien n'est consommé : l'avertissement
     * de doublon reste affiché tel quel, l'utilisateur peut retenter une fois l'autre opération
     * terminée plutôt que de perdre le fichier qu'il venait de choisir d'importer quand même.
     */
    fun confirmImportAnyway() {
        val prepared = pendingImport ?: return
        // RIC-227 : la décision sur le doublon est prise, viennent ensuite les bivouacs, avant tout
        // enregistrement ; le verrou sera pris à la dernière réponse.
        if (importBivouacQuestions(prepared).isNotEmpty()) {
            pendingImport = null
            _duplicateWarning.value = null
            startImportBivouacQuestions(prepared)
            return
        }
        if (!ExclusiveOperations.tryStart(ExclusiveOperation.JOURNAL_IMPORT)) {
            _importError.value = exclusiveOperationRefusalMessage()
            return
        }
        pendingImport = null
        _duplicateWarning.value = null
        viewModelScope.launch {
            try {
                commitReportingFailure(prepared, reviewed = true)
            } finally {
                _importProgress.value = null
                ExclusiveOperations.finish(ExclusiveOperation.JOURNAL_IMPORT)
            }
        }
    }

    /** RIC-227 : les questions « Arrêt prolongé détecté » d'un import, tous fichiers du lot confondus. */
    private fun importBivouacQuestions(prepared: PreparedImport): List<BivouacReview.Question> =
        BivouacReview.questions(prepared.days.map { it.bivouacs })

    private fun startImportBivouacQuestions(prepared: PreparedImport) {
        val session = BivouacSession.Import(prepared, importBivouacQuestions(prepared))
        bivouacSession = session
        publishBivouacQuestion(session)
    }

    private fun publishBivouacQuestion(session: BivouacSession) {
        _bivouacQuestion.value = session.questionAt(session.answers.size)
    }

    /**
     * RIC-227, RIC-229 : réponse à la question « Arrêt prolongé détecté » affichée. [BivouacReview.Answer.PAUSE]
     * aussi quand l'utilisateur quitte le dialogue autrement (retour, appui hors du dialogue). Les
     * réponses sont mémorisées ; la dernière déclenche l'écriture : l'enregistrement de l'import,
     * ou le découpage de la rando ouverte pour l'action de menu.
     */
    fun answerBivouacQuestion(answer: BivouacReview.Answer) {
        val session = bivouacSession ?: return
        if (session is BivouacSession.SeparateImports) {
            answerSeparateImportsQuestion(session, answer)
            return
        }
        if (session.answers.size + 1 < session.questions.size) {
            session.answers += answer
            publishBivouacQuestion(session)
            return
        }
        val answers = session.answers + answer
        when (session) {
            is BivouacSession.Import -> finishImportBivouacQuestions(session, answers)
            is BivouacSession.Menu -> finishMenuBivouacQuestions(session, answers)
            // Traitée plus haut, question par question.
            is BivouacSession.SeparateImports -> Unit
        }
    }

    /**
     * RIC-227 : toutes les questions de l'import sont répondues : enregistrement, puis découpages,
     * tout-ou-rien. Reprend le verrou relâché pendant l'attente, comme [confirmImportAnyway] ; en
     * cas de refus, rien n'est consommé (la dernière question reste affichée, sa réponse n'est pas
     * mémorisée) et l'utilisateur peut répondre de nouveau une fois l'autre opération terminée.
     */
    private fun finishImportBivouacQuestions(session: BivouacSession.Import, answers: List<BivouacReview.Answer>) {
        if (!ExclusiveOperations.tryStart(ExclusiveOperation.JOURNAL_IMPORT)) {
            _importError.value = exclusiveOperationRefusalMessage()
            return
        }
        bivouacSession = null
        _bivouacQuestion.value = null
        val outcome = BivouacReview.outcome(session.questions, answers)
        _importProgress.value = ImportProgress.Reading(done = 0, total = session.prepared.days.size)
        viewModelScope.launch {
            try {
                commitReportingFailure(
                    session.prepared,
                    reviewed = true,
                    splitsByDayPosition = outcome.splits,
                    pausesByDayPosition = outcome.pauses,
                )
            } finally {
                _importProgress.value = null
                ExclusiveOperations.finish(ExclusiveOperation.JOURNAL_IMPORT)
            }
        }
    }

    /**
     * RIC-227 (conception RIC-222 §3.2) : action de menu « Détecter les bivouacs » de la vue détail.
     * Détection sur les jours de la rando ouverte, sur les points déjà chargés par la vue détail
     * ([JournalUiState.Detail.daySegments], plages appliquées), hors du fil principal. Rien à
     * demander : un message ([bivouacDetectMessage]) ; sinon les questions, comme à l'import.
     * Proposé même quand la rando a déjà été passée au crible : c'est le moyen d'y revenir.
     */
    fun detectBivouacsOnCurrentTrack() {
        val state = _uiState.value as? JournalUiState.Detail ?: return
        if (bivouacSession != null || bivouacDetectionRunning) return
        if (state.days.size != state.daySegments.size) {
            Log.w("JournalViewModel", "Détection des bivouacs : ${state.days.size} jour(s) pour ${state.daySegments.size} segment(s)")
            return
        }
        bivouacDetectionRunning = true
        viewModelScope.launch {
            try {
                // RIC-229 : toutes les nuits, refusées comprises, marquées comme telles.
                val result = withContext(Dispatchers.Default) {
                    BivouacReview.menuResult(
                        state.daySegments.map { it.points },
                        refusedStopsByDay = state.days.map { it.refusedStops() },
                    )
                }
                when (result) {
                    BivouacReview.MenuResult.NoneDetected -> _bivouacDetectMessage.value = string(R.string.bivouac_detect_none)
                    BivouacReview.MenuResult.AllAlreadySplit -> _bivouacDetectMessage.value = string(R.string.bivouac_detect_all_split)
                    is BivouacReview.MenuResult.Ask -> {
                        val session = BivouacSession.Menu(state.entry, state.days.map { it.id }, result.questions)
                        bivouacSession = session
                        publishBivouacQuestion(session)
                    }
                }
            } finally {
                bivouacDetectionRunning = false
            }
        }
    }

    fun dismissBivouacDetectMessage() {
        _bivouacDetectMessage.value = null
    }

    /**
     * RIC-227 : toutes les questions de l'action de menu sont répondues. Sans découpage, la rando
     * est seulement marquée examinée. Avec, elle est découpée puis la vue détail se recharge comme
     * à une ouverture (les jours, la frise et l'Analyse changent) ; une édition photo non
     * enregistrée est alors abandonnée, comme à l'ouverture d'une autre rando.
     *
     * RIC-229 : les réponses « Pause » sont écrites aussi. Une nuit qui n'était pas refusée et le
     * devient change les chiffres de la rando : rechargement comme pour un découpage, et la
     * calibration Auto est recalculée, comme après un import. Une nuit refusée qui reçoit
     * « Bivouac » est découpée (son refus disparaît avec elle).
     */
    private fun finishMenuBivouacQuestions(session: BivouacSession.Menu, answers: List<BivouacReview.Answer>) {
        bivouacSession = null
        _bivouacQuestion.value = null
        val outcome = BivouacReview.outcome(session.questions, answers)
        val splitsByDayId = outcome.splits.mapKeys { (position, _) -> session.dayIds[position] }
        val pausesByDayId = outcome.pauses.mapKeys { (position, _) -> session.dayIds[position] }
        val reload = splitsByDayId.isNotEmpty() || BivouacReview.addsRefusals(session.questions, answers)
        if (reload) _uiState.value = JournalUiState.Loading
        viewModelScope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    val changed = repository.applyBivouacReview(session.entry.id, splitsByDayId, outcome.reviewVersion, pausesByDayId)
                    if (changed) refreshAutoCalibration()
                    repository.get(session.entry.id)
                }
                if (reload) {
                    refresh()
                    if (updated != null) {
                        openTrackInternal(updated, dayIndex = null)
                    } else {
                        _uiState.value = JournalUiState.Error(string(R.string.journal_error_track_not_found))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("JournalViewModel", "Échec du découpage aux bivouacs (action de menu)", e)
                _uiState.value = JournalUiState.Error(string(R.string.journal_error_track_unreadable))
            }
        }
    }

    fun dismissDuplicateWarning() {
        pendingImport = null
        _duplicateWarning.value = null
    }

    fun dismissImportError() {
        _importError.value = null
    }

    /**
     * RIC-227 : [reviewed] vrai quand la rando a été proposée au crible des bivouacs (questions
     * posées et répondues, ou aucune à poser) : elle est enregistrée avec [BIVOUAC_REVIEW_VERSION],
     * découpée à [splitsByDayPosition] le cas échéant ([LoggedTrackRepository.commitImportReviewed],
     * tout-ou-rien). Faux : enregistrée à la version 0, le crible du lancement suivant la proposera.
     */
    private suspend fun commit(
        prepared: PreparedImport,
        openAfterCommit: Boolean,
        refreshCalibration: Boolean = true,
        reviewed: Boolean,
        splitsByDayPosition: Map<Int, List<DetectedBivouac>> = emptyMap(),
        pausesByDayPosition: Map<Int, List<DetectedBivouac>> = emptyMap(),
    ) {
        withContext(Dispatchers.IO) {
            if (reviewed) {
                // RIC-229 : les nuits refusées (« Pause ») aussi ; la calibration Auto est
                // recalculée juste après, sur les chiffres déjà corrigés.
                repository.commitImportReviewed(prepared, splitsByDayPosition, BIVOUAC_REVIEW_VERSION, pausesByDayPosition)
            } else {
                repository.commitImport(prepared)
            }
        }
        if (refreshCalibration) {
            _importProgress.value = ImportProgress.Calibrating
            withContext(Dispatchers.IO) { refreshAutoCalibration() }
        }
        refresh()
        // Mirrors Planification's "open a track" behavior: a just-imported trace should land
        // straight on its detail view, not merely appear in the list waiting to be tapped. Un lot
        // de sorties séparées y échappe : en ouvrir une seule, arbitrairement, ne dirait rien du
        // reste du lot : c'est le bilan de fin qui tient ce rôle.
        if (openAfterCommit) openTrack(prepared.entity)
    }

    /**
     * [commit] d'une sortie seule (import d'un fichier, d'un trek, reprise après doublon, fin des
     * questions de bivouac), puis ouverture de la sortie. Un échec de l'écriture (disque plein,
     * découpage refusé...) est rapporté comme les autres échecs d'import
     * (journal_error_track_unreadable) au lieu de remonter non rattrapé dans viewModelScope : il
     * faisait planter l'app, le dialogue de progression restant affiché (défaut relevé au lot 3 de
     * RIC-227). L'annulation, elle, se propage.
     */
    private suspend fun commitReportingFailure(
        prepared: PreparedImport,
        reviewed: Boolean,
        splitsByDayPosition: Map<Int, List<DetectedBivouac>> = emptyMap(),
        pausesByDayPosition: Map<Int, List<DetectedBivouac>> = emptyMap(),
    ) {
        try {
            commit(
                prepared,
                openAfterCommit = true,
                reviewed = reviewed,
                splitsByDayPosition = splitsByDayPosition,
                pausesByDayPosition = pausesByDayPosition,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("JournalViewModel", "Échec de l'enregistrement d'un import GPX (Journal)", e)
            _importError.value = string(R.string.journal_error_track_unreadable)
        }
    }

    // BIV-16 Auto mode: recomputed on every import regardless of which mode is currently active,
    // so switching to Auto later never shows a stale value from before the last import.
    // RIC-114 : factorisé dans CalibrationRefresh (voir sa kdoc), plutôt que ce calcul copié une
    // troisième fois par la phase 3 du rattrapage.
    private suspend fun refreshAutoCalibration() {
        CalibrationRefresh.refreshAuto(repository, settingsPreferences)
    }

    /**
     * RIC-146 lot 3 : calcule l'Analyse de [detail] (conception section 5), hors du fil principal.
     * Pur du point de vue de l'appelant (n'écrit aucun état du ViewModel) : c'est l'écran, via
     * ThreeStopJournalDetail, qui garde le résultat en mémoire tant que le détail reste ouvert
     * (brief lot 3 §2, "résultat gardé tant que le détail reste ouvert").
     *
     * Randos de référence : [com.bivouac.app.data.db.LoggedTrackRepository.analysisReferencePaceBands]
     * lit le même mode de calibration que [activeCalibration] (conception section 2, "Randos de
     * référence"). Records détenus : même calcul en mémoire que [com.bivouac.app.bilan.
     * BilanViewModel.refresh] (colonnes déjà dénormalisées, aucun reparsing de GPX), pas de flux
     * dédié : ce calcul n'est déclenché qu'à l'entrée dans le mode Analyse, jamais en continu.
     */
    suspend fun computeAnalysis(detail: JournalUiState.Detail): JournalAnalysisResult = withContext(Dispatchers.IO) {
        val calibration = activeCalibration.value
        val mode = settingsPreferences.speedCalibrationMode.first()
        val selectedIds = settingsPreferences.selectedTrackIds.first()
        val referenceBands = repository.analysisReferencePaceBands(mode, selectedIds, detail.entry.id)
        val analysis = TrackAnalysisCalculator.compute(
            pointsByDay = detail.daySegments.map { it.points },
            calibration = calibration,
            referencePaceBands = referenceBands,
            // RIC-229 : les nuits refusées (« Pause ») de chaque jour, pauses forcées comme dans le
            // Journal. detail.days et detail.daySegments ont le même ordre et la même taille.
            refusedStopsByDay = detail.days.map { it.refusedStops() },
        )
        val tracks = repository.list()
        val daysByTrackId = repository.allDaysByTrackId()
        val bilanStats = BilanStatsCalculator.compute(tracks, daysByTrackId, calibration)
        val records = BilanStatsCalculator.recordsHeldBy(bilanStats, detail.entry.id)
        // RIC-146 lot 7 : part de marche, résumé par nature de terrain et chiffres (conception 2
        // section 4), sur le même découpage que analysis (mêmes points, mêmes paramètres par défaut).
        val timeline = com.bivouac.app.data.gpx.TrackTimelineCalculator.compute(
            pointsByDay = detail.daySegments.map { it.points },
            analysis = analysis,
        )
        JournalAnalysisResult(analysis, records, timeline)
    }

    private companion object {
        const val TAG = "JournalViewModel"

        /**
         * RIC-149 : les chemins de transit qu'un enregistrement est en train de déplacer.
         *
         * Partagé entre instances, et pas porté par le ViewModel : un enregistrement survit à la
         * destruction du ViewModel qui l'a lancé (il est NonCancellable), donc le suivant doit
         * pouvoir savoir que ces fichiers-là ne sont pas des orphelins avant de balayer le transit.
         *
         * Ensemble concurrent : il est écrit depuis le thread principal et lu depuis les threads
         * d'entrées/sorties du balayage.
         */
        val transitPathsBeingCommitted: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
