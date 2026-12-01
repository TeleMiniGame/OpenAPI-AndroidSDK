package com.unite.sdk.slot

import org.junit.Assert.*
import org.junit.Test

class GameFlowSequenceTest {
    private fun page(ids: List<Int>, total: Int, session: String = "s"): String {
        val items = ids.joinToString { """{"id":"g$it","link":"https://games.test/g$it?slot_id=x#request_id=$session","detail":{"name":"Game $it","icon":"https://images.test/$it.png"}}""" }
        return """{"code":200,"data":{"items":[$items],"total":$total,"request_id":"$session","m_icon_mode":"overlay"}}"""
    }

    @Test fun fullPageRetainsIdsLinksIconsAndAbsoluteEventPositions() {
        val sequence = GameFlowSequence()
        val candidates = sequence.accept(page((1..10).toList(), 20))
        assertEquals(10, candidates.size)
        assertEquals("https://images.test/3.png", candidates[2].game.icon)
        assertEquals("https://games.test/g3?slot_id=x#request_id=s", candidates[2].game.clickUrl)
        assertEquals(3, candidates[2].position)
        assertEquals("s", candidates[2].game.requestId)
    }

    @Test fun missingOrDuplicatePageOneCandidatesCanBeFilledFromSameSession() {
        val sequence = GameFlowSequence()
        val first = sequence.accept(page(listOf(1,1,2,3,4,5), 16))
        assertEquals(5, first.size)
        assertTrue(sequence.hasMore)
        assertEquals("s", sequence.requestId)
        val more = sequence.accept(page(listOf(5,6,7,8,9,10), 16))
        assertEquals(listOf(12,13,14,15,16), more.map { it.position })
        assertEquals(9, (first + more).take(9).map { it.game.id }.distinct().size)
        assertFalse(sequence.hasMore)
    }

    @Test fun pairedGridsRetainSourcePositionsWhenDuplicateIdsCrossTheBoundary() {
        val seq = GameFlowSequence()
        val first = seq.accept(page((1..10).toList(), 22))
        val next = seq.accept(page(listOf(10) + (11..19).toList(), 22))
        val shown = (first + next).take(18)
        assertEquals((1..18).map { "g$it" }, shown.map { it.game.id })
        assertEquals(listOf(10) + (12..19).toList(), shown.drop(9).map { it.position })
        assertEquals(setOf("s"), shown.map { it.game.requestId }.toSet())
    }

    @Test fun shortAndEmptyInventoryFinishWithoutDuplicates() {
        val s = GameFlowSequence()
        assertEquals(3, s.accept(page(listOf(1,2,3), 3)).size)
        assertFalse(s.hasMore)
        val empty = GameFlowSequence()
        assertTrue(empty.accept(page(emptyList(), 0)).isEmpty())
        assertFalse(empty.hasMore)
        assertFalse(empty.hadInventory)
        assertTrue(s.hadInventory)
    }

    @Test fun refreshStartsOverAndRejectedOrMixedSessionNeverAppends() {
        val s = GameFlowSequence()
        s.accept(page((1..10).toList(), 20))
        assertTrue(runCatching { s.accept(page(listOf(11), 20, "other")) }.isFailure)
        assertTrue(runCatching { s.accept("""{"code":503}""") }.isFailure)
        val replacement = GameFlowSequence().accept(page(listOf(81,82), 2, "new"))
        assertEquals(listOf("g81", "g82"), replacement.map { it.game.id })
    }
}
