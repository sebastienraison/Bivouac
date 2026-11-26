package com.bivouac.app.route

import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.data.model.TrackPoint

/**
 * RIC-23 : un point d'appui, en degrés WGS84 : posé par l'utilisateur sur la carte, puis recalé
 * sur le point d'accroche de BRouter dès qu'un tronçon par les sentiers qui le touche est calculé
 * (lot H).
 */
data class RoutePoint(val latitude: Double, val longitude: Double)

/**
 * RIC-23 : ce que rend le calcul d'un tronçon. Les quatre refus correspondent aux états de BRouter
 * établis par le prototype du 07/11 (voir [classifyBRouterResponse]) ; l'écran les traduit en
 * dialogues, le moteur n'expose aucun texte destiné à l'utilisateur.
 */
sealed interface RoutingResult {
    /**
     * Géométrie du tronçon, extrémités comprises, telle que lue dans la réponse json de BRouter.
     * [ways] (RIC-258, lot R1a) : ce que disent ses `messages` (mesures et passages difficiles),
     * null quand la réponse n'en a pas, que son en-tête est incomplet, ou pour un tronçon droit.
     */
    data class Success(val points: List<TrackPoint>, val ways: LegWays? = null) : RoutingResult

    /** BRouter absent ou invisible : la liaison au service a été refusée. */
    data object NotInstalled : RoutingResult

    /** BRouter installé mais jamais ouvert : ses profils ne sont pas encore extraits. */
    data object NotReady : RoutingResult

    /** Carré de données absent ; [tile] est son nom tel que BRouter le donne (`E5_N45`). */
    data class MissingTile(val tile: String) : RoutingResult

    /** Tout autre refus ; [message] est le texte brut, non traduit. */
    data class OtherError(val message: String) : RoutingResult
}

/**
 * RIC-258 (lot R1a) : le niveau de « Préférer le balisé », valeur du paramètre `hiking_routes_preference`
 * du profil. Le texte est celui envoyé à BRouter, tel quel : un nombre, jamais `true`, et jamais
 * formaté avec la langue de l'appareil (une virgule décimale serait lue comme un séparateur).
 * Le réglage qui choisira le niveau arrive au lot R2 ; d'ici là, [DEFAULT].
 */
enum class MarkedLevel(val text: String) {
    LOW("0.60"),
    MEDIUM("1.0"),
    HIGH("2.0"),
    ;

    companion object {
        val DEFAULT = HIGH
    }
}

/** RIC-23 : état de la liaison au service, au moment où l'appelant la demande. */
enum class EngineAvailability { NOT_INSTALLED, NOT_BINDABLE, BOUND }

/**
 * RIC-23 : le service de routage, abstrait pour que le brouillon se teste sans appareil.
 *
 * Le cycle de vie appartient à l'appelant : [bind] à l'ouverture de l'écran de création (et de
 * nouveau au retour du magasin d'applications), [unbind] à sa fermeture. [route] ne lie rien
 * lui-même.
 */
interface RoutingEngine {
    fun bind(): EngineAvailability

    fun unbind()

    /**
     * Calcule le tronçon de [from] à [to] par les sentiers. Suspend sans bloquer l'appelant ;
     * annulable tant que le calcul n'a pas commencé. Lot F1 : la ligne droite ne passe plus par ici
     * ([StraightLegBuilder]).
     *
     * Lot G1 : [maxRunningSeconds], s'il est donné, borne la durée du calcul côté BRouter (paramètre
     * `maxRunningTime`, en secondes) ; un dépassement revient en [RoutingResult.OtherError]. Null :
     * le réglage par défaut de BRouter, celui de l'écran de création.
     *
     * RIC-258 (lot R1a) : [variant] est l'itinéraire voulu ([RouteVariant.CLASSIC] : aucun paramètre
     * de plus, le calcul d'avant) ; [markedLevel] n'a d'effet que pour [RouteVariant.MARKED].
     */
    suspend fun route(
        from: RoutePoint,
        to: RoutePoint,
        maxRunningSeconds: Int? = null,
        variant: RouteVariant = RouteVariant.CLASSIC,
        markedLevel: MarkedLevel = MarkedLevel.DEFAULT,
    ): RoutingResult
}
