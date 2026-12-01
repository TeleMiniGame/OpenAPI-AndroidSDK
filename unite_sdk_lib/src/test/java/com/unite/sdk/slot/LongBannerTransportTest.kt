package com.unite.sdk.slot

import com.unite.sdk.network.longBannerCacheKey
import com.unite.sdk.tracking.longBannerEventParams
import org.junit.Assert.*
import org.junit.Test

class LongBannerTransportTest {
    @Test fun `long banner cache cannot reuse legacy or another configuration response`() {
        val legacy = "https://api.example/openapi/v4/game/slot?slot_id=s&language=en"
        val first = longBannerCacheKey(legacy, "merchant-a")
        assertNotEquals(legacy, first)
        assertNotEquals(first, longBannerCacheKey(legacy, "merchant-b"))
        assertNotEquals(first, longBannerCacheKey(legacy + "&country=GB", "merchant-a"))
        assertEquals(first, longBannerCacheKey(legacy, "merchant-a"))
    }

    @Test fun `long banner events override current response session and slot without new fields`() {
        val game = GameSlot("reserve", GameDetail(), "https://games.example/reserve#request_id=own", requestId = "own-response")
        val base = mapOf<String, Any>("session_id" to "other-slot-response", "slot_id" to "other-slot", "content_ids" to game.id)
        val actual = base + longBannerEventParams(game, "long-slot")
        assertEquals(mapOf<String, Any>("session_id" to "own-response", "slot_id" to "long-slot", "content_ids" to "reserve"), actual)
        assertFalse(actual.containsKey("request_id"))
    }
}
