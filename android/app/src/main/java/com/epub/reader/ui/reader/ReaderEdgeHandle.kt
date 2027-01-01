// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Invisible inset edge pull handle for the table-of-contents drawer.
 * Positioned 28-84dp inside the chosen screen edge so it avoids the system back-gesture strip;
 * pull inward from that edge to open the drawer.
 */
@Composable
internal fun ReaderEdgeTocHandle(
    enabled: Boolean,
    fromRight: Boolean,
    onOpenToc: () -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val openThreshold = 48.dp
    val currentOpenToc by rememberUpdatedState(onOpenToc)
    val currentTap by rememberUpdatedState(onTap)
    Box(
        modifier.pointerInput(enabled, fromRight, touchSlop) {
            if (!enabled) return@pointerInput
            val thresholdPx = openThreshold.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var dx = 0f
                var dy = 0f
                var dragging = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed || change.isConsumed) break
                    val delta = change.positionChange()
                    dx += delta.x
                    dy += delta.y
                    if (!dragging && abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                        dragging = true
                    }
                    if (dragging) change.consume()
                }
                val inwardTravel = if (fromRight) -dx else dx
                when {
                    dragging && inwardTravel >= thresholdPx -> currentOpenToc()
                    !dragging -> currentTap()
                }
            }
        },
    )
}
