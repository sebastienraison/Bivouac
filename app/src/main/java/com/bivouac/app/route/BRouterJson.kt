package com.bivouac.app.route

import com.bivouac.app.data.model.TrackPoint
import org.json.JSONArray
import org.json.JSONObject

/**
 * RIC-258 (lot R1a) : ce que contient une réponse `trackFormat=json` de BRouter.
 *
 * [messages] : la liste de listes de chaînes de `features[0].properties.messages` (en-tête en première
 * ligne, puis une ligne par suite de voies aux étiquettes identiques), null quand la réponse n'en a pas.
 */
internal class BRouterTrack(val points: List<TrackPoint>, val messages: List<List<String>>?)

/**
 * RIC-258 (lot R1a) : le lecteur unique des réponses de BRouter. Format établi sur le S22 le 12/11
 * (BRouter 1.7.10) : un GeoJSON dont `features[0].geometry.coordinates` est une liste de
 * `[longitude, latitude, altitude]` (l'altitude parfois absente), et dont `features[0].properties`
 * porte `messages`. Les autres clés de `properties` ne servent à rien ici.
 *
 * org.json est celui d'Android : sous test JVM, il faut Robolectric.
 */
internal object BRouterJson {

    /**
     * Lit [json]. Lève une exception si la structure attendue manque ou si un point est illisible ;
     * rend une liste de points vide (à traiter comme un refus) si `coordinates` est vide. Des `messages`
     * absents ou qui ne sont pas une liste ne font pas échouer la lecture : le tronçon est rendu
     * sans information de voies.
     */
    fun read(json: String): BRouterTrack {
        val feature = JSONObject(json).getJSONArray("features").getJSONObject(0)
        val coordinates = feature.getJSONObject("geometry").getJSONArray("coordinates")
        val points = ArrayList<TrackPoint>(coordinates.length())
        for (i in 0 until coordinates.length()) {
            val c = coordinates.getJSONArray(i)
            val elevation = if (c.length() > 2 && !c.isNull(2)) c.optDouble(2, Double.NaN).takeIf { !it.isNaN() } else null
            points += TrackPoint(latitude = c.getDouble(1), longitude = c.getDouble(0), elevationMeters = elevation, time = null)
        }
        val raw = feature.optJSONObject("properties")?.optJSONArray("messages")
        val messages = raw?.let { rows -> (0 until rows.length()).map { i -> row(rows.get(i)) } }
        return BRouterTrack(points, messages)
    }

    private fun row(o: Any?): List<String> =
        if (o is JSONArray) (0 until o.length()).map { o.get(it).toString() } else listOf(o.toString())
}
