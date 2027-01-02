// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import com.zhongbai233.epub.reader.model.Chapter
import com.zhongbai233.epub.reader.model.ContentBlock
import com.zhongbai233.epub.reader.model.EpubBook
import com.zhongbai233.epub.reader.model.LazyChapterList
import com.zhongbai233.epub.reader.model.TextSpan
import com.zhongbai233.epub.reader.viewmodel.ReadingLayout
import org.junit.Assert.*
import org.junit.Test

class ReaderOverlayAndChapterLengthTest {
    private fun paragraph(vararg texts: String) = ContentBlock.Paragraph(texts.map { TextSpan(it) })

    @Test fun metadataChapterLengthsNeverDecodeLazyChapters() {
        var decodes = 0
        val lazy = LazyChapterList(500) { index ->
            decodes++
            Chapter("Chapter $index", listOf(paragraph("abcdef")))
        }
        val book = EpubBook("t", lazy, emptyList(), chapterCharLengths = List(500) { 1200 })
        val lengths = chapterLengthsForProgress(book)
        assertEquals(500, lengths.size)
        assertEquals(1200, lengths[499])
        assertEquals(0, decodes)
        assertEquals(0, lazy.residentCount)
        val offset = chapterProgressOffset(listOf(400, 800), lengths[1], 1, 20)
        assertEquals(420, offset)
        assertEquals(0.0027f, overallProgressFraction(lengths, 1, offset), 0.000001f)
    }

    @Test fun plainListFallbackSumsSourceTextWithoutSeparatorsAndIgnoresNonTextBlocks() {
        val chapters = listOf(
            Chapter("a", listOf(paragraph("ab", "cd"), ContentBlock.Image("data"))),
            Chapter("b", listOf(
                ContentBlock.Heading(1, listOf(TextSpan("xy"), TextSpan("z"))),
                ContentBlock.Separator,
                ContentBlock.BlankLine,
            )),
        )
        val book = EpubBook("t", chapters, emptyList())
        assertEquals(listOf(4, 3), chapterLengthsForProgress(book))
    }

    @Test fun lazyWithoutMetadataDegradesToZeroLengthsWithoutDecoding() {
        var decodes = 0
        val lazy = LazyChapterList(500) { decodes++; Chapter("t", listOf(paragraph("abc"))) }
        val book = EpubBook("t", lazy, emptyList())
        val lengths = chapterLengthsForProgress(book)
        assertEquals(500, lengths.size)
        assertTrue(lengths.all { it == 0 })
        assertEquals(0, decodes)
        assertEquals(0f, overallProgressFraction(lengths, 12, 20), 0f)
    }

    @Test fun chapterProgressOffsetUsesLoadedChapterBlocksAndClampsToMetadataLength() {
        assertEquals(140, chapterProgressOffset(listOf(100, 200), 250, 1, 40))
        assertEquals(120, chapterProgressOffset(listOf(100, 200), 120, 1, 40))
        assertEquals(50, chapterProgressOffset(emptyList(), 300, 5, 50))
        assertEquals(300, chapterProgressOffset(emptyList(), 300, 5, 500))
        assertEquals(0.4f, currentChapterFractionFromLengths(listOf(100, 200), 250, 1, 0), 0.0001f)
        assertEquals(0f, currentChapterFractionFromLengths(listOf(100, 200), 0, 1, 0), 0f)
    }

    @Test fun readingLayoutNormalizesFontWeightToSupportedSteps() {
        assertEquals(400, ReadingLayout().fontWeight)
        assertEquals(300, ReadingLayout(fontWeight = 100).normalized().fontWeight)
        assertEquals(800, ReadingLayout(fontWeight = 900).normalized().fontWeight)
        assertEquals(800, ReadingLayout(fontWeight = 700).normalized().fontWeight)
        assertEquals(500, ReadingLayout(fontWeight = 460).normalized().fontWeight)
        assertEquals(600, ReadingLayout(fontWeight = 600).normalized().fontWeight)
    }

    @Test fun shouldKeepReaderControlsVisibleTruthTable() {
        // Menu open suspends the 4s auto-hide even with no touch or other cover.
        assertTrue(shouldKeepReaderControlsVisible(true, false, false, true))
        assertTrue(shouldKeepReaderControlsVisible(true, true, false, false))
        assertTrue(shouldKeepReaderControlsVisible(true, false, true, false))
        // Once the menu closes, the 4s timer can start from a fresh full window.
        assertFalse(shouldKeepReaderControlsVisible(true, false, false, false))
        assertFalse(shouldKeepReaderControlsVisible(false, true, true, true))
        assertFalse(shouldKeepReaderControlsVisible(false, false, false, false))
    }

    @Test fun panelGroupDoesNotChangeToggleSemantics() {
        val controls = ReaderControls()
        controls.panelGroup = ReaderPanelGroup.Display
        assertEquals(ReaderPanelGroup.Display, controls.panelGroup)
        controls.toggle()
        assertTrue(controls.visible)
        controls.panelGroup = null
        controls.toggle()
        assertFalse(controls.visible)
        controls.panelGroup = ReaderPanelGroup.Annotate
        controls.panel = ReaderPreferencePanel.Display
        controls.toggle()
        assertFalse(controls.visible)
    }

    @Test fun tapGuardSuppressesOnlyShortPostCloseWindow() {
        val closedAt = 10_000L
        assertTrue(shouldSuppressPanelTapAfterOverlayClose(closedAt, closedAt))
        assertTrue(shouldSuppressPanelTapAfterOverlayClose(closedAt, closedAt + 349L))
        assertFalse(shouldSuppressPanelTapAfterOverlayClose(closedAt, closedAt + 350L))
        assertFalse(shouldSuppressPanelTapAfterOverlayClose(closedAt, closedAt - 1L))
        assertFalse(shouldSuppressPanelTapAfterOverlayClose(0L, 100L))
    }
}
