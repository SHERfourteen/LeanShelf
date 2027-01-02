// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookCoverTypographyTest {
    @Test
    fun normalCoverWidthUsesNoticeablyLargerTitleFont() {
        val font = coverTitleFontSp(120f, titleLength = 8)
        assertTrue("expected 19..23sp but got $font", font in 19f..23f)
        assertTrue(font > 16f)
    }

    @Test
    fun longTitlesAreScaledDownButStayLegible() {
        val short = coverTitleFontSp(110f, titleLength = 4)
        val long = coverTitleFontSp(110f, titleLength = 48)
        assertTrue(long <= short)
        assertTrue("expected >= 16sp but got $long", long >= 16f)
    }

    @Test
    fun narrowAndWideCoversClampToBounds() {
        assertEquals(17f, coverTitleFontSp(24f, titleLength = 3), 0.001f)
        assertEquals(26f, coverTitleFontSp(400f, titleLength = 3), 0.001f)
    }

    @Test
    fun emptyTitleAndExtremeLengthsAreSafe() {
        listOf(
            coverTitleFontSp(0f, 0),
            coverTitleFontSp(-10f, 0),
            coverTitleFontSp(110f, 0),
            coverTitleFontSp(110f, 20_000),
        ).forEach { font ->
            assertTrue(font >= 16f && font <= 26f)
        }
    }
}
