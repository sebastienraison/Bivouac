package com.bivouac.app.data.elevation

/** RIC-230 : une position à interroger, en degrés WGS84. */
data class GeoPosition(val latitude: Double, val longitude: Double)

/**
 * RIC-230 : altitude lue sur un modèle de terrain. `null` veut dire « indisponible » (hors ligne,
 * échec réseau, fichier illisible) ; une implémentation ne lève jamais vers l'appelant, sauf
 * l'annulation de la coroutine.
 */
interface ElevationModel {
    suspend fun elevationAt(latitude: Double, longitude: Double): Double?

    /** Même lecture pour plusieurs positions, dans l'ordre ; le résultat a la taille de [points]. */
    suspend fun elevationsAt(points: List<GeoPosition>): List<Double?>
}

/**
 * RIC-230 : « donne-moi les octets [first, last] (inclus) de cette URL ». Abstrait pour que le
 * lecteur se teste sans réseau. Peut lever : l'appelant traite toute exception comme un échec.
 */
fun interface RangeFetcher {
    suspend fun fetch(url: String, first: Long, last: Long): RangeResponse
}

/** Code HTTP et octets reçus (vides hors succès). */
class RangeResponse(val code: Int, val bytes: ByteArray)
