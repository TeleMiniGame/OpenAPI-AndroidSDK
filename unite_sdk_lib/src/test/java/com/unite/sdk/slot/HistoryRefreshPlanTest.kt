package com.unite.sdk.slot

import org.junit.Assert.*
import org.junit.Test

class HistoryRefreshPlanTest {
    @Test fun `batch limit does not discard old history or reorder recent ids`() {
        val ids = (0..44).map { "game-$it" }
        val batches = HistoryRefreshPlan.batches(ids + ids.take(3))
        assertEquals(listOf(20,20,5), batches.map { it.size })
        assertEquals(ids, batches.flatten())
    }
    @Test fun `invalid storage is failure not empty history`() {
        assertTrue(runCatching { HistoryRefreshPlan.batches(listOf("a", "../b")) }.isFailure)
        assertTrue(runCatching { HistoryRefreshPlan.batches(listOf("a".repeat(4097))) }.isFailure)
    }
    @Test fun `batch respects UTF8 payload length`() {
        val ids = (0..9).map { "g$it" + "x".repeat(1000) }
        val batches = HistoryRefreshPlan.batches(ids)
        assertEquals(ids, batches.flatten())
        assertTrue(batches.all { it.joinToString(",").toByteArray().size <= 4096 })
    }
    @Test fun `only complete matching responses authorize missing ids`() {
        val queried = listOf("b","a","c")
        assertEquals(listOf("a"), HistoryRefreshPlan.missing(queried, listOf("b","c"), true))
        assertTrue(HistoryRefreshPlan.missing(queried, emptyList(), false).isEmpty())
        assertTrue(runCatching { HistoryRefreshPlan.missing(queried, listOf("other"),true) }.isFailure)
    }
}
