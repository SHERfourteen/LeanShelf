package com.zhongbai233.epub.reader.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryCoverDecodeTest {
    @Test
    fun sampleSizeStaysOneWhenCoverFitsTarget() {
        assertEquals(1, coverSampleSize(385, 578, 385, 578))
        assertEquals(1, coverSampleSize(300, 450, 385, 578))
        assertEquals(1, coverSampleSize(120, 180, 385, 578))
    }

    @Test
    fun sampleSizeHalvesUntilBothDimensionsFit() {
        assertEquals(2, coverSampleSize(1200, 1800, 385, 578))
        assertEquals(4, coverSampleSize(2400, 3600, 385, 578))
        // Both dimensions must satisfy the target; width is the limiting side here.
        assertEquals(2, coverSampleSize(1000, 3000, 385, 578))
        // Height is the limiting side here.
        assertEquals(2, coverSampleSize(3000, 1300, 385, 578))
        assertEquals(1, coverSampleSize(3000, 1000, 385, 578))
    }

    @Test
    fun sampleSizeHandlesInvalidBounds() {
        assertEquals(1, coverSampleSize(0, 1800, 385, 578))
        assertEquals(1, coverSampleSize(1200, 0, 385, 578))
        assertEquals(1, coverSampleSize(-1, 1800, 385, 578))
        assertEquals(1, coverSampleSize(1200, 1800, 0, 578))
        assertEquals(1, coverSampleSize(1200, 1800, 385, -1))
    }
}
