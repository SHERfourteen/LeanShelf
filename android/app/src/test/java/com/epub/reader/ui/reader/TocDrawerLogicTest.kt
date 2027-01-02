package com.zhongbai233.epub.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class TocDrawerLogicTest {
    @Test fun chapterPrefixSplitsFromTitle() {
        assertEquals("第12章" to "血祭血神", splitChapterPrefix("第12章 血祭血神"))
        assertEquals("第 3 章" to "新的女奴", splitChapterPrefix("第 3 章  新的女奴"))
        assertEquals("Chapter 4" to "The Cave", splitChapterPrefix("Chapter 4: The Cave".replace(':', ' ')))
        assertEquals("" to "序章", splitChapterPrefix("序章"))
        assertEquals("" to "没有编号的标题", splitChapterPrefix("没有编号的标题"))
    }
}
