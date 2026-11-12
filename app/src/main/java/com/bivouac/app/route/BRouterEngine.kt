package com.bivouac.app.route

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.core.net.toUri
import btools.routingapp.IBRouterService
import com.bivouac.app.data.model.RouteVariant
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * RIC-23 : client du service de routage de BRouter (application libre à part, `btools.routingapp`),
 * par son interface AIDL `IBRouterService` (copiée du dépôt abrensch/brouter, licence MIT).
 *
 * Faits mesurés au prototype du 07/11 sur le S22 (BRouter 1.7.10, targetSdk 37) :
 * - service exporté sans permission, lié par composant explicite ; le bloc `<queries>` du manifest
 *   suffit à le voir. Liaison en 93 à 157 ms. BRouter absent : `bindService` rend false, sans
 *   exception ;
 * - `getTrackFromParams` est BLOQUANT (32 à 214 ms par tronçon de rando) : jamais sur le fil
 *   principal. Il rend le tracé en texte, ou un message d'erreur en texte, jamais d'exception ;
 * - RIC-258 (lot R1a, mesures du 12/11 sur le S22, BRouter 1.7.10) : `trackFormat=json` rend un
 *   GeoJSON dont les `messages` disent, voie par voie, les étiquettes OpenStreetMap ([BRouterJson]) ;
 *   `extraParams` (`clé=valeur&clé=valeur`, valeurs NUMÉRIQUES : `true` fait échouer l'appel) remplace
 *   n'importe quelle variable du profil ;
 * - le prototype appelait le service un tronçon à la fois (un seul fil d'appel). Les appels restent
 *   donc sérialisés ici ([callMutex]) : la tenue de BRouter sous appels concurrents n'a pas été
 *   mesurée, et un calcul en attente du verrou reste annulable, donc un tronçon devenu obsolète ne
 *   coûte rien.
 *
 * Toutes les méthodes publiques s'appellent depuis le fil principal (cycle de vie de l'écran).
 */
class BRouterEngine(context: Context) : RoutingEngine {

    private val appContext = context.applicationContext
    private val service = MutableStateFlow<IBRouterService?>(null)
    private val callMutex = Mutex()
    private var bound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service.value = IBRouterService.Stub.asInterface(binder)
        }

        // Processus de BRouter tué : le système relance la liaison de lui-même (BIND_AUTO_CREATE)
        // et rappellera onServiceConnected ; d'ici là, route() attend.
        override fun onServiceDisconnected(name: ComponentName) {
            service.value = null
        }

        // BRouter mis à jour ou désinstallé pendant la liaison : celle-ci ne reviendra jamais
        // d'elle-même (doc Android), il faut la défaire et la refaire.
        override fun onBindingDied(name: ComponentName) {
            unbind()
            bind()
        }
    }

    fun isInstalled(): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.packageManager.getPackageInfo(PACKAGE, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(PACKAGE, 0)
        }
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * État initial et liaison en un seul geste : absent, présent mais non liable, ou lié (la
     * connexion elle-même arrive ensuite, en une centaine de millisecondes ; [route] l'attend).
     * Rappelable sans effet de bord quand la liaison est déjà faite.
     */
    override fun bind(): EngineAvailability {
        if (bound) return EngineAvailability.BOUND
        if (!isInstalled()) return EngineAvailability.NOT_INSTALLED
        bound = try {
            appContext.bindService(serviceIntent(), connection, Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            Log.w(TAG, "BRouter service bind refused", e)
            false
        }
        if (!bound) {
            // Doc de bindService : unbindService se rappelle quel que soit le résultat.
            runCatching { appContext.unbindService(connection) }
            return EngineAvailability.NOT_BINDABLE
        }
        return EngineAvailability.BOUND
    }

    override fun unbind() {
        if (!bound) return
        bound = false
        service.value = null
        runCatching { appContext.unbindService(connection) }
    }

    /**
     * Sans liaison (jamais faite ou refusée) : [RoutingResult.NotInstalled]. Liaison faite mais
     * connexion jamais arrivée dans [CONNECT_TIMEOUT_MS] : [RoutingResult.OtherError].
     */
    override suspend fun route(
        from: RoutePoint,
        to: RoutePoint,
        maxRunningSeconds: Int?,
        variant: RouteVariant,
        markedLevel: MarkedLevel,
    ): RoutingResult {
        if (!bound) return RoutingResult.NotInstalled
        val svc = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { service.filterNotNull().first() }
            ?: return RoutingResult.OtherError("BRouter service not connected")
        val params = routeParams(from, to, maxRunningSeconds, variant, markedLevel)
        return callMutex.withLock {
            withContext(Dispatchers.IO) {
                val raw = try {
                    svc.getTrackFromParams(params)
                } catch (e: Exception) {
                    // RemoteException (dont DeadObjectException : BRouter tué pendant l'appel) ou
                    // exception renvoyée à travers le Binder.
                    Log.w(TAG, "BRouter call failed", e)
                    return@withContext RoutingResult.OtherError(e.toString())
                }
                classifyBRouterResponse(raw, BRouterJson::read)
            }
        }
    }

    companion object {
        private const val TAG = "BRouterEngine"
        const val PACKAGE = "btools.routingapp"
        private const val SERVICE_CLASS = "btools.routingapp.BRouterService"
        private const val ACTIVITY_CLASS = "btools.routingapp.BRouterActivity"
        const val PROFILE = "hiking-mountain"
        private const val CONNECT_TIMEOUT_MS = 10_000L

        /**
         * Paramètres d'un appel à `getTrackFromParams`. Lot G1 : `maxRunningTime` (secondes, en texte
         * comme les autres) n'est posé que si [maxRunningSeconds] est donné ; le banc du 09/11 a
         * établi que BRouter le respecte.
         *
         * RIC-258 (lot R1a) : toujours `trackFormat=json`, Classique compris ; `extraParams` n'est posé
         * que pour un itinéraire autre que [RouteVariant.CLASSIC] ([extraParams]).
         */
        internal fun routeParams(
            from: RoutePoint,
            to: RoutePoint,
            maxRunningSeconds: Int?,
            variant: RouteVariant = RouteVariant.CLASSIC,
            markedLevel: MarkedLevel = MarkedLevel.DEFAULT,
        ): Bundle = Bundle().apply {
            putString("lonlats", lonlatsParam(from, to))
            putString("profile", PROFILE)
            putString("trackFormat", "json")
            if (maxRunningSeconds != null) putString("maxRunningTime", maxRunningSeconds.toString())
            extraParams(variant, markedLevel)?.let { putString("extraParams", it) }
        }

        /**
         * Les variables du profil que remplace chaque itinéraire, mesurées sur le S22 le 12/11 :
         * valeurs numériques seulement. Null pour [RouteVariant.CLASSIC] : la clé n'est pas posée.
         */
        internal fun extraParams(variant: RouteVariant, markedLevel: MarkedLevel): String? = when (variant) {
            RouteVariant.CLASSIC -> null
            RouteVariant.MARKED -> "hiking_routes_preference=${markedLevel.text}"
            RouteVariant.AVOID_ROADS -> "Offroad_factor=3"
            RouteVariant.SHORTEST -> "shortest_way=1"
        }

        private fun serviceIntent(): Intent = Intent().setClassName(PACKAGE, SERVICE_CLASS)

        /**
         * Ouvre BRouter sans son écran de choix (extra `runsilent`, documenté par BRouter) : c'est
         * cette ouverture qui extrait ses profils, et c'est dans BRouter que se téléchargent les
         * carrés. Fabriqué ici, lancé par l'écran.
         */
        fun openSilentlyIntent(): Intent =
            Intent().setClassName(PACKAGE, ACTIVITY_CLASS).putExtra("runsilent", true)

        /** Fiche de BRouter dans le magasin d'applications de l'appareil. */
        fun storeIntent(): Intent = Intent(Intent.ACTION_VIEW, "market://details?id=$PACKAGE".toUri())
    }
}

/**
 * RIC-23 : paramètre `lonlats` d'un tronçon, longitude d'abord. Locale.ROOT : en français, %f
 * écrirait une virgule décimale, que BRouter lirait comme un séparateur.
 */
internal fun lonlatsParam(from: RoutePoint, to: RoutePoint): String {
    fun fmt(p: RoutePoint) = String.format(Locale.ROOT, "%.7f,%.7f", p.longitude, p.latitude)
    return fmt(from) + "|" + fmt(to)
}

/**
 * Messages de refus de BRouter, mot pour mot. Source : journal du prototype du 07/11 sur le S22,
 * BRouter 1.7.10 ; le message de profil est produit par `BRouterService.java` l. 80-83 (dépôt
 * abrensch/brouter), le message de carré est relayé tel quel par le service.
 *
 * - `Profile hiking-mountain does not exists` : BRouter installé mais jamais ouvert, ses profils
 *   ne sont extraits qu'à l'ouverture de l'application. Faute d'anglais d'origine (« exists »)
 *   conservée ; le motif accepte aussi « exist », au cas où elle serait corrigée.
 * - `datafile E5_N45.rd5 not found` : carré de données absent, son nom est dans le message.
 */
private val PROFILE_MISSING = Regex("""^Profile \S+ does not exists?\b""")
private val TILE_MISSING = Regex("""datafile (\S+)\.rd5 not found""")

/**
 * RIC-23 : classe la réponse texte de `getTrackFromParams`. RIC-258 (lot R1a) : un succès est un
 * json ([readJson] : [BRouterJson.read] en production ; paramètre pour tester le classement sans
 * Robolectric) ; les refus restent des textes bruts. Un json illisible ou sans point est un refus
 * [RoutingResult.OtherError], comme l'était un GPX illisible.
 */
internal fun classifyBRouterResponse(raw: String?, readJson: (String) -> BRouterTrack): RoutingResult {
    if (raw == null) return RoutingResult.OtherError("BRouter returned no result")
    val text = raw.trim()
    if (text.startsWith("{")) {
        return try {
            val track = readJson(text)
            if (track.points.isEmpty()) {
                RoutingResult.OtherError("BRouter returned an empty track")
            } else {
                // Les voies ne doivent jamais faire échouer un tronçon : sans elles, il est rendu seul.
                val ways = track.messages?.let { rows -> runCatching { WayAnalysis.analyse(rows, track.points) }.getOrNull() }
                RoutingResult.Success(track.points, ways)
            }
        } catch (e: Exception) {
            RoutingResult.OtherError("Unreadable BRouter json: ${e.message}")
        }
    }
    if (PROFILE_MISSING.containsMatchIn(text)) return RoutingResult.NotReady
    TILE_MISSING.find(text)?.let { return RoutingResult.MissingTile(it.groupValues[1]) }
    return RoutingResult.OtherError(text)
}
