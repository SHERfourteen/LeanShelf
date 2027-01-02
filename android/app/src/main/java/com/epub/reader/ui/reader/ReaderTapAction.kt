// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

internal enum class ReaderTapAction { ClearSelection, TogglePanel, DoNothing }

internal fun decideReaderContentTap(
    hasSelection: Boolean,
    selectionMenuVisible: Boolean,
    settingsSheetOpen: Boolean,
    cscPopupOpen: Boolean,
    tapSuppressed: Boolean,
): ReaderTapAction = when {
    hasSelection || selectionMenuVisible -> ReaderTapAction.ClearSelection
    settingsSheetOpen || cscPopupOpen || tapSuppressed -> ReaderTapAction.DoNothing
    else -> ReaderTapAction.TogglePanel
}
