package com.bivouac.app.ui.route

import com.bivouac.app.data.prefs.SavedMapPosition
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class CreationOpeningTest {
    private val bank = SavedMapPosition(43.1, 2.5, 11.0)
    private val last = SavedMapPosition(45.0, 6.0, 9.0)

    @Test
    fun `banque deplacee, la creation s'ouvre sur la vue de la banque`() {
        assertEquals(bank, creationOpeningPosition(bank, bankMoved = true, lastCreation = last))
    }

    @Test
    fun `banque deplacee au premier usage, la vue de la banque aussi`() {
        assertEquals(bank, creationOpeningPosition(bank, bankMoved = true, lastCreation = null))
    }

    @Test
    fun `banque non deplacee, la derniere position de creation Q48`() {
        assertEquals(last, creationOpeningPosition(bank, bankMoved = false, lastCreation = last))
    }

    @Test
    fun `pas de carte, la derniere position de creation`() {
        assertEquals(last, creationOpeningPosition(null, bankMoved = false, lastCreation = last))
        assertEquals(last, creationOpeningPosition(null, bankMoved = true, lastCreation = last))
    }

    @Test
    fun `premier usage sans derniere position et banque intacte, rien, cadrage par defaut`() {
        assertNull(creationOpeningPosition(bank, bankMoved = false, lastCreation = null))
        assertNull(creationOpeningPosition(null, bankMoved = false, lastCreation = null))
    }
}
