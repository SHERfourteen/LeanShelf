// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderTapActionTest {
    private fun decide(
        hasSelection: Boolean = false,
        selectionMenuVisible: Boolean = false,
        settingsSheetOpen: Boolean = false,
        cscPopupOpen: Boolean = false,
        tapSuppressed: Boolean = false,
    ): ReaderTapAction = decideReaderContentTap(
        hasSelection = hasSelection,
        selectionMenuVisible = selectionMenuVisible,
        settingsSheetOpen = settingsSheetOpen,
        cscPopupOpen = cscPopupOpen,
        tapSuppressed = tapSuppressed,
    )

    @Test
    fun selectionClearsWithoutTogglingPanelEvenWhenMenuHidden() {
        assertEquals(ReaderTapAction.ClearSelection, decide(hasSelection = true))
        assertEquals(ReaderTapAction.ClearSelection, decide(hasSelection = true, selectionMenuVisible = true))
        assertEquals(ReaderTapAction.ClearSelection, decide(hasSelection = true, tapSuppressed = true))
    }

    @Test
    fun visibleSelectionMenuAloneClearsSelection() {
        assertEquals(ReaderTapAction.ClearSelection, decide(selectionMenuVisible = true))
        assertEquals(ReaderTapAction.ClearSelection, decide(selectionMenuVisible = true, settingsSheetOpen = true))
    }

    @Test
    fun idleContentTapTogglesPanel() {
        assertEquals(ReaderTapAction.TogglePanel, decide())
    }

    @Test
    fun overlayOrSuppressionWindowBlocksPanelToggle() {
        assertEquals(ReaderTapAction.DoNothing, decide(settingsSheetOpen = true))
        assertEquals(ReaderTapAction.DoNothing, decide(cscPopupOpen = true))
        assertEquals(ReaderTapAction.DoNothing, decide(tapSuppressed = true))
        assertEquals(ReaderTapAction.DoNothing, decide(settingsSheetOpen = true, cscPopupOpen = true, tapSuppressed = true))
    }
}
