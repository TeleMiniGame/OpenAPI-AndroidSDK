package com.unite.sdk.history

import org.junit.Assert.*
import org.junit.Test

class LocalGameHistoryProviderTest {
    private class MemoryStorage : LocalHistoryStorage {
        val values = mutableMapOf<String, String>()
        @Synchronized override fun read(key: String): String? = values[key]
        @Synchronized override fun update(key: String, transform: (String?) -> String) { values[key] = transform(values[key]) }
    }
    private val scope = GameHistoryScope("https://games.example:443", "webview:app", "client", "user", "app")
    private fun read(provider: LocalGameHistoryProvider, target: GameHistoryScope = scope): GameHistoryResult.Data {
        var result: GameHistoryResult? = null
        provider.read(target) { result = it }
        return result as GameHistoryResult.Data
    }
    private fun ids(provider: LocalGameHistoryProvider, target: GameHistoryScope = scope) = read(provider, target).gameIds

    @Test fun persistsAcrossInstancesAndSharesContainersButIsolatesUsersAndOrigins() {
        val store = MemoryStorage()
        LocalGameHistoryProvider(store) { 100L }.recordOpen(scope, "first") {}
        val restarted = LocalGameHistoryProvider(store) { 200L }
        assertEquals(listOf("first"), ids(restarted, scope.copy(container = "cct:browser")))
        assertTrue(ids(restarted, scope.copy(userId = "other")).isEmpty())
        assertTrue(ids(restarted, scope.copy(clientId = "other")).isEmpty())
        assertTrue(ids(restarted, scope.copy(appId = "other")).isEmpty())
        assertTrue(ids(restarted, scope.copy(origin = "https://other.example:443")).isEmpty())
    }

    @Test fun deduplicatesMovesToFrontAndRetainsLatestTwenty() {
        val store = MemoryStorage()
        val provider = LocalGameHistoryProvider(store) { 100L }
        (1..25).forEach { provider.recordOpen(scope, "g$it") {} }
        provider.recordOpen(scope, "g10") {}
        assertEquals(20, ids(provider).size)
        assertEquals("g10", ids(provider).first())
        assertEquals(1, ids(provider).count { it == "g10" })
        assertFalse(ids(provider).contains("g1"))
        assertTrue(store.values.values.single().contains("openedAt"))
    }

    @Test fun unavailableRemovalKeepsConcurrentNewAndReplayedGames() {
        val provider = LocalGameHistoryProvider(MemoryStorage()) { 100L }
        provider.recordOpen(scope, "gone") {}
        provider.recordOpen(scope, "replayed") {}
        val queried = read(provider)
        provider.recordOpen(scope, "new") {}
        provider.recordOpen(scope, "replayed") {}
        provider.removeWithSnapshot(scope, queried.gameIds, emptyList(), queried.snapshotToken) {}
        assertEquals(listOf("replayed", "new"), ids(provider))
    }

    @Test fun persistenceFailureIsReportedWithoutThrowing() {
        val provider = LocalGameHistoryProvider(object : LocalHistoryStorage {
            override fun read(key: String): String? = null
            override fun update(key: String, transform: (String?) -> String) { error("disk failure") }
        }) { 100L }
        provider.recordOpen(scope, "game") { assertTrue(it is GameHistoryWriteResult.Failure) }
    }

    @Test fun secondReadCannotLetAnOlderResponseDeleteAReplay() {
        val provider = LocalGameHistoryProvider(MemoryStorage()) { 100L }
        provider.recordOpen(scope, "game") {}
        val oldQuery = read(provider)
        provider.recordOpen(scope, "game") {}
        val newQuery = read(provider)
        provider.removeWithSnapshot(scope, oldQuery.gameIds, emptyList(), oldQuery.snapshotToken) {}
        assertEquals(listOf("game"), ids(provider))
        provider.removeWithSnapshot(scope, newQuery.gameIds, emptyList(), newQuery.snapshotToken) {}
        assertTrue(ids(provider).isEmpty())
    }

