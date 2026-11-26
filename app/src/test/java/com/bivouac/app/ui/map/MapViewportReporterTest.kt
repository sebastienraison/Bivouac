package com.bivouac.app.ui.map

import com.bivouac.app.data.prefs.SavedMapPosition
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class MapViewportReporterTest {
    private val base = SavedMapPosition(46.6, 2.4, 6.0)

    @Test
    fun `avant la premiere mise en page, jamais deplacee`() {
        val r = MapViewportReporter()
        r.onViewChanged(SavedMapPosition(10.0, 10.0, 8.0))
        assertFalse(r.moved)
    }

    @Test
    fun `vue identique a la reference, non deplacee`() {
        val r = MapViewportReporter()
        r.onFirstLayout(base)
        r.onViewChanged(base.copy())
        assertFalse(r.moved)
    }

    @Test
    fun `glissement ou zoom, deplacee`() {
        val r = MapViewportReporter()
        r.onFirstLayout(base)
        r.onViewChanged(base.copy(latitude = 46.7))
        assertTrue(r.moved)
        r.onFirstLayout(base)
        assertFalse(r.moved)
        r.onViewChanged(base.copy(zoom = 7.0))
        assertTrue(r.moved)
    }
}
