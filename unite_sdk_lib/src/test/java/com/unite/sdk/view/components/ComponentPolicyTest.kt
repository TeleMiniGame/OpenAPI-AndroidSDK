package com.unite.sdk.view.components

import org.junit.Assert.*
import org.junit.Test

class ComponentPolicyTest {
    @Test fun publicationAgeRejectsMissingInvalidAndFutureSeconds() {
        listOf(null, 0L, -1L, Long.MIN_VALUE, 1001L, Long.MAX_VALUE).forEach {
            assertNull(PublicationAge.days(it, 1000L))
        }
        assertEquals(0L, PublicationAge.days(1000L, 1000L))
        assertEquals(1L, PublicationAge.days(1000L, 87400L))
        assertEquals(0L, PublicationAge.days(1000L, 87399L))
    }

    @Test fun failedSecondPrimaryReceivesFirstReserveWithoutDuplicatingFirstPrimary() {
        val queue = BannerCandidates(listOf("a", "b", "c", "d", "e"))
        assertEquals(listOf("a", "b"), queue.initial())
        assertEquals("c", queue.replacement())
        assertEquals("d", queue.replacement())
        assertNull(queue.replacement())
    }

    @Test fun duplicateIdsDoNotOccupyDisplayOrReservePositions() {
        val queue = BannerCandidates(listOf("a", "a", "b", "c", "d"))
        assertEquals(listOf("a", "b"), queue.initial())
        assertEquals("c", queue.replacement())
        assertNull(queue.replacement())
    }

    @Test fun twoFailedPrimarySlotsReceiveDistinctReservesInApiOrder() {
        val queue = BannerCandidates(listOf("left", "right", "reserve-first", "reserve-second"))
        val primary = queue.initial()
        val assigned = primary.map { queue.replacement() }
        assertEquals(listOf("reserve-first", "reserve-second"), assigned)
        assertEquals(2, assigned.distinct().size)
        assertNull(queue.replacement())
    }
}
