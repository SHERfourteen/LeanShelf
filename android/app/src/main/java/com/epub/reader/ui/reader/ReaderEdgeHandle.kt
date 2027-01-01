// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Left edge pull handle for the table-of-contents drawer.
 * The caller positions it inset from the physical screen edge so it never
 * overlaps the system back-gesture strip; drag right to pull out the drawer.
 */
@Composable
internal fun ReaderEdgeTocHandle(
    enabled: Boolean,
    onOpenToc: () -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val openThreshold = 48.dp
    val indicatorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    Box(
        modifier.pointerInput(enabled, touchSlop, onOpenToc, onTap) {
            if (!enabled) return@pointerInput
            val thresholdPx = openThreshold.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var dx = 0f
                var dy = 0f
                var dragging = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val delta = change.positionChange()
                    dx += delta.x
                    dy += delta.y
                    if (!dragging && abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                        dragging = true
                    }
                    if (dragging) change.consume()
                }
                when {
                    dragging && dx >= thresholdPx -> onOpenToc()
                    !dragging -> onTap()
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.align(Alignment.CenterStart).offset(x = (-22).dp).width(3.dp).height(40.dp)
                .background(indicatorColor, RoundedCornerShape(2.dp)),
        )
    }
}
