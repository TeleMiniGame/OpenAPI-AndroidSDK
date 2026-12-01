package com.unite.sdk.history

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.browser.customtabs.*
import com.google.gson.Gson
import com.unite.sdk.game.GameLauncher
import com.unite.sdk.GameSlotSdk
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.UUID

/** CCT source identity must be authorized by DAL for the embedding app's package and certificate. */
class CctHistoryOptions(
    val sourceOrigin: String = "https://minigame.com",
    val targetOrigin: String = "https://minigame.com",
    val protocol: CctHistoryProtocol = GameHistoryListProtocol()
) {
    internal val source = origin(sourceOrigin)
    internal val target = origin(targetOrigin)
    companion object {
        private fun origin(value: String): String {
            val parsed = java.net.URI(value)
            require(parsed.scheme == "https" && parsed.rawQuery == null && parsed.rawFragment == null &&
                (parsed.rawPath.isNullOrEmpty() || parsed.rawPath == "/")) { "An HTTPS origin is required" }
            return requireNotNull(GameHistoryScope.fromUrl(value, "cct", "", "", "")).origin
        }
    }
}

/** Default: WebView storage plus read-only, DAL-validated CCT snapshots. No native click mirroring. */
class BrowserGameHistoryProvider(context: Context, private val options: CctHistoryOptions? = null) : GameHistoryProvider {
    private val app = context.applicationContext
    private val webReaders = linkedMapOf<String, WebViewLocalStorageHistoryProvider>()
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = app.getSharedPreferences("unite_sdk_cct_history", Context.MODE_PRIVATE)
    private var active: Connection? = null

    override fun read(scope: GameHistoryScope, callback: (GameHistoryResult) -> Unit) {
        handler.post {
            if (!scope.container.startsWith("cct:")) {
                if (!apiAllows(scope) || scope.container != "webview:${app.packageName}") {
                    callback(GameHistoryResult.Unavailable("No authenticated hall_url for this history origin"))
                } else {
                    val reader = webReaders.getOrPut(scope.origin) { WebViewLocalStorageHistoryProvider(app, setOf(scope.origin)) }
                    if (webReaders.size > 8) webReaders.remove(webReaders.keys.first())
                    val configuration = GameSlotSdk.historyConfigurationId()
                    reader.read(scope) { result ->
                        callback(if (configuration == GameSlotSdk.historyConfigurationId() && apiAllows(scope)) result
                            else GameHistoryResult.Unavailable("History configuration changed"))
                    }
                }
                return@post
            }
            if (!allowed(scope)) callback(GameHistoryResult.Unavailable("CCT history origin or browser owner differs"))
            else {
                val connection = active?.takeIf { it.scope == scope && it.current() }
                if (connection?.ready == true) connection.read(callback)
                else callback(cached(scope))
            }
        }
    }

    override fun recordOpen(scope: GameHistoryScope, gameId: String, callback: (GameHistoryWriteResult) -> Unit) =
        callback(GameHistoryWriteResult.Unavailable("Website history is read-only"))
    override fun removeUnavailable(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>, callback: (GameHistoryWriteResult) -> Unit) =
        callback(GameHistoryWriteResult.Unavailable("Website history is read-only"))

    internal fun close() { handler.post { active?.close() } }

    internal fun launch(context: Context, url: String, scope: GameHistoryScope, failed: () -> Unit) {
        handler.post {
            active?.close()
            if (!allowed(scope)) {
                launchTab(context, url, scope, null, failed)
            } else {
                Connection(context, url, scope, resolvedOptions(scope), failed).also { active = it; it.bind() }
            }
        }
    }

