package com.bivouac.app.data.elevation

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater

/**
 * RIC-230 : tuile GeoTIFF synthétique pour les tests du lecteur : TIFF classique petit-boutiste,
 * flottants 32 bits, DEFLATE, prédicteur 3, PixelIsPoint, [blocksAcross] × [blocksDown] blocs de
 * [block] × [block]. [value] donne l'altitude du pixel (colonne, ligne). Coordonnées génériques.
 */
internal object SyntheticGeoTiff {

    class Built(val bytes: ByteArray, val blockOffsets: LongArray, val blockCounts: LongArray)

    fun build(
        tieLongitude: Double,
        tieLatitude: Double,
        scale: Double,
        block: Int = 16,
        blocksAcross: Int = 2,
        blocksDown: Int = 2,
        value: (column: Int, row: Int) -> Float,
    ): Built {
        val width = block * blocksAcross
        val height = block * blocksDown
        val compressed = ArrayList<ByteArray>()
        for (by in 0 until blocksDown) {
            for (bx in 0 until blocksAcross) {
                val values = FloatArray(block * block) { i -> value(bx * block + i % block, by * block + i / block) }
                compressed += encodeBlock(values, block, block)
            }
        }
        val n = compressed.size
        // Entrées de l'IFD : (tag, type, count, valeurs) ; les valeurs de plus de 4 octets sont déportées.
        class E(val tag: Int, val type: Int, val count: Int, val data: ByteArray)
        fun shorts(vararg v: Int) = ByteBuffer.allocate(2 * v.size).order(ByteOrder.LITTLE_ENDIAN).apply { v.forEach { putShort(it.toShort()) } }.array()
        fun longs(v: LongArray) = ByteBuffer.allocate(4 * v.size).order(ByteOrder.LITTLE_ENDIAN).apply { v.forEach { putInt(it.toInt()) } }.array()
        fun doubles(vararg v: Double) = ByteBuffer.allocate(8 * v.size).order(ByteOrder.LITTLE_ENDIAN).apply { v.forEach { putDouble(it) } }.array()

        val placeholder = LongArray(n)
        val entries = mutableListOf(
            E(256, 3, 1, shorts(width)),
            E(257, 3, 1, shorts(height)),
            E(258, 3, 1, shorts(32)),
            E(259, 3, 1, shorts(8)),
            E(277, 3, 1, shorts(1)),
            E(317, 3, 1, shorts(3)),
            E(322, 3, 1, shorts(block)),
            E(323, 3, 1, shorts(block)),
            E(324, 4, n, longs(placeholder)),
            E(325, 4, n, longs(compressed.map { it.size.toLong() }.toLongArray())),
            E(339, 3, 1, shorts(3)),
            E(33550, 12, 3, doubles(scale, scale, 0.0)),
            E(33922, 12, 6, doubles(0.0, 0.0, 0.0, tieLongitude, tieLatitude, 0.0)),
            E(34735, 3, 8, shorts(1, 1, 0, 1, 1025, 0, 1, 2)),
        )
        val ifdOffset = 8
        val ifdSize = 2 + 12 * entries.size + 4
        var dataOffset = ifdOffset + ifdSize
        val deported = entries.map { e ->
            if (e.data.size > 4) dataOffset.also { dataOffset += e.data.size } else -1
        }
        val blockOffsets = LongArray(n)
        var cursor = dataOffset.toLong()
        for (i in 0 until n) {
            blockOffsets[i] = cursor
            cursor += compressed[i].size
        }
        val offsetsEntry = entries.indexOfFirst { it.tag == 324 }
        entries[offsetsEntry] = E(324, 4, n, longs(blockOffsets))

        val buf = ByteBuffer.allocate(cursor.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('I'.code.toByte()).put('I'.code.toByte()).putShort(42).putInt(ifdOffset)
        buf.position(ifdOffset)
        buf.putShort(entries.size.toShort())
        entries.forEachIndexed { i, e ->
            buf.putShort(e.tag.toShort()).putShort(e.type.toShort()).putInt(e.count)
            if (deported[i] >= 0) {
                buf.putInt(deported[i])
            } else {
                val inline = ByteArray(4)
                System.arraycopy(e.data, 0, inline, 0, e.data.size)
                buf.put(inline)
            }
        }
        buf.putInt(0)
        entries.forEachIndexed { i, e -> if (deported[i] >= 0) { buf.position(deported[i]); buf.put(e.data) } }
        compressed.forEachIndexed { i, c -> buf.position(blockOffsets[i].toInt()); buf.put(c) }
        return Built(buf.array(), blockOffsets, compressed.map { it.size.toLong() }.toLongArray())
    }

    /** L'inverse du décodeur : prédicteur 3 (plans d'octets, poids fort d'abord, puis différences), puis DEFLATE. */
    fun encodeBlock(values: FloatArray, width: Int, height: Int): ByteArray {
        val raw = ByteArray(width * height * 4)
        for (r in 0 until height) {
            val row = ByteArray(width * 4)
            for (k in 0 until width) {
                val bits = java.lang.Float.floatToRawIntBits(values[r * width + k])
                row[k] = (bits ushr 24).toByte()
                row[width + k] = (bits ushr 16).toByte()
                row[2 * width + k] = (bits ushr 8).toByte()
                row[3 * width + k] = bits.toByte()
            }
            for (i in row.size - 1 downTo 1) row[i] = (row[i] - row[i - 1]).toByte()
            System.arraycopy(row, 0, raw, r * width * 4, row.size)
        }
        val deflater = Deflater()
        deflater.setInput(raw)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(4096)
        while (!deflater.finished()) out.write(chunk, 0, deflater.deflate(chunk))
        deflater.end()
        return out.toByteArray()
    }
}

/** RIC-230 : [RangeFetcher] en mémoire, qui honore les plages et compte les requêtes. 404 pour une URL inconnue. */
internal class MemoryRangeFetcher(private val files: Map<String, ByteArray>) : RangeFetcher {
    val requests = mutableListOf<Triple<String, Long, Long>>()

    /** Code imposé à la prochaine requête (puis remis à null) : simule une panne. */
    var failNextWith: Int? = null

    override suspend fun fetch(url: String, first: Long, last: Long): RangeResponse {
        requests += Triple(url, first, last)
        failNextWith?.let {
            failNextWith = null
            return RangeResponse(it, ByteArray(0))
        }
        val file = files[url] ?: return RangeResponse(404, ByteArray(0))
        val end = minOf(last, file.size - 1L)
        return RangeResponse(206, file.copyOfRange(first.toInt(), end.toInt() + 1))
    }
}
