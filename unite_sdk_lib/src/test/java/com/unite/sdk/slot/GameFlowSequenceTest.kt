package com.unite.sdk.slot

import org.junit.Assert.*
import org.junit.Test
import com.unite.sdk.network.HttpUtil
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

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
    @Test fun validatesPageSizeAndUsesItForRawSourcePositionsAndBoundaries() {
        for (size in listOf(0, -1, 51)) {
            assertThrows(IllegalArgumentException::class.java) { GameFlowSequence(size) }
        }
        for (size in listOf(1, 10, 50)) {
            val seq = GameFlowSequence(size)
            assertEquals(mapOf("page" to "1", "page_size" to "$size"), seq.signedPageParams())
            assertThrows(IllegalArgumentException::class.java) {
                seq.accept(page((1..size + 1).toList(), size + 1))
            }
            val first = seq.accept(page((1..size).toList(), size + 1))
            if (size == 50) assertEquals(18, first.take(18).map { it.game.id }.distinct().size)
            assertTrue(seq.hasMore)
            assertEquals(mapOf("page" to "2"), seq.signedPageParams())
            assertEquals(size + 1, seq.accept(page(listOf(999), size + 1)).single().position)
            assertFalse(seq.hasMore)
        }
    }

    @Test fun emptyIntermediatePageStillAdvancesByTheOriginalPageWidth() {
        val seq = GameFlowSequence(3)
        val first = seq.accept(page(listOf(1, 1), 8))
        assertEquals(listOf(1), first.map { it.position })
        assertTrue(seq.accept(page(emptyList(), 8)).isEmpty())
        assertTrue(seq.hasMore)
        assertEquals(8, seq.accept(page(listOf(1, 9), 8)).single().position)
        assertFalse(seq.hasMore)
    }

    @Test fun sessionRecoveryDropsOldOrderingAndRestartsOnlyOnce() {
        for (reason in listOf("invalid", "expired")) {
            val error = """{"code":500,"message":"paging session $reason, please request from page 1"}"""
            val seq = GameFlowSequence(1)
            assertFalse(seq.restartAfterRejection(error))
            seq.accept(page(listOf(1), 3))
            assertFalse(seq.restartAfterRejection("""{"code":400,"message":"page size conflict"}"""))
            assertTrue(seq.restartAfterRejection(error))
            assertEquals("", seq.requestId)
            assertEquals(mapOf("page" to "1", "page_size" to "1"), seq.signedPageParams())
            val restarted = seq.accept(page(listOf(1), 3, "new")).single()
            assertEquals(1, restarted.position)
            assertEquals("new", restarted.game.requestId)
            assertFalse(seq.restartAfterRejection(error))
        }
    }

    @Test fun loopbackReceivesTheDocumentedFirstAndContinuationSignatures() {
        // Inspect the actual HTTP request captured by a local server.
        for (size in listOf(null, 1, 10, 50)) {
            val seq = GameFlowSequence(size)
            val width = size ?: 10
            for (pageNumber in 1..2) {
                val args = mapOf("slot_id" to "SLOT", "user_id" to "USER") + seq.signedPageParams()
                ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                    server.soTimeout = 3000
                    val lines = mutableListOf<String>()
                    val receiver = thread {
                        server.accept().use { socket ->
                            socket.soTimeout = 3000
                            val reader = socket.getInputStream().bufferedReader()
                            while (true) {
                                val line = reader.readLine()
                                if (line.isNullOrEmpty()) break
                                lines.add(line)
                            }
                            socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        }
                    }
                    val req = HttpUtil.componentRequest("http://127.0.0.1:${server.localPort}/slot", args,
                        null, seq.requestId.ifEmpty { null }, "1000", "CID", "fixture")
                    client.newCall(req).execute().use { assertEquals(200, it.code) }
                    receiver.join(3000)
                    val query = lines.first().substringAfter('?').substringBefore(' ').split('&').toSet()
                    val fields = mutableListOf("page=$pageNumber")
                    if (pageNumber == 1 && size != null) fields.add("page_size=$size")
                    fields.add("slot_id=SLOT")
                    val expectedQuery = fields + "user_id=USER" + if (pageNumber == 2) listOf("request_id=s") else emptyList()
                    assertEquals(expectedQuery.toSet(), query)
                    val signed = (fields + listOf("ts=1000", "user_id=USER")).joinToString("&")
                    fun digest(input: String) = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
                        .joinToString("") { "%02x".format(it) }
                    assertTrue(lines.contains("sign: " + digest("fixture$signed")))
                    assertTrue(lines.contains("sign-v2: " + digest("fixtureclient_id=CID&$signed")))
                }
                if (pageNumber == 1) seq.accept(page(listOf(1), width + 1))
            }
        }
    }

    private companion object { val client = OkHttpClient() }
}
