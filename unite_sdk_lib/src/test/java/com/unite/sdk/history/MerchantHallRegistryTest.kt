package com.unite.sdk.history

import org.junit.Assert.*
import org.junit.Test

class MerchantHallRegistryTest {
    @Test fun configurationRoundTripInvalidatesOldResponseIdentity() {
        val sdk = com.unite.sdk.GameSlotSdk
        val initial = sdk.environment
        val before = sdk.historyConfigurationId()
        val alternate = if (initial == com.unite.sdk.GameSlotSdk.Environment.DEV)
            com.unite.sdk.GameSlotSdk.Environment.PROD else com.unite.sdk.GameSlotSdk.Environment.DEV
        try {
            sdk.setEnvironment(alternate)
            assertNotEquals(before, sdk.historyConfigurationId())
            sdk.setEnvironment(initial)
            assertNotEquals(before, sdk.historyConfigurationId())
        } finally { sdk.setEnvironment(initial) }
    }
    @Test fun merchantOriginsAreLearnedWithoutHardcodedHostnames() {
        val registry = MerchantHallRegistry()
        assertFalse(registry.permits("a", "https://games.customer.test:443"))
        assertTrue(registry.accept(registry.begin("a", "slot"), "https://games.customer.test/en?slot_id=slot#request_id=x"))
        assertTrue(registry.permits("a", "https://games.customer.test:443"))
        assertFalse(registry.permits("a", "https://games.customer.test.evil.test:443"))
        assertFalse(registry.permits("a", "https://other.games.customer.test:443"))
        assertFalse(registry.permits("a", "http://games.customer.test:80"))
    }
    @Test fun staleResponsesAndConfigurationChangesCannotAuthorizeOrigins() {
        val registry = MerchantHallRegistry()
        val old = registry.begin("a", "slot")
        val current = registry.begin("a", "slot")
        assertTrue(registry.accept(current, "https://new.test"))
        assertFalse(registry.accept(old, "https://old.test"))
        registry.begin("rotated-key-or-other-user", "slot")
        assertFalse(registry.accept(current, "https://new.test"))
        assertFalse(registry.permits("a", "https://new.test:443"))
        assertFalse(registry.permits("rotated-key-or-other-user", "https://new.test:443"))
    }
    @Test fun domainReplacementRevokesOldOriginButOtherSlotsRemainIndependent() {
        val registry = MerchantHallRegistry()
        registry.accept(registry.begin("a", "first"), "https://first.test")
        registry.accept(registry.begin("a", "second"), "https://second.test")
        registry.accept(registry.begin("a", "first"), "https://changed.test")
        assertFalse(registry.permits("a", "https://first.test:443"))
        assertTrue(registry.permits("a", "https://second.test:443"))
        assertTrue(registry.permits("a", "https://changed.test:443"))
    }
    @Test fun invalidResponsesDoNotGrantTrustOrEraseLastSuccessfulOrigin() {
        val registry = MerchantHallRegistry()
        registry.accept(registry.begin("a", "slot"), "https://valid.test")
        listOf("", "http://plain.test", "file:///private", "https://user:password@evil.test").forEach {
            assertFalse(registry.accept(registry.begin("a", "slot"), it))
        }
        assertTrue(registry.permits("a", "https://valid.test:443"))
        assertFalse(registry.permits("a", "https://evil.test:443"))
    }
}
