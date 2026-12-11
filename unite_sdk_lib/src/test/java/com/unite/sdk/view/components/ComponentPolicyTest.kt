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
}
