package com.bivouac.app.data.elevation

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** RIC-230 : un fichier qui n'est pas le GeoTIFF attendu ; jamais vu par l'appelant du modèle. */
internal class GeoTiffException(message: String) : Exception(message)

/**
 * RIC-230 : ce que le lecteur retient de la première image (IFD 0) d'un Cloud Optimized GeoTIFF
 * Copernicus GLO-30. Seul le TIFF classique (magic 42) est lu : l'en-tête réel de
 * d'une tuile, lu le 09/11, est un TIFF classique petit-boutiste ; un BigTIFF (magic 43) est
 * refusé, faute d'exemplaire pour le vérifier.
 *
 * Géométrie : le centre du pixel (colonne `c`, ligne `r`) est à la longitude
 * `tieX + (c + shift - tieI) * scaleX` et à la latitude `tieY - (r + shift - tieJ) * scaleY`, où
 * `shift` vaut 0 en `PixelIsPoint` (GTRasterType 2) et 0,5 en `PixelIsArea` (1, défaut de la norme
 * GeoTIFF quand la clé est absente).
 */
internal class GeoTiffHeader(
    val littleEndian: Boolean,
    val width: Int,
    val height: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val tileOffsets: LongArray,
    val tileByteCounts: LongArray,
    val compression: Int,
    val predictor: Int,
    val bitsPerSample: Int,
    val sampleFormat: Int,
    val scaleX: Double,
    val scaleY: Double,
    val tieI: Double,
    val tieJ: Double,
    val tieX: Double,
    val tieY: Double,
    val rasterType: Int,
) {
    val tilesAcross: Int get() = (width + tileWidth - 1) / tileWidth
    val tilesDown: Int get() = (height + tileHeight - 1) / tileHeight

    private val shift: Double get() = if (rasterType == RASTER_PIXEL_IS_POINT) 0.0 else 0.5

    /** Colonne fractionnaire du centre de pixel à la longitude [longitude]. */
    fun columnOf(longitude: Double): Double = (longitude - tieX) / scaleX + tieI - shift

    /** Ligne fractionnaire du centre de pixel à la latitude [latitude]. */
    fun rowOf(latitude: Double): Double = (tieY - latitude) / scaleY + tieJ - shift

    fun longitudeOf(column: Int): Double = tieX + (column + shift - tieI) * scaleX

    fun latitudeOf(row: Int): Double = tieY - (row + shift - tieJ) * scaleY

    /** Indice du bloc interne qui porte le pixel ([column], [row]). */
    fun blockIndex(column: Int, row: Int): Int = (row / tileHeight) * tilesAcross + column / tileWidth

    companion object {
        const val RASTER_PIXEL_IS_AREA = 1
        const val RASTER_PIXEL_IS_POINT = 2
        const val COMPRESSION_DEFLATE = 8
        const val COMPRESSION_ADOBE_DEFLATE = 32946
        const val PREDICTOR_NONE = 1
        const val PREDICTOR_FLOAT = 3
        const val SAMPLE_FORMAT_FLOAT = 3
    }
}

/** RIC-230 : lecture de l'en-tête TIFF, sans dépendance. */
internal object GeoTiffParser {

    private const val TAG_IMAGE_WIDTH = 256
    private const val TAG_IMAGE_LENGTH = 257
    private const val TAG_BITS_PER_SAMPLE = 258
    private const val TAG_COMPRESSION = 259
    private const val TAG_SAMPLES_PER_PIXEL = 277
    private const val TAG_PREDICTOR = 317
    private const val TAG_TILE_WIDTH = 322
    private const val TAG_TILE_LENGTH = 323
    private const val TAG_TILE_OFFSETS = 324
    private const val TAG_TILE_BYTE_COUNTS = 325
    private const val TAG_SAMPLE_FORMAT = 339
    private const val TAG_MODEL_PIXEL_SCALE = 33550
    private const val TAG_MODEL_TIEPOINT = 33922
    private const val TAG_GEO_KEY_DIRECTORY = 34735
    private const val GEO_KEY_RASTER_TYPE = 1025

    private const val TYPE_SHORT = 3
    private const val TYPE_LONG = 4
    private const val TYPE_DOUBLE = 12

    private class Entry(val tag: Int, val type: Int, val count: Int, val valueOffsetPosition: Int)

    /**
     * Octets à lire depuis le début du fichier pour que l'IFD 0 et toutes ses valeurs déportées
     * soient dans le tampon ; null si [bytes] suffit déjà. Lève si [bytes] ne contient même pas
     * l'IFD 0.
     */
    fun requiredLength(bytes: ByteArray): Int? {
        val buf = wrap(bytes)
        var end = 0L
        for (e in entries(buf)) {
            val size = typeSize(e.type).toLong() * e.count
            if (size > 4) end = maxOf(end, buf.getInt(e.valueOffsetPosition).toLong().and(0xFFFFFFFFL) + size)
        }
        if (end > Int.MAX_VALUE) throw GeoTiffException("IFD values too far: $end")
        return if (end > bytes.size) end.toInt() else null
    }

