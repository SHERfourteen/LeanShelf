package com.zhongbai233.epub.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderProgressMetricsTest {
    @Test fun overallProgressUsesCharacterPositionNotJustChapterIndex() {
        val chapterLengths = listOf(1000, 1000, 1000)
        assertEquals(0f, overallProgressFraction(chapterLengths, 0, 0), 0.0001f)
        assertEquals(0.5f, overallProgressFraction(chapterLengths, 1, 500), 0.0001f)
        assertEquals(1f, overallProgressFraction(chapterLengths, 3, 500), 0.0001f)
        assertEquals(0f, overallProgressFraction(emptyList(), 0, 0), 0.0001f)
    }

    @Test fun chapterOffsetAndFractionClampToChapterBounds() {
        val blocks = listOf(100, 200, 100)
        assertEquals(120, chapterOffsetInBlocks(blocks, 1, 20))
        assertEquals(400, chapterOffsetInBlocks(blocks, 5, 999))
        assertEquals(0, chapterOffsetInBlocks(blocks, -2, -10))
        assertEquals(0.25f, currentChapterFraction(blocks, 1, 0), 0.0001f)
        assertEquals(0.75f, currentChapterFraction(blocks, 2, 0), 0.0001f)
    }

    @Test fun tocFractionsMarkPastCurrentAndFutureChapters() {
        assertEquals(listOf(1f, 0.25f, 0f), tocChapterFractions(3, 1, 0.25f))
        assertEquals(listOf(0.6f, 0f, 0f), tocChapterFractions(3, 0, 0.6f))
    }
}
