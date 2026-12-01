package com.unite.sdk.history

import org.junit.Assert.*
import org.junit.After
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class GameHistoryTest {
    private val scope = GameHistoryScope.fromUrl("https://Games.example:443/en/play?a=1", "webview", "client", "user", "app")!!

    @After fun reset() { GameHistory.provider = null; GameHistory.timeoutMillis = 10_000 }

    @Test fun unresponsiveProviderTimesOutAsFailure() {
        GameHistory.timeoutMillis = 30
        GameHistory.provider = object : GameHistoryProvider {
            override fun read(scope: GameHistoryScope, callback: (GameHistoryResult) -> Unit) {}
            override fun recordOpen(scope: GameHistoryScope, gameId: String, callback: (GameHistoryWriteResult) -> Unit) {}
            override fun removeUnavailable(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>, callback: (GameHistoryWriteResult) -> Unit) {}
        }
        val done = CountDownLatch(1)
        var result: GameHistoryResult? = null
        GameHistory.read(scope) { result = it; done.countDown() }
        assertTrue(done.await(2, TimeUnit.SECONDS))
        assertTrue(result is GameHistoryResult.Failure)
    }

    @Test fun originNormalizesDefaultPortAndRejectsNonWebUrls() {
        assertEquals("https://games.example:443", scope.origin)
        assertNull(GameHistoryScope.fromUrl("file:///secret", "webview", "c", "u", "a"))
        assertNotEquals(scope, scope.copy(container = "cct:browser"))
        assertNotEquals(scope, scope.copy(userId = "other"))
    }

    @Test fun missingBridgeIsUnavailableNotEmptyHistory() {
        var result: GameHistoryResult? = null
        GameHistory.read(scope) { result = it }
        assertTrue(result is GameHistoryResult.Unavailable)
    }

    @Test fun providerExceptionsAreFailures() {
        GameHistory.provider = object : GameHistoryProvider {
            override fun read(scope: GameHistoryScope, callback: (GameHistoryResult) -> Unit) { error("bridge error") }
            override fun recordOpen(scope: GameHistoryScope, gameId: String, callback: (GameHistoryWriteResult) -> Unit) { error("bridge error") }
            override fun removeUnavailable(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>, callback: (GameHistoryWriteResult) -> Unit) { error("bridge error") }
        }
        GameHistory.read(scope) { assertTrue(it is GameHistoryResult.Failure) }
        GameHistory.recordOpen(scope, "game") { assertTrue(it is GameHistoryWriteResult.Failure) }
    }

    @Test fun removalPassesQuerySnapshotWithoutDiscardingConcurrentAdditions() {
        val existing = mutableListOf("newly-played", "gone", "valid")
        GameHistory.provider = object : GameHistoryProvider {
            override fun read(scope: GameHistoryScope, callback: (GameHistoryResult) -> Unit) = callback(GameHistoryResult.Data(existing.toList()))
            override fun recordOpen(scope: GameHistoryScope, gameId: String, callback: (GameHistoryWriteResult) -> Unit) = callback(GameHistoryWriteResult.Success)
            override fun removeUnavailable(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>, callback: (GameHistoryWriteResult) -> Unit) {
                existing.removeAll(queriedIds.toSet() - returnedIds.toSet())
                callback(GameHistoryWriteResult.Success)
            }
        }
        GameHistory.removeUnavailable(scope, listOf("gone", "valid"), listOf("valid")) {}
        GameHistory.read(scope) { assertEquals(listOf("newly-played", "valid"), (it as GameHistoryResult.Data).gameIds) }
    }
}
