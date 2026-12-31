package org.cleantv.launcher

import org.junit.Assert.*
import org.junit.Test

class ShelfTest {
    private val ids = listOf("a", "b", "c", "d", "e")
    private val shelf = Shelf.read(ids, listOf("e", "gone", "e"), null, setOf("b", "gone"), 3)

    @Test fun mergePreservesOrderAndDropsUninstalled() {
        assertEquals(listOf("e", "a", "b", "c", "d"), shelf.order)
        assertEquals(setOf("b"), shelf.hidden)
        assertEquals(listOf("e", "a", "c"), shelf.favourites)
    }

    @Test fun emptyFavouritesStayEmptyAndCanBeRepopulated() {
        val empty = Shelf.read(ids, ids, emptyList(), emptySet(), 3)
        assertTrue(empty.favourites.isEmpty())
        assertEquals(listOf("b"), empty.toggle("b").favourites)
        assertEquals(empty, empty.toggle("b").toggle("b"))
        assertEquals(empty, empty.toggle("missing"))
    }

    @Test fun hiddenEntriesAreSkippedInBothDirections() {
        assertEquals(listOf("e", "c", "a", "d"), shelf.move(false, "a", 1).visible(false))
        assertEquals(listOf("e", "c", "a", "d"), shelf.move(false, "c", -1).visible(false))
        assertEquals(listOf("a", "c", "d", "e"), shelf.move(false, "e", 3).visible(false))
        assertEquals(shelf, shelf.move(false, "d", 1))
        assertEquals(shelf, shelf.move(false, "b", 1))
    }

    @Test fun reorderingFavouritesLeavesGridAlone() {
        val edited = shelf.move(true, "e", 2)
        assertEquals(listOf("a", "c", "e"), edited.favourites)
        assertEquals(shelf.order, edited.order)
        assertEquals(listOf("a", "e"), edited.copy(hidden = setOf("c")).visible(true))
    }

    @Test fun imageDecoderStaysWithinBudget() {
        for ((w,h) in listOf(1280 to 720, 2048 to 2048, 3840 to 2160, 90000 to 90000, Int.MAX_VALUE to 5)) {
            val sample = sampleSize(w, h)
            assertEquals(0, sample and (sample - 1))
            assertTrue(w / sample <= 2048 && h / sample <= 2048)
            assertTrue(w.toLong() * h / sample / sample <= 1_500_000)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidDimensionsRejected() {
        sampleSize(-1, 200)
    }
}
