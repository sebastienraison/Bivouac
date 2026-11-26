package com.bivouac.app.data.elevation

import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * RIC-230 : altitude Copernicus DEM GLO-30 (maille d'une seconde d'arc, mondiale), lue dans les
 * Cloud Optimized GeoTIFF du bucket AWS Open Data public, par plages HTTP : l'en-tête de la tuile
 * d'un degré carré, puis les seuls blocs internes traversés.
 *
 * - **Géométrie** déduite des tags de chaque fichier ([GeoTiffHeader]) ; le nom de la tuile à
 *   ouvrir suit le nommage du bucket (coin sud-ouest). Sur l'en-tête réel lu le 09/11, le
 *   tiepoint place le centre du pixel (0, 0) sur le coin NORD-ouest, (S + 1, W), en `PixelIsPoint` :
 *   la tuile `S` porte les latitudes ]S, S + 1], la ligne de latitude S appartient à la tuile `S - 1`.
 * - **Interpolation bilinéaire** entre les quatre centres de pixel voisins ; un voisin hors de la
 *   tuile est lu dans la tuile voisine, au pixel le plus proche de sa position (exact quand les
 *   deux tuiles ont la même largeur, ce qui est le cas sauf aux changements de bande de latitude).
 * - **Cache disque** sous `cacheDir/dem/glo30/<tuile>/` : `header` (octets reçus), `block-<n>`
 *   (bloc compressé tel que reçu), `absent` (marqueur de tuile absente). Pas de plafond ni de purge
 *   propres : c'est le cacheDir d'Android. **En mémoire**, au plus [MEMORY_BLOCKS] blocs décodés.
 * - **Une seule requête à la fois** par en-tête ou par bloc : les demandes simultanées attendent
 *   la première et lisent son résultat dans le cache.
 * - **Tuile absente** (HTTP 404, mesuré le 09/11 sur `N45_00_W030_00`) : mer, altitude 0, retenue.
 *   **Toute autre erreur** : null, rien n'est retenu, la prochaine lecture réessaie.
 */
