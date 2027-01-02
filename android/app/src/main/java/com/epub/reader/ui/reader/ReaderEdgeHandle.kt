// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import kotlin.math.abs

internal enum class ReaderDrawerSide { Toc, Bookmarks }

/** Drawer opened by a horizontal swipe anywhere in the reader, based purely on swipe direction. */
internal fun readerDrawerForSwipeDirection(
    deltaX: Float,
    tocOnRight: Boolean,
): ReaderDrawerSide? = when {
    deltaX > 0f -> if (tocOnRight) ReaderDrawerSide.Bookmarks else ReaderDrawerSide.Toc
    deltaX < 0f -> if (tocOnRight) ReaderDrawerSide.Toc else ReaderDrawerSide.Bookmarks
    else -> null
}

internal data class TocSwipeGestureState(
    val tracking: Boolean = true,
    val triggered: Boolean = false,
    val dx: Float = 0f,
    val dy: Float = 0f,
)

internal data class TocSwipeGestureUpdate(
    val state: TocSwipeGestureState,
    val openToc: Boolean,
)

/** Protect the system back-gesture strip on both screen edges. */
internal fun isTocSwipeStartExcluded(
    downX: Float,
    width: Float,
    exclusionPx: Float,
): Boolean = downX < exclusionPx || downX > width - exclusionPx

/** Pure horizontal swipe reduction in either direction; vertical scroll dominance cancels. */
internal fun reduceTocSwipeGesture(
    state: TocSwipeGestureState,
    deltaX: Float,
    deltaY: Float,
    tocOnRight: Boolean,
    touchSlopPx: Float,
    openThresholdPx: Float,
    canOpen: Boolean,
): TocSwipeGestureUpdate {
    if (!state.tracking || state.triggered) return TocSwipeGestureUpdate(state, openToc = false)
    val dx = state.dx + deltaX
    val dy = state.dy + deltaY
    val next = when {
        abs(dy) > abs(dx) && abs(dy) > touchSlopPx ->
            state.copy(tracking = false, dx = dx, dy = dy)
        canOpen && abs(dx) > touchSlopPx && abs(dx) >= openThresholdPx &&
            abs(dx) > abs(dy) * 1.2f ->
            state.copy(triggered = true, dx = dx, dy = dy)
        else -> state.copy(dx = dx, dy = dy)
    }
    return TocSwipeGestureUpdate(next, openToc = next.triggered && !state.triggered)
}
