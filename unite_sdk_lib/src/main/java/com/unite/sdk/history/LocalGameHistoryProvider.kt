package com.unite.sdk.history

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonParser
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.UUID

/** Storage update must atomically read, transform and persist under one lock. */
internal interface LocalHistoryStorage {
    fun read(key: String): String?
    fun update(key: String, transform: (String?) -> String)
}

private class PreferencesHistoryStorage(context: Context) : LocalHistoryStorage {
    private val prefs = context.applicationContext.getSharedPreferences("unite_sdk_game_history", Context.MODE_PRIVATE)
    override fun read(key: String): String? = synchronized(lock) { prefs.getString(key, null) }
    override fun update(key: String, transform: (String?) -> String) {
        synchronized(lock) {
            val value = transform(prefs.getString(key, null))
            check(prefs.edit().putString(key, value).commit()) { "History persistence failed" }
        }
    }
    companion object { private val lock = Any() }
}

/**
 * Built-in app history: the latest 20 game IDs and open times, persisted in SharedPreferences.
 * Isolated by client/user/app/origin. WebView and CCT deliberately share the same app record.
 * No H5 storage, bridge, browser session or network availability query is required.
 */
class LocalGameHistoryProvider internal constructor(
    private val storage: LocalHistoryStorage,
    private val dispatch: (() -> Unit) -> Unit = { it() },
    private val clock: () -> Long
) : GameHistoryProvider {
    constructor(context: Context) : this(PreferencesHistoryStorage(context), { action -> ioExecutor.execute(action) }, System::currentTimeMillis)

    companion object {
        private val ioExecutor = Executors.newSingleThreadExecutor { task ->
            Thread(task, "unite-local-history").apply { isDaemon = true }
        }
    }

    private data class Entry(val id: String, val openedAt: Long, val revision: String = UUID.randomUUID().toString())
    private data class Snapshot(val scopeKey: String, val versions: Map<String, String>)
    private val gson = Gson()
    private val snapshots = object : LinkedHashMap<String, Snapshot>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Snapshot>?): Boolean = size > 64
    }

    override fun read(scope: GameHistoryScope, callback: (GameHistoryResult) -> Unit) {
        dispatch {
            val result = runCatching {
                val key = key(scope)
                val entries = decode(storage.read(key))
                val token = UUID.randomUUID().toString()
                synchronized(snapshots) {
                    snapshots[token] = Snapshot(key, entries.associate { it.id to it.revision })
                }
                GameHistoryResult.Data(entries.map { it.id }, token)
            }.getOrElse { GameHistoryResult.Failure("Local history could not be read") }
            callback(result)
        }
    }

    override fun recordOpen(scope: GameHistoryScope, gameId: String, callback: (GameHistoryWriteResult) -> Unit) {
        dispatch {
            val result = runCatching {
                require(gameId.isNotBlank())
                storage.update(key(scope)) { raw ->
                    val current = decode(raw)
                    // Monotonic within this scope even if two clicks share a millisecond or clock rolls back.
                    val openedAt = maxOf(clock(), (current.maxOfOrNull { it.openedAt } ?: 0L) + 1L)
                    gson.toJson((listOf(Entry(gameId, openedAt)) + current.filterNot { it.id == gameId }).take(20))
                }
                GameHistoryWriteResult.Success
            }.getOrElse { GameHistoryWriteResult.Failure("Local history could not be saved") }
            callback(result)
        }
    }

    override fun removeUnavailable(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>, callback: (GameHistoryWriteResult) -> Unit) {
        callback(GameHistoryWriteResult.Failure("Local history cleanup requires its read snapshot"))
    }

    internal fun removeWithSnapshot(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>, snapshotToken: String?, callback: (GameHistoryWriteResult) -> Unit) {
        val queried = queriedIds.toSet()
        val returned = returnedIds.toSet()
        dispatch {
            val result = runCatching {
                val key = key(scope)
                val unavailable = queried - returned
                val snapshot = synchronized(snapshots) { snapshots.remove(snapshotToken) }
                require(snapshot != null && snapshot.scopeKey == key) { "Invalid history snapshot" }
                require(snapshot.versions.keys.containsAll(queried) && queried.containsAll(returned)) { "Invalid query snapshot" }
                storage.update(key) { raw ->
                    // Unique revisions also protect a delete/re-add within the same clock tick.
                    gson.toJson(decode(raw).filterNot { it.id in unavailable && snapshot.versions[it.id] == it.revision })
                }
                GameHistoryWriteResult.Success
            }.getOrElse { GameHistoryWriteResult.Failure("Local history could not be updated") }
            callback(result)
        }
    }

    private fun key(scope: GameHistoryScope): String {
        val identity = gson.toJson(listOf(scope.clientId, scope.userId, scope.appId, scope.origin))
        return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun decode(raw: String?): List<Entry> {
        if (raw == null) return emptyList()
        return JsonParser.parseString(raw).asJsonArray.map { item ->
            val entry = item.asJsonObject
            val openedAt = entry["openedAt"].asLong
            Entry(entry["id"].asString, openedAt, entry["revision"]?.asString ?: "legacy:$openedAt").also { require(it.id.isNotBlank()) }
        }.distinctBy { it.id }.take(20)
    }
}
