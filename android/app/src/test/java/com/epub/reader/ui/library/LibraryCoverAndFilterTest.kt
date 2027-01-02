// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryCoverAndFilterTest {
    @Test
    fun paletteIndexIsStableInBoundsAndCoversEveryBucket() {
        val titles = (0 until 120).map { "Book title number $it 書名" }
        assertEquals(6, GENERATED_COVER_PALETTE_COUNT)
        titles.forEach { title ->
            val index = coverPaletteIndex(title)
            assertTrue(index in 0 until GENERATED_COVER_PALETTE_COUNT)
            repeat(20) { assertEquals(index, coverPaletteIndex(title)) }
        }
        assertEquals(GENERATED_COVER_PALETTE_COUNT, titles.map(::coverPaletteIndex).toSet().size)
        // Int.MIN_VALUE must not overflow on absolute-value handling; 0x7fffffff masking maps it to 0.
        assertEquals(Int.MIN_VALUE, "polygenelubricants".hashCode())
        assertEquals(0, coverPaletteIndex("polygenelubricants"))
        assertEquals(("zzzzzzzzzzzzzzzz".hashCode() and 0x7fffffff) % GENERATED_COVER_PALETTE_COUNT, coverPaletteIndex("zzzzzzzzzzzzzzzz"))
    }

    @Test
    fun emptyAndVeryLongTitlesAreSafe() {
        listOf("", " ", "\u0000", "😀📚".repeat(20), "x".repeat(20_000)).forEach { title ->
            assertTrue(coverPaletteIndex(title) in 0 until GENERATED_COVER_PALETTE_COUNT)
        }
    }

    @Test
    fun filterSelectionCountsAndClearsIndividualDimensions() {
        val empty = LibraryFilterSelection()
        assertEquals(0, empty.activeCount)
        assertFalse(empty.isActive)

        val full = LibraryFilterSelection(category = "", author = "a1", tag = "t1", status = "reading", shelf = "s1")
        assertEquals(5, full.activeCount)
        assertTrue(full.isActive)

        val withoutCategory = full.without(LibraryFilterDimension.Category)
        assertEquals(4, withoutCategory.activeCount)
        assertEquals(null, withoutCategory.category)
        assertEquals("a1", withoutCategory.author)

        val cleared = withoutCategory
            .without(LibraryFilterDimension.Author)
            .without(LibraryFilterDimension.Tag)
            .without(LibraryFilterDimension.Status)
            .without(LibraryFilterDimension.Shelf)
        assertEquals(LibraryFilterSelection(), cleared)
        assertFalse(cleared.isActive)
    }
}
