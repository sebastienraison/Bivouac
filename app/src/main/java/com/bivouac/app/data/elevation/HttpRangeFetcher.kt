package com.bivouac.app.data.elevation

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * RIC-230 : [RangeFetcher] par `java.net.HttpURLConnection` (aucun client HTTP tiers), en-tête
 * `Range`, délais de 10 s à la connexion et 20 s à la lecture, sur Dispatchers.IO.
 *
 * Réponse 206 : le corps est la plage. Réponse 200 (serveur qui ignore `Range`) : acceptée
 * seulement pour une plage qui commence à 0, et lue jusqu'à sa fin sans lire le reste du fichier.
 * Tout autre code est rendu tel quel, sans corps.
 */
class HttpRangeFetcher(private val userAgent: String) : RangeFetcher {

    override suspend fun fetch(url: String, first: Long, last: Long): RangeResponse = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Range", "bytes=$first-$last")
            val code = connection.responseCode
            val usable = code == HttpURLConnection.HTTP_PARTIAL || (code == HttpURLConnection.HTTP_OK && first == 0L)
            if (!usable) return@withContext RangeResponse(code, ByteArray(0))
            val limit = last - first + 1
            val out = ByteArrayOutputStream(minOf(limit, MAX_INITIAL_BUFFER).toInt())
            connection.inputStream.use { input ->
                val chunk = ByteArray(16 * 1024)
                var total = 0L
                while (total < limit) {
                    val n = input.read(chunk, 0, minOf(chunk.size.toLong(), limit - total).toInt())
                    if (n < 0) break
                    out.write(chunk, 0, n)
                    total += n
                }
            }
            RangeResponse(code, out.toByteArray())
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val MAX_INITIAL_BUFFER = 4L * 1024 * 1024

        /** `Bivouac/<versionName> (+https://bivouac.rseb.net)`. */
        fun userAgent(versionName: String): String = "Bivouac/$versionName (+https://bivouac.rseb.net)"
    }
}
