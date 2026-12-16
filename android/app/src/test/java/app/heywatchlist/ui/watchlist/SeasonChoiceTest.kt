package app.heywatchlist.ui.watchlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonChoiceTest {
    @Test
    fun `une entrée sans saisons ouvre tout coché`() {
        assertEquals(setOf(1, 2, 3), initialSeasons(null, listOf(1, 2, 3)))
    }

    @Test
    fun `une entrée garde ses saisons`() {
        assertEquals(setOf(2), initialSeasons(listOf(2), listOf(1, 2, 3)))
    }

    @Test
    fun `tout cocher coche tout ce qui manque`() {
        assertEquals(setOf(1, 2), toggleAll(setOf(1), listOf(1, 2)))
        assertEquals(setOf(1, 2), toggleAll(emptySet(), listOf(1, 2)))
    }

    @Test
    fun `tout décocher quand tout est coché`() {
        assertEquals(emptySet<Int>(), toggleAll(setOf(1, 2), listOf(1, 2)))
    }

    @Test
    fun `tout coché seulement s'il y a des saisons`() {
        assertTrue(allChosen(setOf(1, 2), listOf(1, 2)))
        assertFalse(allChosen(setOf(1), listOf(1, 2)))
        assertFalse(allChosen(emptySet(), emptyList()))
    }
}
