// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

/**
 * Immutable length list that lazily caches prefix sums next to the raw lengths.
 *
 * Progress callers remember the lists returned by `chapterBlockLengths` /
 * `chapterLengthsForProgress` across recompositions, so the prefix array is built
 * once and every offset / fraction query becomes O(1) instead of re-summing the
 * list on each frame. The cache lives on the list instance (no global map), so it
 * is collected together with the remembered list. Element semantics match a plain
 * `List<Int>` exactly.
 */
internal class PrefixSummedLengths(private val lengths: List<Int>) : AbstractList<Int>(), RandomAccess {
    private val prefix: IntArray by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val sums = IntArray(lengths.size + 1)
        var acc = 0
        for (i in lengths.indices) {
            acc += lengths[i]
            sums[i + 1] = acc
        }
        sums
    }

    override val size: Int get() = lengths.size

    override fun get(index: Int): Int = lengths[index]

    /** Sum of the first [count] lengths, clamped to `0..size`. */
    fun prefixSum(count: Int): Int = prefix[count.coerceIn(0, lengths.size)]

    fun totalLength(): Int = prefix[lengths.size]

    /** Same semantics as [chapterOffsetInBlocks], computed in O(1). */
    fun offsetInBlocks(block: Int, charOffset: Int): Int {
        if (lengths.isEmpty()) return 0
        val safeBlock = block.coerceIn(0, lengths.size - 1)
        return prefix[safeBlock] + charOffset.coerceIn(0, lengths[safeBlock])
    }
}

/** Pure reading-progress math (0f..1f) shared by bottom panel, status row and TOC. */
internal fun chapterOffsetInBlocks(blockLengths: List<Int>, block: Int, charOffset: Int): Int {
    if (blockLengths is PrefixSummedLengths) return blockLengths.offsetInBlocks(block, charOffset)
    if (blockLengths.isEmpty()) return 0
    val safeBlock = block.coerceIn(0, blockLengths.size - 1)
    var sum = 0
    for (i in 0 until safeBlock) sum += blockLengths[i]
    return sum + charOffset.coerceIn(0, blockLengths[safeBlock])
}

internal fun currentChapterFraction(blockLengths: List<Int>, block: Int, charOffset: Int): Float {
    val total = if (blockLengths is PrefixSummedLengths) blockLengths.totalLength() else blockLengths.sum()
    if (total <= 0) return 0f
    return (chapterOffsetInBlocks(blockLengths, block, charOffset).toFloat() / total).coerceIn(0f, 1f)
}

internal fun overallProgressFraction(chapterLengths: List<Int>, chapter: Int, offsetInChapter: Int): Float {
    val prefixed = chapterLengths as? PrefixSummedLengths
    val total = prefixed?.totalLength() ?: chapterLengths.sum()
    if (total <= 0) return 0f
    val safeChapter = chapter.coerceIn(0, chapterLengths.size)
    val before = prefixed?.prefixSum(safeChapter) ?: run {
        var sum = 0
        for (i in 0 until safeChapter) sum += chapterLengths[i]
        sum
    }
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
