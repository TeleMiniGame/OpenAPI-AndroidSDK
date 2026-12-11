package com.unite.sdk.slot

import org.junit.Assert.*
import org.junit.Test

class ComponentContractTest {
    private fun item(id: String, time: String = "null") = """{"id":"$id","link":"https://games.example/fr/game/$id?x=1","detail":{"name":"$id","banner":"https://img.example/$id","new_game_published_at":$time}}"""
    private fun response(items: String, extra: String = "") = """{"code":200,"data":{"total":${if(items.isEmpty()) 0 else items.split("\"link\"").size-1},"request_id":"r","items":[$items]$extra}}"""

    @Test fun `new games preserve the entire ordered inventory`() {
        for (n in listOf(0, 1, 2, 4, 5, 100, 101)) {
            val page = ComponentContract.parse(response((0 until n).joinToString(",") { item("g$it", "1790000000") }), ComponentType.NEW_GAMES)
            assertEquals((0 until n).map { "g$it" }, page.items.map { it.game.id })
            page.items.forEach { assertEquals(1790000000L, it.publishedAtSeconds) }
        }
    }
    @Test fun `unknown malformed and future-independent timestamp is not invented`() {
        for (value in listOf("null", "\"1790000000\"", "1.25", "-1", "1790000000000")) {
            val page = ComponentContract.parse(response(item("a",value)), ComponentType.NEW_GAMES)
            assertNull(page.items.single().publishedAtSeconds)
        }
    }
    @Test fun `history requires complete success to allow reconciliation`() {
        val bad = listOf("""{"code":401,"message":"invalid signature"}""", """{"code":200,"data":{}}""",
            """{"code":200,"data":{"items":[],"total":2,"hall_url":"https://g/","history_url":"https://g/fr/recetlyplayed"}}""",
            response("""{"id":"a","detail":{}}"""), "not json")
        bad.forEach { assertTrue(it, runCatching { ComponentContract.parse(it, ComponentType.HISTORY_GAMES) }.isFailure) }
        val page = ComponentContract.parse(response("", """, "hall_url":"https://g/?slot_id=s", "history_url":"https://g/fr/recetlyplayed?slot_id=s" """), ComponentType.HISTORY_GAMES)
        assertEquals("https://g/fr/recetlyplayed?slot_id=s", page.historyUrl)
        assertTrue(page.items.isEmpty())
    }
    @Test fun `history raw signature params and no direction filter`() {
        val params = ComponentContract.params(mapOf("slot_id" to "s", "orientation" to "horizontal", "country" to "", "language" to "fr"), ComponentType.HISTORY_GAMES, "b, a,b")
        assertEquals("b, a,b", params["app_ids"])
        assertFalse(params.containsKey("orientation"))
        assertFalse(params.containsKey("country"))
        assertFalse(params.containsKey("page"))
        assertFalse(params.containsKey("request_id"))
    }
    @Test fun `random order and limits follow API not shuffle`() {
        val ids = (1..25).map { "g$it" }.reversed()
        val page = ComponentContract.parse(response(ids.joinToString(",") { item(it) }), ComponentType.RANDOM_GAMES)
        assertEquals(ids, page.items.map { it.game.id })
        val history = ComponentContract.parse(response(ids.joinToString(",") { item(it) },
            """, "hall_url":"https://games.example/", "history_url":"https://games.example/en/recetlyplayed" """), ComponentType.HISTORY_GAMES)
        assertEquals(ids, history.items.map { it.game.id })
        assertTrue(runCatching { ComponentContract.parse(response(item("a")).replace("\"total\":1", "\"total\":2"), ComponentType.NEW_GAMES) }.isFailure)
    }
    @Test fun `history app ids validates but never rewrites original value`() {
        for (bad in listOf("a,,b", ".", "../g", "a/b", (0..20).joinToString(",") { "g$it" }, "a".repeat(4097))) {
            assertTrue(runCatching { ComponentContract.params(mapOf("slot_id" to "s"),ComponentType.HISTORY_GAMES,bad) }.isFailure)
        }
        assertEquals(" ",ComponentContract.params(mapOf("slot_id" to "s"),ComponentType.HISTORY_GAMES," ")["app_ids"])
    }

    @Test fun `random accepts every short result without padding`() {
        for (count in 0..20) {
            val ids = (1..count).map { "r$it" }
            val page = ComponentContract.parse(response(ids.joinToString(",") { item(it) }), ComponentType.RANDOM_GAMES)
            assertEquals(ids, page.items.map { it.game.id })
        }
    }

    @Test fun `history rejects partial items duplicate ids and origin changes`() {
        val links = """, "hall_url":"https://games.example/", "history_url":"https://games.example/fr/recetlyplayed" """
        val valid = response(item("a"), links)
        assertEquals(1, ComponentContract.parse(valid, ComponentType.HISTORY_GAMES).items.size)
        val invalid = listOf(
            valid.replace("\"request_id\":\"r\",", ""),
            valid.replace("https://games.example/fr/game/", "https://other.example/fr/game/"),
            valid.replace("https://games.example/fr/recetlyplayed", "https://games.example:8443/fr/recetlyplayed"),
            response(item("a") + "," + item("a"), links),
            response(item("a") + "," + """{"id":"b","link":"https://games.example/b"}""", links)
        )
        invalid.forEach { assertTrue(runCatching { ComponentContract.parse(it, ComponentType.HISTORY_GAMES) }.isFailure) }
    }

    @Test fun `new component params retain existing non history filters without pagination`() {
        val base = mapOf("slot_id" to "s", "orientation" to "horizontal", "page" to "2", "request_id" to "old")
        for (type in listOf(ComponentType.NEW_GAMES, ComponentType.RANDOM_GAMES)) {
            assertEquals(mapOf("slot_id" to "s", "orientation" to "horizontal"), ComponentContract.params(base,type,null))
            assertTrue(runCatching { ComponentContract.params(base,type,"a") }.isFailure)
        }
    }
}
