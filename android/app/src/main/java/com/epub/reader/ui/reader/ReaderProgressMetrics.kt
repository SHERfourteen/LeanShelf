// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

/** Pure reading-progress math (0f..1f) shared by bottom panel, status row and TOC. */
internal fun chapterOffsetInBlocks(blockLengths: List<Int>, block: Int, charOffset: Int): Int {
    if (blockLengths.isEmpty()) return 0
    val safeBlock = block.coerceIn(0, blockLengths.size - 1)
    var sum = 0
    for (i in 0 until safeBlock) sum += blockLengths[i]
    return sum + charOffset.coerceIn(0, blockLengths[safeBlock])
}

internal fun currentChapterFraction(blockLengths: List<Int>, block: Int, charOffset: Int): Float {
    val total = blockLengths.sum()
    if (total <= 0) return 0f
    return (chapterOffsetInBlocks(blockLengths, block, charOffset).toFloat() / total).coerceIn(0f, 1f)
}

internal fun overallProgressFraction(chapterLengths: List<Int>, chapter: Int, offsetInChapter: Int): Float {
    val total = chapterLengths.sum()
    if (total <= 0) return 0f
    val safeChapter = chapter.coerceIn(0, chapterLengths.size)
    var before = 0
    for (i in 0 until safeChapter) before += chapterLengths[i]
    val chapterCap = if (safeChapter < chapterLengths.size) chapterLengths[safeChapter] else 0
    val inChapter = offsetInChapter.coerceIn(0, chapterCap)
    return ((before + inChapter).toFloat() / total).coerceIn(0f, 1f)
}

internal fun tocChapterFractions(chapterCount: Int, currentChapter: Int, currentFraction: Float): List<Float> =
    List(chapterCount) { c ->
        when {
            c < currentChapter -> 1f
            c > currentChapter -> 0f
            else -> currentFraction.coerceIn(0f, 1f)
        }
    }