    private fun key(scope: GameHistoryScope): String = digest(listOf(source(scope), scope.origin, scope.container, scope.clientId, scope.userId, scope.appId))
    private fun ownerKey(scope: GameHistoryScope) = "owner:" + digest(listOf(source(scope), scope.origin, scope.container))
    private fun apiAllows(scope: GameHistoryScope): Boolean =
        scope.clientId == GameSlotSdk.client_id && scope.userId == GameSlotSdk.uid && scope.appId == GameSlotSdk.app_id &&
            GameHistory.halls.permits(GameSlotSdk.historyConfigurationId(), scope.origin)
    private fun source(scope: GameHistoryScope) = options?.source ?: scope.origin
    private fun resolvedOptions(scope: GameHistoryScope) = options ?: CctHistoryOptions(scope.origin, scope.origin)
    private fun allowed(scope: GameHistoryScope): Boolean =
        (if (options == null) apiAllows(scope) else scope.origin == options.target) &&
        scope.container.startsWith("cct:") && prefs.getString(ownerKey(scope), null).let { it == null || it == key(scope) }
    private fun cached(scope: GameHistoryScope): GameHistoryResult {
        if (!allowed(scope)) return GameHistoryResult.Unavailable("CCT browser owner differs")
        val raw = prefs.getString(key(scope), null) ?: return GameHistoryResult.Unavailable("No verified CCT history response; channel or website support unavailable")
        return runCatching { GameHistoryResult.Data(WebStorageSnapshot.decode(raw)).apply { fromCache = true } }
            .getOrElse { GameHistoryResult.Failure("Invalid CCT history cache") }
    }
    private fun save(scope: GameHistoryScope, ids: List<String>): Boolean {
        // Browser storage has no SDK-user partition. Bind it to its first confirmed SDK identity.
        synchronized(ownerLock) {
            if (!allowed(scope)) return false
            prefs.edit().putString(ownerKey(scope), key(scope))
                .putString(key(scope), Gson().toJson(ids.map { mapOf("id" to it) })).apply()
            return true
        }
    }

