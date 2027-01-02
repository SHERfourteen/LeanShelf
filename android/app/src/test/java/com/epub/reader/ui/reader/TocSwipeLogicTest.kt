package com.zhongbai233.epub.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TocSwipeLogicTest {
    private val slop = 10f
    private val threshold = 48f

    private fun swipe(
        fromRight: Boolean,
        vararg deltas: Pair<Float, Float>,
        canOpen: Boolean = true,
    ): TocSwipeGestureUpdate {
        var state = TocSwipeGestureState()
        var last = TocSwipeGestureUpdate(state, false)
        var opens = 0
        for ((dx, dy) in deltas) {
            last = reduceTocSwipeGesture(state, dx, dy, fromRight, slop, threshold, canOpen)
            state = last.state
            if (last.openToc) opens++
        }
        return last.copy(openToc = last.openToc && opens == 1)
    }

    @Test fun systemBackStripIsProtectedOnBothEdges() {
        assertTrue(isTocSwipeStartExcluded(0f, 400f, 24f))
        assertTrue(isTocSwipeStartExcluded(23.9f, 400f, 24f))
        assertFalse(isTocSwipeStartExcluded(24f, 400f, 24f))
        assertFalse(isTocSwipeStartExcluded(376f, 400f, 24f))
        assertTrue(isTocSwipeStartExcluded(376.1f, 400f, 24f))
        assertTrue(isTocSwipeStartExcluded(400f, 400f, 24f))
    }

    @Test fun horizontalSwipeTriggersInEitherDirectionRegardlessOfDrawerSide() {
        assertTrue(swipe(false, 20f to 1f, 28f to 2f).openToc)
        assertTrue(swipe(false, -20f to -1f, -28f to -2f).openToc)
        assertTrue(swipe(true, 20f to 0f, 28f to 1f).openToc)
        assertTrue(swipe(true, -20f to 1f, -28f to 2f).openToc)
    }

    @Test fun verticalScrollDominanceCancelsTrackingPermanently() {
        val vertical = reduceTocSwipeGesture(
            TocSwipeGestureState(), 6f, 14f, false, slop, threshold, true,
        )
        assertFalse(vertical.state.tracking)
        val after = reduceTocSwipeGesture(
            vertical.state, 80f, 0f, false, slop, threshold, true,
        )
        assertFalse(after.openToc)
        assertFalse(after.state.tracking)
    }

    @Test fun belowThresholdOrInsufficientHorizontalDominanceDoesNotTrigger() {
        assertFalse(swipe(false, 20f to 2f, 27f to 2f).openToc)
        assertFalse(swipe(false, 50f to 43f).openToc)
        assertFalse(swipe(true, -30f to 0f).openToc)
    }

    @Test fun selectionMenuOrCoveredStateBlocksTrigger() {
        assertFalse(swipe(false, 60f to 0f, canOpen = false).openToc)
    }

    @Test fun swipeDirectionSelectsDrawerAcrossTheWholeReader() {
        // Default (TOC left, bookmarks right): swipe right -> TOC, swipe left -> bookmarks.
        assertEquals(ReaderDrawerSide.Toc, readerDrawerForSwipeDirection(60f, tocOnRight = false))
        assertEquals(ReaderDrawerSide.Bookmarks, readerDrawerForSwipeDirection(-60f, tocOnRight = false))
        // Left-handed setting (TOC right): mirror sides by swipe direction.
        assertEquals(ReaderDrawerSide.Bookmarks, readerDrawerForSwipeDirection(60f, tocOnRight = true))
        assertEquals(ReaderDrawerSide.Toc, readerDrawerForSwipeDirection(-60f, tocOnRight = true))
        assertEquals(null, readerDrawerForSwipeDirection(0f, tocOnRight = false))
    }

    @Test fun swipeFromRightHalfMovingRightStillTriggersAndMapsToLeftDrawer() {
        // Even on the right half moving outward (rightward), the gesture tracks and maps by direction.
        val result = swipe(false, 20f to 1f, 30f to 1f)
        assertTrue(result.openToc)
        assertEquals(ReaderDrawerSide.Toc, readerDrawerForSwipeDirection(result.state.dx, tocOnRight = false))
    }

    @Test fun downwardPullAtTopTriggersOnceAndVerticalScrollCancelStopsIt() {
        var state = ReaderPullGestureState()
        var triggers = 0
        for (step in listOf(20f, 30f, 35f, 40f)) {
            val u = reduceReaderPullGesture(state, 0f, step, true, slop, 80f)
            state = u.state
            if (u.triggerBookmark) triggers++
        }
        assertEquals(1, triggers)
        assertFalse(reduceReaderPullGesture(ReaderPullGestureState(), 0f, 10f, atTop = false, slop, 80f).triggerBookmark)
        val upward = reduceReaderPullGesture(ReaderPullGestureState(), 0f, -15f, true, slop, 80f)
        assertFalse(upward.state.tracking)
        val horizontal = reduceReaderPullGesture(ReaderPullGestureState(), 30f, 10f, true, slop, 80f)
        assertFalse(horizontal.state.tracking)
    }

    @Test fun triggeredGestureOnlyFiresOnceAndDoesNotRetrigger() {
        var state = TocSwipeGestureState()
        var openCount = 0
        for (step in listOf(20f, 30f, 30f)) {
            val update = reduceTocSwipeGesture(state, step, 0f, false, slop, threshold, true)
            state = update.state
            if (update.openToc) openCount++
        }
        assertEquals(1, openCount)
    }
}
