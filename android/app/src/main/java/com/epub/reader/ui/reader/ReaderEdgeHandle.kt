// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import kotlin.math.abs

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

/** The outermost [exclusionPx] strip on the drawer side belongs exclusively to system back gestures. */
internal fun isTocSwipeStartExcluded(
    downX: Float,
    width: Float,
    exclusionPx: Float,
    tocOnRight: Boolean,
): Boolean = if (tocOnRight) downX > width - exclusionPx else downX < exclusionPx

/** Pure gesture reduction; callers observe pointer events without consuming them. */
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
    val inwardDx = if (tocOnRight) -dx else dx
    val next = when {
        abs(dy) > abs(dx) && abs(dy) > touchSlopPx ->
            state.copy(tracking = false, dx = dx, dy = dy)
        canOpen && inwardDx > touchSlopPx && inwardDx >= openThresholdPx &&
            abs(inwardDx) > abs(dy) * 1.2f ->
            state.copy(triggered = true, dx = dx, dy = dy)
        else -> state.copy(dx = dx, dy = dy)
    }
    return TocSwipeGestureUpdate(next, openToc = next.triggered && !state.triggered)
}