class CopernicusGlo30(
    cacheDir: File,
    private val fetcher: RangeFetcher,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ElevationModel {

    private val root = File(cacheDir, "dem/glo30")
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val headers = ConcurrentHashMap<String, TileHeader>()
    private val memoryBlocks = object : LinkedHashMap<String, FloatArray>(MEMORY_BLOCKS + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?): Boolean = size > MEMORY_BLOCKS
    }

    private sealed interface TileHeader {
        object Absent : TileHeader

        class Present(val header: GeoTiffHeader) : TileHeader
    }

    /** Échec de lecture qui n'est pas « tuile absente » : rend null, n'est pas retenu. */
    private class ReadFailure(message: String) : Exception(message)

    override suspend fun elevationAt(latitude: Double, longitude: Double): Double? =
        elevationsAt(listOf(GeoPosition(latitude, longitude))).single()

    /** Au premier échec, les positions restantes rendent null sans nouvel essai (un réseau coupé ne coûte qu'un délai). */
    override suspend fun elevationsAt(points: List<GeoPosition>): List<Double?> = withContext(dispatcher) {
        val out = ArrayList<Double?>(points.size)
        var failed = false
        for (p in points) {
            if (failed) {
                out.add(null)
                continue
            }
            val value = try {
                sample(p.latitude, p.longitude)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                null
            }
            out.add(value)
        }
        out
    }

    // --- Interpolation ---

    private suspend fun sample(latitude: Double, longitude: Double): Double {
        if (!latitude.isFinite() || !longitude.isFinite() || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
            throw ReadFailure("Out of range: $latitude, $longitude")
        }
        val tile = tileFor(latitude, longitude)
        val header = (header(tile) as? TileHeader.Present)?.header ?: return 0.0
        val fx = header.columnOf(longitude)
        val fy = header.rowOf(latitude)
        val c0 = floor(fx).toInt()
        val r0 = floor(fy).toInt()
        val tx = fx - c0
        val ty = fy - r0
        var sum = 0.0
        for ((dc, dr, weight) in listOf(
            Triple(0, 0, (1 - tx) * (1 - ty)),
            Triple(1, 0, tx * (1 - ty)),
            Triple(0, 1, (1 - tx) * ty),
            Triple(1, 1, tx * ty),
        )) {
            if (weight == 0.0) continue // nœud sans poids : son bloc n'est pas demandé
            sum += weight * node(tile, header, c0 + dc, r0 + dr)
        }
        return sum
    }

    /** Valeur du centre de pixel ([column], [row]) de la grille de [tile], lue dans la tuile voisine s'il en sort. */
    private suspend fun node(tile: TileName, header: GeoTiffHeader, column: Int, row: Int): Double {
        if (column in 0 until header.width && row in 0 until header.height) return pixel(tile, header, column, row)
        val lat = header.latitudeOf(row)
        val lon = wrapLongitude(header.longitudeOf(column))
        val neighbour = tileFor(lat, lon)
        val other = (header(neighbour) as? TileHeader.Present)?.header ?: return 0.0
        val c = other.columnOf(lon).roundToInt()
        val r = other.rowOf(lat).roundToInt()
        if (c !in 0 until other.width || r !in 0 until other.height) {
            throw ReadFailure("Neighbour pixel outside ${neighbour.name}: $c, $r")
        }
        return pixel(neighbour, other, c, r)
    }

    private suspend fun pixel(tile: TileName, header: GeoTiffHeader, column: Int, row: Int): Double {
        val index = header.blockIndex(column, row)
        val block = block(tile, header, index)
        val value = block[(row % header.tileHeight) * header.tileWidth + column % header.tileWidth]
        if (!value.isFinite()) throw ReadFailure("Non-finite value in ${tile.name}")
        return value.toDouble()
    }

    // --- En-têtes ---

    private suspend fun header(tile: TileName): TileHeader {
        headers[tile.name]?.let { return it }
        return lockFor("h:" + tile.name).withLock {
            headers[tile.name]?.let { return@withLock it }
            val loaded = loadHeader(tile)
            headers[tile.name] = loaded
            loaded
        }
    }

    private suspend fun loadHeader(tile: TileName): TileHeader {
        val dir = File(root, tile.name)
        if (File(dir, ABSENT_FILE).exists()) return TileHeader.Absent
        val file = File(dir, HEADER_FILE)
        if (file.exists()) {
            val cached = file.readBytes()
            try {
                if (GeoTiffParser.requiredLength(cached) == null) return TileHeader.Present(GeoTiffParser.parse(cached))
            } catch (e: GeoTiffException) {
                // Fichier de cache abîmé : relu depuis le réseau, et réécrit.
            }
        }
        val first = fetcher.fetch(tile.url, 0, HEADER_BYTES - 1)
        if (first.code == HTTP_NOT_FOUND) {
            writeAtomically(File(dir, ABSENT_FILE), ByteArray(0))
            return TileHeader.Absent
        }
        var bytes = successBytes(first)
        try {
            GeoTiffParser.requiredLength(bytes)?.let { needed ->
                bytes = successBytes(fetcher.fetch(tile.url, 0, needed - 1L))
                if (bytes.size < needed) throw ReadFailure("Short header for ${tile.name}")
            }
            val header = GeoTiffParser.parse(bytes)
            writeAtomically(file, bytes)
            return TileHeader.Present(header)
        } catch (e: GeoTiffException) {
            throw ReadFailure("Unreadable header for ${tile.name}: ${e.message}")
        }
    }

    // --- Blocs ---

    private suspend fun block(tile: TileName, header: GeoTiffHeader, index: Int): FloatArray {
        val key = tile.name + "/" + index
        synchronized(memoryBlocks) { memoryBlocks[key] }?.let { return it }
        return lockFor("b:$key").withLock {
            synchronized(memoryBlocks) { memoryBlocks[key] }?.let { return@withLock it }
            val decoded = try {
                GeoTiffBlockDecoder.decode(header, compressedBlock(tile, header, index))
            } catch (e: GeoTiffException) {
                File(File(root, tile.name), blockFile(index)).delete()
                throw ReadFailure("Unreadable block $key: ${e.message}")
            }
            synchronized(memoryBlocks) { memoryBlocks[key] = decoded }
            decoded
        }
    }

    private suspend fun compressedBlock(tile: TileName, header: GeoTiffHeader, index: Int): ByteArray {
        val offset = header.tileOffsets[index]
        val count = header.tileByteCounts[index]
        if (count <= 0 || count > MAX_BLOCK_BYTES) throw ReadFailure("Bad block size $count")
        val file = File(File(root, tile.name), blockFile(index))
        if (file.exists() && file.length() == count) return file.readBytes()
        val bytes = successBytes(fetcher.fetch(tile.url, offset, offset + count - 1))
        if (bytes.size.toLong() != count) throw ReadFailure("Block ${tile.name}/$index: ${bytes.size} bytes, $count expected")
        writeAtomically(file, bytes)
        return bytes
    }

    // --- Outils ---

    private fun lockFor(key: String): Mutex = locks.getOrPut(key) { Mutex() }

    private fun successBytes(response: RangeResponse): ByteArray {
        if (response.code != HTTP_PARTIAL && response.code != HTTP_OK) throw ReadFailure("HTTP ${response.code}")
        return response.bytes
    }

    private fun writeAtomically(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) {
            tmp.delete()
            // Cache non écrit : la lecture en cours a ses octets, la suivante les redemandera.
        }
    }

    /** Une tuile d'un degré carré, désignée par son coin sud-ouest. */
    private class TileName(val south: Int, val west: Int) {
        val name: String = String.format(
            Locale.ROOT,
            "%s%02d_00_%s%03d_00",
            if (south < 0) "S" else "N",
            kotlin.math.abs(south),
            if (west < 0) "W" else "E",
            kotlin.math.abs(west),
        )
        val url: String get() = "$BASE_URL/Copernicus_DSM_COG_10_${name}_DEM/Copernicus_DSM_COG_10_${name}_DEM.tif"
    }

    companion object {
        private const val BASE_URL = "https://copernicus-dem-30m.s3.eu-central-1.amazonaws.com"
        private const val HEADER_BYTES = 64L * 1024
        private const val MAX_BLOCK_BYTES = 64L * 1024 * 1024
        private const val MEMORY_BLOCKS = 3
        private const val HEADER_FILE = "header"
        private const val ABSENT_FILE = "absent"
        private const val HTTP_OK = 200
        private const val HTTP_PARTIAL = 206
        private const val HTTP_NOT_FOUND = 404

        /** Tolérance d'arrondi pour une position qui tombe sur un degré entier, à 1e-9 degré près (0,1 mm). */
        private const val EPSILON = 1e-9

        private fun blockFile(index: Int) = "block-$index"

        /**
         * La tuile dont le nom porte [latitude], [longitude] : latitudes ]S, S+1] (le tiepoint est
         * sur le bord nord, voir la doc de la classe), longitudes [W, W+1[.
         */
        private fun tileFor(latitude: Double, longitude: Double): TileName =
            TileName(ceil(latitude - EPSILON).toInt() - 1, floor(longitude + EPSILON).toInt().coerceAtMost(179))

        private fun wrapLongitude(lon: Double): Double = when {
            lon >= 180.0 -> lon - 360.0
            lon < -180.0 -> lon + 360.0
            else -> lon
        }
    }
}
