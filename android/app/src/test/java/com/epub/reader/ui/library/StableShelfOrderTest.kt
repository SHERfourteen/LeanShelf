package com.zhongbai233.epub.reader.ui.library

import org.junit.Assert.*
import org.junit.Test

class StableShelfOrderTest {
    @Test fun openingTheRightBookKeepsItsOriginalSlotAndFreshMetadata() {
        val order=StableShelfOrder()
        assertEquals(listOf("left","right"),order.resolve(listOf("left","right"),"recent"))
        assertTrue(order.resolve(emptyList(),"recent").isEmpty())
        assertEquals(listOf("left","right"),order.resolve(listOf("right","left"),"recent"))
        val updated=mapOf("right" to "chapter 8","left" to "chapter 1")
        assertEquals("chapter 8",order.resolve(listOf("right","left"),"recent").map {updated[it]}[1])
        assertEquals(listOf("left","right","new"),order.resolve(listOf("new","right","left"),"recent"))
        assertEquals(listOf("right","new"),order.resolve(listOf("new","right"),"recent"))
        order.reset()
        assertEquals(listOf("new","right"),order.resolve(listOf("new","right"),"recent"))
    }
    @Test fun closeReleasePromotesALaterRowBookAndShiftsTheOthers() {
        val order=StableShelfOrder()
        val shelf=listOf("a","b","c","d","e","f")
        val recent=listOf("e","a","b","c","d","f")
        assertEquals(shelf,order.resolve(shelf,"recent"))
        assertEquals(shelf,order.resolve(recent,"recent"))
        assertEquals(recent,order.resolve(recent,"recent",1))
        assertEquals(shelf,order.resolve(shelf,"recent",2))
        assertEquals(shelf,order.resolve(shelf,"recent",3))
    }
    @Test fun explicitSortingAppliesTheLatestRanks() {
        val order=StableShelfOrder()
        order.resolve(listOf("left","right"),"recent")
        assertEquals(listOf("right","left"),order.resolve(listOf("right","left"),"title"))
        assertEquals(listOf("left","right"),order.resolve(listOf("left","right"),"title"))
        assertEquals(listOf("right","left"),order.resolve(listOf("right","left"),"recent"))
    }
}