    fun parse(bytes: ByteArray): GeoTiffHeader {
        val buf = wrap(bytes)
        val entries = entries(buf).associateBy { it.tag }
        fun ints(tag: Int): LongArray = entries[tag]?.let { readIntegers(buf, it) } ?: throw GeoTiffException("Missing tag $tag")
        fun int(tag: Int, default: Long? = null): Int =
            (entries[tag]?.let { readIntegers(buf, it)[0] } ?: default ?: throw GeoTiffException("Missing tag $tag")).toInt()
        fun doubles(tag: Int): DoubleArray = entries[tag]?.let { readDoubles(buf, it) } ?: throw GeoTiffException("Missing tag $tag")

        if (int(TAG_SAMPLES_PER_PIXEL, 1) != 1) throw GeoTiffException("Only one sample per pixel is read")
        val scale = doubles(TAG_MODEL_PIXEL_SCALE)
        val tie = doubles(TAG_MODEL_TIEPOINT)
        if (scale.size < 2 || tie.size < 6) throw GeoTiffException("Short georeferencing tags")
        val header = GeoTiffHeader(
            littleEndian = buf.order() == ByteOrder.LITTLE_ENDIAN,
            width = int(TAG_IMAGE_WIDTH),
            height = int(TAG_IMAGE_LENGTH),
            tileWidth = int(TAG_TILE_WIDTH),
            tileHeight = int(TAG_TILE_LENGTH),
            tileOffsets = ints(TAG_TILE_OFFSETS),
            tileByteCounts = ints(TAG_TILE_BYTE_COUNTS),
            compression = int(TAG_COMPRESSION, 1),
            predictor = int(TAG_PREDICTOR, GeoTiffHeader.PREDICTOR_NONE.toLong()),
            bitsPerSample = int(TAG_BITS_PER_SAMPLE),
            sampleFormat = int(TAG_SAMPLE_FORMAT, 1),
            scaleX = scale[0],
            scaleY = scale[1],
            tieI = tie[0],
            tieJ = tie[1],
            tieX = tie[3],
            tieY = tie[4],
            rasterType = entries[TAG_GEO_KEY_DIRECTORY]?.let { rasterType(readIntegers(buf, it)) } ?: GeoTiffHeader.RASTER_PIXEL_IS_AREA,
        )
        validate(header)
        return header
    }

    private fun validate(h: GeoTiffHeader) {
        if (h.width <= 0 || h.height <= 0 || h.tileWidth <= 0 || h.tileHeight <= 0) throw GeoTiffException("Bad dimensions")
        if (h.bitsPerSample != 32 || h.sampleFormat != GeoTiffHeader.SAMPLE_FORMAT_FLOAT) throw GeoTiffException("Not 32-bit floats")
        if (h.compression != GeoTiffHeader.COMPRESSION_DEFLATE && h.compression != GeoTiffHeader.COMPRESSION_ADOBE_DEFLATE) {
            throw GeoTiffException("Unsupported compression ${h.compression}")
        }
        if (h.predictor != GeoTiffHeader.PREDICTOR_NONE && h.predictor != GeoTiffHeader.PREDICTOR_FLOAT) {
            throw GeoTiffException("Unsupported predictor ${h.predictor}")
        }
        val blocks = h.tilesAcross * h.tilesDown
        if (h.tileOffsets.size != blocks || h.tileByteCounts.size != blocks) throw GeoTiffException("Bad block tables")
        if (!(h.scaleX > 0 && h.scaleY > 0)) throw GeoTiffException("Bad pixel scale")
    }

    /** Valeur de la clé GTRasterType dans le répertoire des clés GeoTIFF ; PixelIsArea par défaut. */
    private fun rasterType(dir: LongArray): Int {
        if (dir.size < 4) return GeoTiffHeader.RASTER_PIXEL_IS_AREA
        val keys = dir[3].toInt()
        for (k in 0 until keys) {
            val base = 4 + 4 * k
            if (base + 3 >= dir.size) break
            // Location 0 : la valeur est dans l'entrée elle-même.
            if (dir[base].toInt() == GEO_KEY_RASTER_TYPE && dir[base + 1] == 0L) return dir[base + 3].toInt()
        }
        return GeoTiffHeader.RASTER_PIXEL_IS_AREA
    }

    private fun wrap(bytes: ByteArray): ByteBuffer {
        if (bytes.size < 8) throw GeoTiffException("Too short")
        val order = when {
            bytes[0] == 'I'.code.toByte() && bytes[1] == 'I'.code.toByte() -> ByteOrder.LITTLE_ENDIAN
            bytes[0] == 'M'.code.toByte() && bytes[1] == 'M'.code.toByte() -> ByteOrder.BIG_ENDIAN
            else -> throw GeoTiffException("Not a TIFF")
        }
        val buf = ByteBuffer.wrap(bytes).order(order)
        when (buf.getShort(2).toInt()) {
            42 -> Unit
            43 -> throw GeoTiffException("BigTIFF is not read")
            else -> throw GeoTiffException("Not a TIFF")
        }
        return buf
    }

