package com.bivouac.app.data.elevation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * RIC-230 : lecteur Copernicus GLO-30 sur des tuiles synthétiques de 32 × 32 pixels (2 × 2 blocs de
 * 16), servies en mémoire. Coordonnées génériques ; la grille couvre un degré : pas de 1/32°.
 */
class CopernicusGlo30Test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val scale = 1.0 / 32

    private fun url(name: String) =
        "https://copernicus-dem-30m.s3.eu-central-1.amazonaws.com/Copernicus_DSM_COG_10_${name}_DEM/Copernicus_DSM_COG_10_${name}_DEM.tif"

    /** Un plan : 1000 + 3 par colonne + 5 par ligne, lignes comptées depuis 46° N, continu d'une tuile à l'autre. */
    private fun plane(column: Double, rowFrom46: Double) = 1000.0 + 3 * column + 5 * rowFrom46

    private val north = SyntheticGeoTiff.build(6.0, 46.0, scale) { c, r -> plane(c.toDouble(), r.toDouble()).toFloat() }
    private val south = SyntheticGeoTiff.build(6.0, 45.0, scale) { c, r -> plane(c.toDouble(), r + 32.0).toFloat() }
    private val nUrl = url("N45_00_E006_00")
    private val sUrl = url("N44_00_E006_00")

    private fun fetcher() = MemoryRangeFetcher(mapOf(nUrl to north.bytes, sUrl to south.bytes))

    private fun model(f: RangeFetcher) = CopernicusGlo30(tmp.root, f, Dispatchers.Unconfined)

    private fun lon(column: Double) = 6.0 + column * scale

    private fun lat(rowFrom46: Double) = 46.0 - rowFrom46 * scale

    private fun blockRequests(f: MemoryRangeFetcher, url: String) = f.requests.filter { it.first == url && it.second != 0L }

    @Test
    fun headerTagsAreRead() {
        val h = GeoTiffParser.parse(north.bytes)
        assertEquals(32, h.width)
        assertEquals(32, h.height)
        assertEquals(16, h.tileWidth)
        assertEquals(16, h.tileHeight)
        assertEquals(8, h.compression)
        assertEquals(3, h.predictor)
        assertEquals(32, h.bitsPerSample)
        assertEquals(3, h.sampleFormat)
        assertEquals(scale, h.scaleX, 0.0)
        assertEquals(6.0, h.tieX, 0.0)
        assertEquals(46.0, h.tieY, 0.0)
        assertEquals(GeoTiffHeader.RASTER_PIXEL_IS_POINT, h.rasterType)
        assertArrayEquals(north.blockOffsets, h.tileOffsets)
        assertArrayEquals(north.blockCounts, h.tileByteCounts)
        assertEquals("bloc en bas à droite", 3, h.blockIndex(h.columnOf(lon(20.0)).toInt(), h.rowOf(lat(17.0)).toInt()))
    }

    @Test
    fun aPlaneIsReproducedExactlyAndOnlyTheCrossedBlockIsRequested() = runBlocking {
        val f = fetcher()
        val m = model(f)
        assertEquals(plane(3.2, 3.7), m.elevationAt(lat(3.7), lon(3.2))!!, 1e-6)
        assertEquals("en-tête puis un bloc", 2, f.requests.size)
        val block = blockRequests(f, nUrl).single()
        assertEquals(north.blockOffsets[0], block.second)
        assertEquals(north.blockOffsets[0] + north.blockCounts[0] - 1, block.third)

        // Bloc en bas à droite : un seul bloc de plus, le bon.
        assertEquals(plane(20.4, 17.9), m.elevationAt(lat(17.9), lon(20.4))!!, 1e-6)
        assertEquals(north.blockOffsets[3], blockRequests(f, nUrl).last().second)
        assertEquals(3, f.requests.size)
    }

    @Test
    fun bilinearAcrossTwoBlocksAndTwoTiles() = runBlocking {
        val f = fetcher()
        val m = model(f)
        // Entre les colonnes 15 et 16 : blocs 0 et 1.
        assertEquals(plane(15.5, 4.25), m.elevationAt(lat(4.25), lon(15.5))!!, 1e-6)
        assertEquals(listOf(north.blockOffsets[0], north.blockOffsets[1]), blockRequests(f, nUrl).map { it.second })
        // Entre la dernière ligne de N45 (45,03125°) et la première de N44 (45°) : deux tuiles.
        assertEquals(plane(3.25, 31.5), m.elevationAt(lat(31.5), lon(3.25))!!, 1e-6)
        assertEquals(north.blockOffsets[2], blockRequests(f, nUrl).last().second)
        assertEquals(listOf(south.blockOffsets[0]), blockRequests(f, sUrl).map { it.second })
    }

    @Test
    fun secondReadIsServedByTheCacheInMemoryThenOnDisk() = runBlocking {
        val f = fetcher()
        val first = model(f)
        first.elevationAt(lat(3.7), lon(3.2))
        val n = f.requests.size
        assertEquals(plane(5.1, 2.3), first.elevationAt(lat(2.3), lon(5.1))!!, 1e-6)
        assertEquals("même bloc en mémoire", n, f.requests.size)

        val reopened = model(f)
        assertEquals(plane(3.2, 3.7), reopened.elevationAt(lat(3.7), lon(3.2))!!, 1e-6)
        assertEquals("en-tête et bloc relus sur le disque", n, f.requests.size)
    }

    @Test
    fun anAbsentTileIsSeaLevelAndIsRemembered() = runBlocking {
        val f = fetcher()
        val m = model(f)
        assertEquals(0.0, m.elevationAt(10.5, -20.5)!!, 0.0)
        assertEquals(1, f.requests.size)
        assertEquals(0.0, m.elevationAt(10.6, -20.4)!!, 0.0)
        assertEquals(0.0, model(f).elevationAt(10.6, -20.4)!!, 0.0)
        assertEquals("marqueur sur le disque : aucune nouvelle requête", 1, f.requests.size)
    }

    @Test
    fun anyOtherErrorGivesNullAndIsNotRemembered() = runBlocking {
        val f = fetcher()
        val m = model(f)
        f.failNextWith = 503
        assertNull(m.elevationAt(lat(3.7), lon(3.2)))
        assertEquals(1, f.requests.size)
        assertEquals("nouvel essai à la lecture suivante", plane(3.2, 3.7), m.elevationAt(lat(3.7), lon(3.2))!!, 1e-6)

        val g = fetcher()
        val n = model(g)
        n.elevationAt(lat(3.7), lon(3.2))
        g.failNextWith = 500
        val batch = n.elevationsAt(listOf(GeoPosition(lat(20.0), lon(20.0)), GeoPosition(lat(3.0), lon(3.0))))
        assertEquals("au premier échec, le reste du lot rend null", listOf<Double?>(null, null), batch)
        assertEquals(plane(20.0, 20.0), n.elevationAt(lat(20.0), lon(20.0))!!, 1e-6)
    }

    @Test
    fun aThrowingFetcherGivesNull() = runBlocking {
        val m = model { _, _, _ -> throw java.io.IOException("offline") }
        assertNull(m.elevationAt(lat(3.7), lon(3.2)))
    }

    @Test
    fun floatingPointPredictorIsUndoneOnAHandComputedRow() {
        // 1.0f = 3F 80 00 00, 2.0f = 40 00 00 00. Plans : [3F 40] [80 00] [00 00] [00 00],
        // soit 3F 40 80 00 00 00 00 00 ; différences octet par octet : 3F 01 40 80 00 00 00 00.
        val row = byteArrayOf(0x3F, 0x01, 0x40, 0x80.toByte(), 0, 0, 0, 0)
        val out = FloatArray(2)
        GeoTiffBlockDecoder.undoFloatingPointPredictor(row, 2, out, 0)
        assertEquals(1.0f, out[0], 0f)
        assertEquals(2.0f, out[1], 0f)
    }
}
