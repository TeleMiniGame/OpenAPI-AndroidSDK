package com.unite.sdk.history

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.google.gson.Gson
import com.google.gson.JsonParser
import java.security.MessageDigest
import java.util.ArrayDeque

/**
 * Read-only adapter for minigame.com's existing gameHistoryList, in this app's WebView profile.
 * The local reader document loads no website, game, analytics or remote resource. It shares the
 * WebView origin's persisted DOM storage, NOT Chrome/CCT storage. No H5 protocol is invented.
 * Custom origins must be explicitly opted in and verified to use the same storage schema.
 * A profile's origin is pinned to its first SDK identity; identity changes fail closed.
 */
class WebViewLocalStorageHistoryProvider(
    context: Context,
    trustedOrigins: Set<String> = setOf("https://minigame.com", "https://chaorenjie.minigame.com")
) : GameHistoryProvider {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val origins = trustedOrigins.map { url ->
        requireNotNull(GameHistoryScope.fromUrl(url, "webview:${app.packageName}", "", "", "")) {
            "Invalid trusted history origin"
        }.origin.also { require(it.startsWith("https://")) { "History requires HTTPS" } }
    }.toSet()
    private val owners = app.getSharedPreferences("unite_sdk_web_history_owners", Context.MODE_PRIVATE)
    private data class Read(val scope: GameHistoryScope, val callback: (GameHistoryResult) -> Unit)
    private val queue = ArrayDeque<Read>()
    private var busy = false

    override fun read(scope: GameHistoryScope, callback: (GameHistoryResult) -> Unit) {
        main.post {
            if (scope.container != "webview:${app.packageName}" || scope.origin !in origins) {
                callback(GameHistoryResult.Unavailable("No verified history reader for this origin/container"))
            } else if (queue.size >= 16) {
                callback(GameHistoryResult.Unavailable("History reader is busy"))
            } else {
                queue.add(Read(scope, callback))
                next()
            }
        }
    }

    // The actual website records successful page entry. Native attempted opens must not reorder it.
    override fun recordOpen(scope: GameHistoryScope, gameId: String, callback: (GameHistoryWriteResult) -> Unit) =
        callback(GameHistoryWriteResult.Unavailable("Website owns game history"))

    // Missing API details never authorize deleting a shared website record.
    override fun removeUnavailable(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>, callback: (GameHistoryWriteResult) -> Unit) =
        callback(GameHistoryWriteResult.Unavailable("Website history is read-only"))

    @SuppressLint("SetJavaScriptEnabled")
    private fun next() {
        if (busy || queue.isEmpty()) return
        val read = queue.removeFirst()
        val scope = read.scope
        val ownerKey = hash(scope.origin)
        val owner = hash(Gson().toJson(listOf(scope.clientId, scope.userId, scope.appId)))
        val previous = runCatching { owners.getString(ownerKey, null) }.getOrElse {
            read.callback(GameHistoryResult.Failure("History ownership metadata unavailable"))
            next()
            return
        }
        if (previous != null && previous != owner) {
            read.callback(GameHistoryResult.Unavailable("WebView profile belongs to a different SDK identity"))
            next()
            return
        }
        busy = true
        var reader: WebView? = null
        var finished = false
        lateinit var timeout: Runnable
        fun finish(result: GameHistoryResult) {
            if (finished) return
            finished = true
            main.removeCallbacks(timeout)
            reader?.let { runCatching { it.stopLoading(); it.destroy() } }
            busy = false
            try { read.callback(result) } finally { next() }
        }
        timeout = Runnable { finish(GameHistoryResult.Failure("WebView history read timed out")) }
        main.postDelayed(timeout, 4000)
        try {
            reader = WebView(app).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.blockNetworkLoads = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                webViewClient = object : WebViewClient() {
                    private var evaluated = false
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = true
                    @Deprecated("Required for API 21-23")
                    override fun shouldOverrideUrlLoading(view: WebView?, url: String?) = true
                    override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                        finish(GameHistoryResult.Failure("WebView history renderer unavailable"))
                        return true
                    }
                    override fun onPageFinished(view: WebView, url: String?) {
                        if (evaluated || finished) return
                        evaluated = true
                        view.evaluateJavascript(READ_SCRIPT) { encoded ->
                            if (finished) return@evaluateJavascript
                            val result = runCatching {
                                require(encoded.length <= 400000)
                                val envelope = JsonParser.parseString(JsonParser.parseString(encoded).asString).asJsonObject
                                require(envelope.get("ok")?.asBoolean == true)
                                val origin = GameHistoryScope.fromUrl(envelope.get("origin").asString, scope.container,
                                    scope.clientId, scope.userId, scope.appId)?.origin
                                require(origin == scope.origin)
                                val raw = envelope.get("raw")
                                val ids = WebStorageSnapshot.decode(if (raw.isJsonNull) null else raw.asString)
                                // No local game history migration/write: old prefs remain intact and cannot resurrect deletions.
                                synchronized(ownerLock) {
                                    val current = owners.getString(ownerKey, null)
                                    require(current == null || current == owner)
                                    if (current == null) check(owners.edit().putString(ownerKey, owner).commit())
                                }
                                GameHistoryResult.Data(ids)
                            }.getOrElse { GameHistoryResult.Failure("WebView history snapshot unavailable or invalid") }
                            finish(result)
                        }
                    }
                }
                loadDataWithBaseURL(scope.origin + "/", "<!doctype html><meta charset='utf-8'><title>Local history reader</title>",
                    "text/html", "UTF-8", null)
            }
        } catch (_: Exception) {
            finish(GameHistoryResult.Failure("WebView history reader unavailable"))
        }
    }

    private fun hash(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    companion object {
        private val ownerLock = Any()
        // SDK-owned document only, top-frame expression only, fixed key only; no JS interface or native methods exposed.
        private const val READ_SCRIPT = """(function(){try{var v=localStorage.getItem('gameHistoryList');if(v!==null&&v.length>65536)return JSON.stringify({ok:false});return JSON.stringify({ok:true,origin:location.origin,raw:v});}catch(e){return JSON.stringify({ok:false});}})()"""
    }
}