    private fun entries(buf: ByteBuffer): List<Entry> {
        val ifd = buf.getInt(4).toLong().and(0xFFFFFFFFL)
        if (ifd + 2 > buf.limit()) throw GeoTiffException("IFD 0 outside the header bytes")
        val n = buf.getShort(ifd.toInt()).toInt() and 0xFFFF
        if (ifd + 2 + 12L * n > buf.limit()) throw GeoTiffException("IFD 0 outside the header bytes")
        return List(n) { i ->
            val p = ifd.toInt() + 2 + 12 * i
            Entry(
                tag = buf.getShort(p).toInt() and 0xFFFF,
                type = buf.getShort(p + 2).toInt() and 0xFFFF,
                count = buf.getInt(p + 4),
                valueOffsetPosition = p + 8,
            )
        }
    }

    private fun typeSize(type: Int): Int = when (type) {
        1, 2, 6, 7 -> 1
        3, 8 -> 2
        4, 9, 11 -> 4
        5, 10, 12 -> 8
        else -> 1
    }

    private fun valuePosition(buf: ByteBuffer, e: Entry): Int {
        val size = typeSize(e.type).toLong() * e.count
        if (size <= 4) return e.valueOffsetPosition
        val p = buf.getInt(e.valueOffsetPosition).toLong().and(0xFFFFFFFFL)
        if (p + size > buf.limit()) throw GeoTiffException("Tag ${e.tag} outside the header bytes")
        return p.toInt()
    }

    private fun readIntegers(buf: ByteBuffer, e: Entry): LongArray {
        val p = valuePosition(buf, e)
        return when (e.type) {
            TYPE_SHORT -> LongArray(e.count) { (buf.getShort(p + 2 * it).toInt() and 0xFFFF).toLong() }
            TYPE_LONG -> LongArray(e.count) { buf.getInt(p + 4 * it).toLong() and 0xFFFFFFFFL }
            else -> throw GeoTiffException("Tag ${e.tag}: integer type expected, got ${e.type}")
        }
    }

    private fun readDoubles(buf: ByteBuffer, e: Entry): DoubleArray {
        if (e.type != TYPE_DOUBLE) throw GeoTiffException("Tag ${e.tag}: double type expected, got ${e.type}")
        val p = valuePosition(buf, e)
        return DoubleArray(e.count) { buf.getDouble(p + 8 * it) }
    }
}

/** RIC-230 : décodage d'un bloc interne (DEFLATE, puis prédicteur s'il y en a un). */
internal object GeoTiffBlockDecoder {

    /** Les [header] `tileWidth × tileHeight` flottants du bloc, ligne par ligne. */
    fun decode(header: GeoTiffHeader, compressed: ByteArray): FloatArray {
        val w = header.tileWidth
        val h = header.tileHeight
        val raw = inflate(compressed, w * h * 4)
        val out = FloatArray(w * h)
        if (header.predictor == GeoTiffHeader.PREDICTOR_FLOAT) {
            val row = ByteArray(w * 4)
            for (r in 0 until h) {
                System.arraycopy(raw, r * w * 4, row, 0, w * 4)
                undoFloatingPointPredictor(row, w, out, r * w)
            }
        } else {
            val buf = ByteBuffer.wrap(raw).order(if (header.littleEndian) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
            for (i in out.indices) out[i] = buf.getFloat(4 * i)
        }
        return out
    }

    /**
     * Prédicteur 3 (note technique Adobe n° 3, « floating point predictor »), une ligne de [width]
     * flottants de 32 bits, un échantillon par pixel : 1. différences horizontales octet par octet
     * sur toute la ligne, défaites par somme cumulée modulo 256 ; 2. les octets sont rangés par
     * plans, l'octet de poids fort de tous les pixels d'abord : le flottant `k` est
     * `row[k], row[width + k], row[2 width + k], row[3 width + k]`, en gros-boutiste, quel que soit
     * l'ordre des octets du fichier. [row] est modifiée sur place.
     */
    fun undoFloatingPointPredictor(row: ByteArray, width: Int, out: FloatArray, outOffset: Int) {
        for (i in 1 until row.size) row[i] = (row[i] + row[i - 1]).toByte()
        for (k in 0 until width) {
            val bits = ((row[k].toInt() and 0xFF) shl 24) or
                ((row[width + k].toInt() and 0xFF) shl 16) or
                ((row[2 * width + k].toInt() and 0xFF) shl 8) or
                (row[3 * width + k].toInt() and 0xFF)
            out[outOffset + k] = java.lang.Float.intBitsToFloat(bits)
        }
    }

    private fun inflate(compressed: ByteArray, expected: Int): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(compressed)
            val out = ByteArray(expected)
            var n = 0
            while (n < expected) {
                val read = try {
                    inflater.inflate(out, n, expected - n)
                } catch (e: DataFormatException) {
                    throw GeoTiffException("Bad DEFLATE data: ${e.message}")
                }
                if (read == 0) {
                    if (inflater.finished() || inflater.needsInput()) break
                    if (inflater.needsDictionary()) throw GeoTiffException("DEFLATE dictionary required")
                }
                n += read
            }
            if (n != expected) throw GeoTiffException("Block inflated to $n bytes, $expected expected")
            return out
        } finally {
            inflater.end()
        }
    }
}
