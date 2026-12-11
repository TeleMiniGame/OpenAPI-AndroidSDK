package com.unite.sdk.slot

import org.junit.Assert.*
import org.junit.Test

class HallAddressTest {
    @Test fun lifetimeIsMeasuredFromTheResponseThroughEveryReuse() {
        val obtained = 500L
        val day = 86_400_000L
        val a = HallAddress("https://merchant.example/hall?where=A#ready", obtained)
        assertTrue(a.isFresh(obtained))
        assertTrue(a.isFresh(obtained + day - 1))
        assertFalse(a.isFresh(obtained + day))
        assertFalse(a.isFresh(obtained + day + 1))
        assertFalse(a.isFresh(obtained - 1))
        assertFalse(a.copy(receivedAt = 0L).isFresh(obtained))
    }
}
