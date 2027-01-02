// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

internal const val GENERATED_COVER_PALETTE_COUNT = 6

internal fun coverPaletteIndex(title: String): Int =
    (title.hashCode() and 0x7fffffff) % GENERATED_COVER_PALETTE_COUNT

internal enum class LibraryFilterDimension { Category, Author, Tag, Status, Shelf }

internal data class LibraryFilterSelection(
    val category: String? = null,
    val author: String? = null,
    val tag: String? = null,
    val status: String? = null,
    val shelf: String? = null,
) {
    val activeCount: Int
        get() = listOfNotNull(category, author, tag, status, shelf).size
    val isActive: Boolean
        get() = activeCount > 0

    fun without(dimension: LibraryFilterDimension): LibraryFilterSelection = when (dimension) {
        LibraryFilterDimension.Category -> copy(category = null)
        LibraryFilterDimension.Author -> copy(author = null)
        LibraryFilterDimension.Tag -> copy(tag = null)
        LibraryFilterDimension.Status -> copy(status = null)
        LibraryFilterDimension.Shelf -> copy(shelf = null)
    }
}