    private inner class Connection(context: Context, val url: String, val scope: GameHistoryScope, private val options: CctHistoryOptions, val failed: () -> Unit) : CustomTabsServiceConnection() {
        private val caller = WeakReference(context)
        private var bound = false
        private var closed = false
        private var launched = false
        private var validated = false
        private var navigated = false
        private var channelRequested = false
        var ready = false
            private set
        private var session: CustomTabsSession? = null
        private val configuration = GameSlotSdk.historyConfigurationId()
        private val exchange = CctHistoryExchange(options.protocol)
        private var waiting = false
        private val readers = mutableListOf<(GameHistoryResult) -> Unit>()
        private val launchDeadline = Runnable { if (!launched) { open(null); close() } }
        private val lifetime = Runnable { close() }
        private val validationDeadline = Runnable { if (!validated) close() }
        private val timeout = Runnable { waiting = false; exchange.cancel(); deliver(cached(scope)) }
        private val poll = object : Runnable {
            override fun run() {
                if (!current()) { close(); return }
                if (ready) request()
                handler.postDelayed(this, 2000)
            }
        }
        fun current(): Boolean = !closed && active === this && configuration == GameSlotSdk.historyConfigurationId() && allowed(scope) &&
            runCatching { GameLauncher.historyScope(app, url) == scope }.getOrDefault(false)
        private val callback = object : CustomTabsCallback() {
            override fun onRelationshipValidationResult(relation: Int, requestedOrigin: Uri, result: Boolean, extras: Bundle?) {
                handler.post {
                    if (!current() || relation != CustomTabsService.RELATION_USE_AS_ORIGIN ||
                        GameHistoryScope.fromUrl(requestedOrigin.toString(), "cct", "", "", "")?.origin != options.source) return@post
                    validated = result
                    if (result) { handler.removeCallbacks(validationDeadline); channel() } else close()
                }
            }
            override fun onNavigationEvent(navigationEvent: Int, extras: Bundle?) {
                handler.post {
                    if (!current()) return@post
                    when (navigationEvent) {
                        NAVIGATION_STARTED, NAVIGATION_FAILED, NAVIGATION_ABORTED -> { navigated = false; invalidate() }
                        NAVIGATION_FINISHED -> { navigated = true; channel() }
                        TAB_HIDDEN -> close()
                    }
                }
            }
            override fun onMessageChannelReady(extras: Bundle?) {
                handler.post {
                    if (current() && validated && navigated && channelRequested) { ready = true; request() }
                }
            }
            override fun onPostMessage(message: String, extras: Bundle?) {
                // No raw message logging: history is private browser data.
                if (message.length > 65536) return
                handler.post {
                    if (!current() || !ready || !validated || !channelRequested) return@post
                    val ids = exchange.receive(message, SystemClock.elapsedRealtime()) ?: return@post
                    if (!save(scope, ids)) return@post
                    waiting = false
                    handler.removeCallbacks(timeout)
                    deliver(GameHistoryResult.Data(ids))
                }
            }
        }
        fun bind() {
            handler.postDelayed(launchDeadline, 800)
            handler.postDelayed(lifetime, 30 * 60 * 1000L)
            bound = runCatching { CustomTabsClient.bindCustomTabsService(app, scope.container.removePrefix("cct:"), this) }.getOrDefault(false)
            if (!bound) { open(null); close() }
        }
        override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
            if (!current()) { close(); return }
            runCatching {
                client.warmup(0)
                session = client.newSession(callback)
                open(session)
                if (session?.validateRelationship(CustomTabsService.RELATION_USE_AS_ORIGIN, Uri.parse(options.source), null) != true) close()
                else handler.postDelayed(validationDeadline, 10000)
            }.onFailure { open(null); close() }
            if (!closed) handler.post(poll)
        }
        override fun onServiceDisconnected(name: ComponentName) { open(null); close() }
        override fun onBindingDied(name: ComponentName) { open(null); close() }
        override fun onNullBinding(name: ComponentName) { open(null); close() }
        private fun open(value: CustomTabsSession?) {
            if (launched || closed) return
            launched = true
            handler.removeCallbacks(launchDeadline)
            val ctx = caller.get()?.takeUnless { it is Activity && (it.isFinishing || it.isDestroyed) } ?: app
            launchTab(ctx, url, scope, value, failed)
            caller.clear()
        }
        private fun channel() {
            if (!current() || !validated || !navigated || channelRequested) return
            channelRequested = runCatching {
                session?.requestPostMessageChannel(Uri.parse(options.source), Uri.parse(options.target), Bundle()) == true
            }.getOrDefault(false)
        }
        fun read(callback: (GameHistoryResult) -> Unit) {
            if (readers.size >= 16) { callback(cached(scope)); return }
            readers += callback
            request()
        }
        private fun request() {
            if (!current() || !ready || waiting) return
            val message = runCatching { exchange.begin(UUID.randomUUID().toString(), SystemClock.elapsedRealtime() + 4000) }.getOrNull()
            if (message == null || message.length > 65536) { exchange.cancel(); deliver(cached(scope)); return }
            waiting = true
            val sent = runCatching { session?.postMessage(message, null) == CustomTabsService.RESULT_SUCCESS }.getOrDefault(false)
            if (sent) handler.postDelayed(timeout, 4000)
            else { waiting = false; exchange.cancel(); deliver(cached(scope)) }
        }
        private fun deliver(result: GameHistoryResult) {
            val pending = readers.toList(); readers.clear()
            pending.forEach { runCatching { it(result) } }
        }
        private fun invalidate() {
            ready = false; channelRequested = false; waiting = false; exchange.cancel()
            handler.removeCallbacks(timeout)
            deliver(cached(scope))
        }
        fun close() {
            if (closed) return
            closed = true
            invalidate()
            handler.removeCallbacks(launchDeadline); handler.removeCallbacks(lifetime); handler.removeCallbacks(poll); handler.removeCallbacks(validationDeadline)
            if (bound) runCatching { app.unbindService(this) }
            bound = false; session = null; caller.clear()
            if (active === this) active = null
        }
    }
    companion object {
        private val ownerLock = Any()
        private fun digest(fields: List<String>) = MessageDigest.getInstance("SHA-256")
            .digest(Gson().toJson(fields).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        private fun launchTab(context: Context, url: String, scope: GameHistoryScope, session: CustomTabsSession?, failed: () -> Unit) {
            runCatching {
                val tab = CustomTabsIntent.Builder(session).setShowTitle(true).build()
                tab.intent.setPackage(scope.container.removePrefix("cct:"))
                if (context !is Activity) tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                tab.launchUrl(context, Uri.parse(url))
            }.onFailure { failed() }
        }
    }
}
