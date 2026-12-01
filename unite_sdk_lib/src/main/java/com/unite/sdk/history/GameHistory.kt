package com.unite.sdk.history

import java.net.URI
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** History identity. Browser-backed providers must preserve the actual origin and container. */
data class GameHistoryScope(
    val origin: String,
    val container: String,
    val clientId: String,
    val userId: String,
    val appId: String
) {
    companion object {
        fun fromUrl(url: String, container: String, clientId: String, userId: String, appId: String): GameHistoryScope? =
            runCatching {
                val uri = URI(url)
                val scheme = uri.scheme?.lowercase(Locale.ROOT)
                val host = uri.host?.lowercase(Locale.ROOT)
                if (scheme !in listOf("http", "https") || host.isNullOrBlank() || uri.rawUserInfo != null) return null
                val port = if (uri.port == -1) { if (scheme == "https") 443 else 80 } else uri.port
                if (port !in 1..65535 || container.isBlank()) return null
                GameHistoryScope("$scheme://$host:$port", container, clientId, userId, appId)
            }.getOrNull()
    }
}

sealed class GameHistoryResult {
    data class Data(val gameIds: List<String>, internal val snapshotToken: String? = null) : GameHistoryResult() {
        /** Last verified browser snapshot, not proof of the website's current contents. */
        var fromCache: Boolean = false
            internal set
    }
    data class Unavailable(val reason: String) : GameHistoryResult()
    data class Failure(val reason: String) : GameHistoryResult()
}

sealed class GameHistoryWriteResult {
    object Success : GameHistoryWriteResult()
    data class Unavailable(val reason: String) : GameHistoryWriteResult()
    data class Failure(val reason: String) : GameHistoryWriteResult()
}

/**
 * Optional history provider override. SDK init installs BrowserGameHistoryProvider.
 * CCT requires DAL and the configured website response protocol; cached results are marked.
 * LocalGameHistoryProvider remains an explicit legacy fallback, not website synchronization.
 *
 * Calls must return immediately, perform storage work asynchronously, and invoke the callback once.
 * Callbacks may arrive on any thread. recordOpen must not query network availability first.
 * Implementations must enforce client/user/app/origin isolation.
 * removeUnavailable may remove only queriedIds absent from returnedIds, atomically against the
 * latest state, preserving concurrently added records. Do not replace storage with returnedIds.
 */
interface GameHistoryProvider {
    fun read(scope: GameHistoryScope, callback: (GameHistoryResult) -> Unit)
    fun recordOpen(scope: GameHistoryScope, gameId: String, callback: (GameHistoryWriteResult) -> Unit)
    fun removeUnavailable(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>, callback: (GameHistoryWriteResult) -> Unit)
}

/** Callback/timeout dispatch shared by the built-in local store and optional overrides. */
object GameHistory {
    internal val halls = MerchantHallRegistry()
    @Volatile internal var provider: GameHistoryProvider? = null
    @Volatile internal var dispatch: ((() -> Unit) -> Unit) = { it() }
    @Volatile internal var timeoutMillis: Long = 10_000
    private val timer = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "unite-history-timeout").apply { isDaemon = true } }

    fun read(scope: GameHistoryScope, callback: (GameHistoryResult) -> Unit) {
        val once = once<GameHistoryResult>(callback, GameHistoryResult.Failure("History read timed out"))
        val current = provider ?: return once(GameHistoryResult.Unavailable("History provider is not initialized"))
        try { current.read(scope, once) }
        catch (_: Exception) { once(GameHistoryResult.Failure("History read failed")) }
    }

    fun recordOpen(scope: GameHistoryScope, gameId: String, callback: (GameHistoryWriteResult) -> Unit = {}) {
        write(callback) { current, done -> current.recordOpen(scope, gameId, done) }
    }

    fun removeUnavailable(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>, snapshotToken: String? = null, callback: (GameHistoryWriteResult) -> Unit) {
        write(callback) { current, done ->
            if (current is LocalGameHistoryProvider) current.removeWithSnapshot(scope, queriedIds.toList(), returnedIds.toList(), snapshotToken, done)
            else current.removeUnavailable(scope, queriedIds.toList(), returnedIds.toList(), done)
        }
    }

    private fun write(callback: (GameHistoryWriteResult) -> Unit, call: (GameHistoryProvider, (GameHistoryWriteResult) -> Unit) -> Unit) {
        val once = once<GameHistoryWriteResult>(callback, GameHistoryWriteResult.Failure("History write timed out"))
        val current = provider ?: return once(GameHistoryWriteResult.Unavailable("History provider is not initialized"))
        try { call(current, once) }
        catch (_: Exception) { once(GameHistoryWriteResult.Failure("History write failed")) }
    }

    private fun <T> once(callback: (T) -> Unit, timeout: T): (T) -> Unit {
        val delivered = AtomicBoolean(false)
        val timeoutTask = timer.schedule({
            if (delivered.compareAndSet(false, true)) dispatch { callback(timeout) }
        }, timeoutMillis, TimeUnit.MILLISECONDS)
        return { value ->
            if (delivered.compareAndSet(false, true)) {
                timeoutTask.cancel(false)
                dispatch { callback(value) }
            }
        }
    }
}