    @Test fun snapshotsAreRequestSpecificSingleUseAndScopeBound() {
        val provider = LocalGameHistoryProvider(MemoryStorage()) { 100L }
        provider.recordOpen(scope, "game") {}
        val queryA = read(provider)
        val queryB = read(provider)
        assertNotEquals(queryA.snapshotToken, queryB.snapshotToken)
        provider.removeWithSnapshot(scope.copy(userId = "other"), queryA.gameIds, emptyList(), queryA.snapshotToken) {}
        assertEquals(listOf("game"), ids(provider))
        provider.removeWithSnapshot(scope, queryB.gameIds, emptyList(), queryB.snapshotToken) {}
        provider.recordOpen(scope, "game") {}
        provider.removeWithSnapshot(scope, queryB.gameIds, emptyList(), queryB.snapshotToken) {}
        assertEquals(listOf("game"), ids(provider))
    }

    @Test fun olderSnapshotDoesNotDeleteReaddedGameWhenClockHasNotAdvanced() {
        val provider = LocalGameHistoryProvider(MemoryStorage()) { 100L }
        provider.recordOpen(scope, "game") {}
        val old = read(provider)
        val newer = read(provider)
        provider.removeWithSnapshot(scope, newer.gameIds, emptyList(), newer.snapshotToken) {}
        provider.recordOpen(scope, "game") {}
        provider.removeWithSnapshot(scope, old.gameIds, emptyList(), old.snapshotToken) {}
        assertEquals(listOf("game"), ids(provider))
    }

    @Test fun missingEvictedAndInvalidSnapshotQueriesFailWithoutDeletingData() {
        val provider = LocalGameHistoryProvider(MemoryStorage()) { 100L }
        provider.recordOpen(scope, "game") {}
        val oldest = read(provider)
        repeat(64) { read(provider) }
        provider.removeWithSnapshot(scope, oldest.gameIds, emptyList(), oldest.snapshotToken) { assertTrue(it is GameHistoryWriteResult.Failure) }
        provider.removeWithSnapshot(scope, listOf("game"), emptyList(), null) { assertTrue(it is GameHistoryWriteResult.Failure) }
        val valid = read(provider)
        provider.removeWithSnapshot(scope, listOf("unknown"), emptyList(), valid.snapshotToken) { assertTrue(it is GameHistoryWriteResult.Failure) }
        val another = read(provider)
        provider.removeWithSnapshot(scope, another.gameIds, listOf("unknown"), another.snapshotToken) { assertTrue(it is GameHistoryWriteResult.Failure) }
        assertEquals(listOf("game"), ids(provider))
    }

    @Test fun sharedFacadeRoutesLocalCleanupThroughItsSnapshotToken() {
        val provider = LocalGameHistoryProvider(MemoryStorage()) { 100L }
        provider.recordOpen(scope, "game") {}
        val query = read(provider)
        GameHistory.provider = provider
        try {
            GameHistory.removeUnavailable(scope, query.gameIds, emptyList(), snapshotToken = query.snapshotToken) { assertTrue(it is GameHistoryWriteResult.Success) }
            assertTrue(ids(provider).isEmpty())
        } finally { GameHistory.provider = null }
    }

    @Test fun dispatchedOperationsDoNotTouchStorageBeforeWorkerRunsAndKeepClickOrder() {
        val work = java.util.ArrayDeque<() -> Unit>()
        val store = MemoryStorage()
        val provider = LocalGameHistoryProvider(store, { work.addLast(it) }) { 100L }
        provider.recordOpen(scope, "first") {}
        provider.recordOpen(scope, "second") {}
        var result: GameHistoryResult? = null
        provider.read(scope) { result = it }
        assertTrue(store.values.isEmpty())
        assertNull(result)
        while (work.isNotEmpty()) work.removeFirst().invoke()
        assertEquals(listOf("second", "first"), (result as GameHistoryResult.Data).gameIds)
    }
}
