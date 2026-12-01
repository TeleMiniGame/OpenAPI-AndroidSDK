package com.unite.sdk.history

import org.junit.Assert.*
import org.junit.Test

class WebStorageSnapshotTest {
    @Test fun preservesWebsiteOrderWithoutTruncatingFullHistory() {
        val raw = (1..35).joinToString(",", "[", "]") { "{\"id\":\"game-$it\"}" }
        val ids = WebStorageSnapshot.decode(raw)
        assertEquals(35, ids.size)
        assertEquals("game-1", ids.first())
        assertEquals("game-35", ids.last())
    }
    @Test fun deduplicatesWithoutInventingTimestampsOrReordering() {
        assertEquals(listOf("b", "a"), WebStorageSnapshot.decode("[{\"id\":\"b\",\"communityId\":\"7\"},{\"id\":\"a\"},{\"id\":\"b\"}]"))
    }
    @Test fun absentKeyAndFullEmptyAreEmpty() {
        assertEquals(emptyList<String>(), WebStorageSnapshot.decode(null))
        assertEquals(emptyList<String>(), WebStorageSnapshot.decode("[]"))
    }
    @Test fun malformedPartialOrOversizeNeverBecomesAnEmptySnapshot() {
        for (raw in listOf("null", "{}", "[", "[{\"id\":\"a\"},{}]", "[{\"id\":5}]",
            "[{\"id\":\"../x\"}]", "[{\"id\":\"\"}]", " ".repeat(65537))) {
            assertTrue(raw.take(60), runCatching { WebStorageSnapshot.decode(raw) }.isFailure)
        }
    }
}
