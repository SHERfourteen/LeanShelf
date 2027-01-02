// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import com.zhongbai233.epub.reader.model.Chapter
import com.zhongbai233.epub.reader.model.EpubBook
import com.zhongbai233.epub.reader.model.LazyChapterList
import com.zhongbai233.epub.reader.model.readerSourceText

/**
 * Chapter char lengths for whole-book progress without decoding lazy chapters.
 * Returns a [PrefixSummedLengths] so [overallProgressFraction] can query prefix
 * sums in O(1) per recomposition.
 */
internal fun chapterLengthsForProgress(book: EpubBook): List<Int> {
    val chapters = book.chapters
    if (book.chapterCharLengths.size == chapters.size) return PrefixSummedLengths(book.chapterCharLengths)
    if (chapters !is LazyChapterList) {
        return PrefixSummedLengths(chapters.map { ch -> ch.blocks.sumOf { readerSourceText(it).length } })
    }
    return PrefixSummedLengths(List(chapters.size) { 0 })
}

/**
 * Block lengths of the already-loaded, on-screen chapter only.
 * Returns a [PrefixSummedLengths] carrying a lazily built prefix sum so
 * [chapterProgressOffset] / [currentChapterFractionFromLengths] are O(1).
 */
internal fun chapterBlockLengths(chapter: Chapter?): List<Int> =
    PrefixSummedLengths(chapter?.blocks?.map { readerSourceText(it).length }.orEmpty())

/** Offset in UTF-16 chars within the current chapter, clamped to metadata chapter length. */
internal fun chapterProgressOffset(
    blockLengths: List<Int>,
    chapterLength: Int,
    block: Int,
    charOffset: Int,
): Int {
    val cap = chapterLength.coerceAtLeast(0)
    if (blockLengths.isEmpty()) return charOffset.coerceIn(0, cap)
    return chapterOffsetInBlocks(blockLengths, block, charOffset).coerceIn(0, cap)
}

internal fun currentChapterFractionFromLengths(
    blockLengths: List<Int>,
    chapterLength: Int,
    block: Int,
    charOffset: Int,
): Float {
    if (chapterLength <= 0) return 0f
    return chapterProgressOffset(blockLengths, chapterLength, block, charOffset).toFloat() / chapterLength
}
