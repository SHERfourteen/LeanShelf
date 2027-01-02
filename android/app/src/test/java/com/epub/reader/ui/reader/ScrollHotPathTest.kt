package com.zhongbai233.epub.reader.ui.reader

import com.zhongbai233.epub.reader.model.ReaderLocation
import com.zhongbai233.epub.reader.viewmodel.ScrollLocationThrottle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScrollHotPathTest {
    private fun anchor(entries: Map<Int, Float?>, targetY: Float): Int? =
        selectScrollAnchorEntry(entries.entries, targetY) { it }?.key

    @Test fun anchorPicksLastAttachedBlockAtOrAboveTargetRegardlessOfRegistryOrder() {
        val blocks = linkedMapOf(2 to 200f, 0 to 0f, 1 to 100f)
        assertEquals(1, anchor(blocks, 150f))
        assertEquals(2, anchor(blocks, 250f))
        assertEquals(0, anchor(blocks, 0f))
        assertEquals(0, anchor(blocks, -1f))
    }

    @Test fun anchorFallsBackToTopmostAttachedBlockWhenAllStartBelowTarget() {
        val blocks = linkedMapOf(0 to 80f, 1 to 40f, 2 to 120f)
        assertEquals(1, anchor(blocks, -10f))
    }

    @Test fun anchorBreaksEqualTopTiesInRegistryOrder() {
        // Stable sort + lastOrNull(at or above target) keeps the later entry among equal tops.
        val atTarget = linkedMapOf(0 to 0f, 1 to 100f, 2 to 100f, 3 to 200f)
        assertEquals(2, anchor(atTarget, 100f))
        // Stable sort + firstOrNull keeps the earlier entry among equal topmost blocks.
        val topmostTie = linkedMapOf(0 to 50f, 1 to 50f, 2 to 200f)
        assertEquals(0, anchor(topmostTie, 0f))
    }

    @Test fun anchorIgnoresDetachedBlocksAndEmptyRegistry() {
        val blocks = linkedMapOf<Int, Float?>(0 to null, 1 to 100f, 2 to null, 3 to 200f)
        assertEquals(1, anchor(blocks, 150f))
        assertEquals(1, anchor(blocks, -10f))
        assertNull(selectScrollAnchorEntry(emptyMap<Int, Float>().entries, 10f) { it })
    }

    @Test fun pagePositionMatchesViewportOffsets() {
        assertEquals(ScrollPage(1, 3), scrollPageFor(0, 300, 100))
        assertEquals(ScrollPage(2, 3), scrollPageFor(-100, 300, 100))
        assertEquals(ScrollPage(3, 3), scrollPageFor(-250, 300, 100))
        assertEquals(ScrollPage(3, 3), scrollPageFor(-350, 300, 100))
        assertEquals(ScrollPage(1, 3), scrollPageFor(40, 300, 100))
        assertEquals(ScrollPage(1, 1), scrollPageFor(0, 50, 100))
        assertNull(scrollPageFor(0, 0, 100))
        assertNull(scrollPageFor(0, 100, 0))
        assertNull(scrollPageFor(0, 100, -1))
    }

    @Test fun scrollThrottlePublishesFirstChangeImmediatelyThenCoalescesLatest() {
        val clock = longArrayOf(1_000L)
        val throttle = ScrollLocationThrottle(130L) { clock[0] }
        val first = ReaderLocation(0, 1, 10)
        assertEquals(first, throttle.offer(first))
        assertEquals(130L, throttle.delayUntilReady())

        clock[0] += 40L
        assertNull(throttle.offer(ReaderLocation(0, 1, 20)))
        assertEquals(ReaderLocation(0, 1, 20), throttle.pendingLocation)
        assertNull(throttle.offer(ReaderLocation(0, 1, 30)))
        assertEquals(ReaderLocation(0, 1, 30), throttle.pendingLocation)
        assertEquals(90L, throttle.delayUntilReady())

        clock[0] += 90L
        assertEquals(ReaderLocation(0, 1, 30), throttle.takeReady())
        assertNull(throttle.pendingLocation)
        assertNull(throttle.takeReady())
    }

    @Test fun scrollThrottlePublishesLatestOnceWindowElapsed() {
        val clock = longArrayOf(0L)
        val throttle = ScrollLocationThrottle(130L) { clock[0] }
        val first = ReaderLocation(2, 4, 5)
        assertEquals(first, throttle.offer(first))
        clock[0] += 50L
        assertNull(throttle.offer(ReaderLocation(2, 4, 6)))
        clock[0] += 100L
        val next = ReaderLocation(2, 4, 7)
        assertEquals(next, throttle.offer(next))
        assertNull(throttle.pendingLocation)
    }

    @Test fun scrollThrottleResetDropsDeferredValueAndRestartsWindow() {
        val clock = longArrayOf(500L)
        val throttle = ScrollLocationThrottle(130L) { clock[0] }
        assertEquals(ReaderLocation(0, 0, 1), throttle.offer(ReaderLocation(0, 0, 1)))
        clock[0] += 30L
        assertNull(throttle.offer(ReaderLocation(0, 0, 2)))
        throttle.reset()
        assertNull(throttle.pendingLocation)
        assertNull(throttle.takeReady())
        assertEquals(130L, throttle.delayUntilReady())
    }
}
