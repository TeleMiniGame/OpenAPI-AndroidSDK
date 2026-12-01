package com.unite.sdk.history

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class CctHistoryProtocolTest {
    private val protocol = GameHistoryListProtocol()
    @Test fun requestAndFullResponsePreserveWebsiteOrder() {
        val request = JsonParser.parseString(protocol.request("r1")).asJsonObject
        assertEquals("getGameHistoryList", request["type"].asString)
        assertEquals("r1", request["requestId"].asString)
        assertEquals(listOf("b", "a"), protocol.response("""{"requestId":"r1","gameHistoryList":[{"id":"b"},{"id":"a"},{"id":"b"}]}""", "r1"))
    }
    @Test fun emptyIsValidButMissingPartialMalformedAndUnmatchedAreNot() {
        assertEquals(emptyList<String>(), protocol.response("""{"requestId":"r1","gameHistoryList":[]}""", "r1"))
        listOf(
            """{"requestId":"old","gameHistoryList":[]}""",
            """{"gameHistoryList":[]}""",
            """{"requestId":"r1"}""",
            """{"requestId":"r1","complete":false,"gameHistoryList":[]}""",
            """{"requestId":"r1","gameHistoryList":[{"id":42}]}""",
            """{"requestId":"r1","gameHistoryList":null}""",
            "not json"
        ).forEach { assertNull(protocol.response(it, "r1")) }
    }
    @Test fun oversizedResponseIsRejected() {
        assertNull(protocol.response("""{"requestId":"r1","gameHistoryList":[],"padding":"${"x".repeat(70000)}"}""", "r1"))
    }
    @Test fun originsAreCanonicalAndCannotContainPathsOrCredentials() {
        assertEquals("https://minigame.com:443", CctHistoryOptions().source)
        listOf("http://minigame.com", "https://minigame.com/path", "https://user:pass@minigame.com", "https://minigame.com?q=1").forEach {
            try { CctHistoryOptions(sourceOrigin=it); fail("Accepted invalid source") } catch (_: IllegalArgumentException) { }
        }
    }
    @Test fun navigationTimeoutAndReplayCannotReplaceSnapshot() {
        val exchange = CctHistoryExchange(protocol)
        exchange.begin("a", 100)
        assertNull(exchange.receive("""{"requestId":"a","gameHistoryList":[]}""", 101))
        exchange.begin("b", 200)
        assertNull(exchange.receive("""{"requestId":"a","gameHistoryList":[]}""", 150))
        assertEquals(listOf("g"), exchange.receive("""{"requestId":"b","gameHistoryList":[{"id":"g"}]}""", 150))
        assertNull(exchange.receive("""{"requestId":"b","gameHistoryList":[]}""", 150))
        exchange.begin("c", 200)
        exchange.cancel()
        assertNull(exchange.receive("""{"requestId":"c","gameHistoryList":[]}""", 150))
    }
}
