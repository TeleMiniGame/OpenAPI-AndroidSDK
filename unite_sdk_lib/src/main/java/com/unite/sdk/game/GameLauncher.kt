package com.unite.sdk.game

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.WebActivity
import com.unite.sdk.R
import com.unite.sdk.view.components.ComponentStrings
import com.unite.sdk.history.GameHistory
import com.unite.sdk.history.GameHistoryScope
import com.unite.sdk.history.LocalGameHistoryProvider
import com.unite.sdk.history.BrowserGameHistoryProvider
import com.unite.sdk.slot.SlotListener
import com.unite.sdk.slot.GameCenterEntry
import com.unite.sdk.slot.GameDetail
import com.unite.sdk.slot.GameSlot

object GameLauncher {
    private val policy = GameOpenPolicy()
    @Volatile private var resetBrowserSelection = false
    @Volatile private var webViewActivity: Class<out WebActivity> = WebActivity::class.java

    /** Optional host WebView UI. Register the subclass as a non-exported activity. */
    @JvmStatic
    fun setWebViewActivity(activity: Class<out WebActivity>?) {
        webViewActivity = activity ?: WebActivity::class.java
    }

    internal class GameCallbacks(val slot: GameSlot, val listener: SlotListener)
    private val pendingCallbacks = java.util.concurrent.ConcurrentHashMap<String, GameCallbacks>()
    internal fun takeCallbacks(intent: Intent): GameCallbacks? =
        intent.getStringExtra("GAME_SESSION")?.let { pendingCallbacks.remove(it) }

    fun openGame(context: Context, gs: GameSlot, listener: SlotListener?) {
        launch(context, gs.clickUrl, gs, listener)
    }

    internal const val HALL_SLOT = "com.unite.sdk.HALL_SLOT"
    internal const val HALL_ENTRY = "com.unite.sdk.HALL_ENTRY"

    internal fun openHall(context: Context, entry: GameCenterEntry, listener: SlotListener?) {
        launch(context, entry.url, GameSlot.gameCenter(entry.url), listener, entry)
    }

    /** Reopen a previously saved game without generating another component click. */
    fun openSavedGame(context: Context, id: String, title: String, url: String) {
        openGame(context, GameSlot(id, GameDetail().copy(name = title), url), null)
    }

    /** Hall/history navigation has no synthetic game ID, game lifecycle callback or history record. */
    fun openUrl(context: Context, url: String) { launch(context, url, null, null) }

    internal fun setOpenMode(mode: GameOpenMode) { policy.mode = mode }
    internal fun useNewIntegrationDefaults() { policy.forNewIntegration() }
    internal fun setBrowserPackage(packageName: String?) {
        policy.browserPackage = packageName?.trim()?.takeIf { it.isNotEmpty() }
        resetBrowserSelection = policy.browserPackage == null
    }

    internal fun installHistoryDispatcher() {
        val handler = Handler(Looper.getMainLooper())
        GameHistory.dispatch = { action -> handler.post { action() }; Unit }
    }

    /** Built-in local history can be read even when no browser is installed. */
    fun historyDataScope(context: Context, url: String): GameHistoryScope? {
        if (GameHistory.provider is LocalGameHistoryProvider) {
            installHistoryDispatcher()
            return GameHistoryScope.fromUrl(url, "native:${context.applicationContext.packageName}", GameSlotSdk.client_id, GameSlotSdk.uid, GameSlotSdk.app_id)
        }
        return historyScope(context, url)
    }

    /** Resolves the same origin/container used for navigation. Null means no usable navigation target. */
    fun historyScope(context: Context, url: String): GameHistoryScope? {
        installHistoryDispatcher()
        val container = when (policy.mode) {
            GameOpenMode.WEB_VIEW -> "webview:${context.applicationContext.packageName}"
            GameOpenMode.CUSTOM_TAB -> {
                // This stores browser configuration only, never game history. Do not silently replace
                // a pinned browser when it disappears: opening must fail rather than switch storage.
                val prefs = context.applicationContext.getSharedPreferences("unite_sdk_browser", Context.MODE_PRIVATE)
                if (resetBrowserSelection) {
                    prefs.edit().remove("package").apply()
                    resetBrowserSelection = false
                }
                val browser = policy.selectBrowser(prefs.getString("package", null), { selected ->
                    if (prefs.getString("package", null) != selected) prefs.edit().putString("package", selected).apply()
                }) { CustomTabsClient.getPackageName(context, emptyList()) } ?: return null
                "cct:$browser"
            }
        }
        return GameHistoryScope.fromUrl(url, container, GameSlotSdk.client_id, GameSlotSdk.uid, GameSlotSdk.app_id)
    }

    private fun launch(context: Context, url: String, slot: GameSlot?, listener: SlotListener?, hall: GameCenterEntry? = null) {
        val scope = runCatching { historyScope(context, url) }.getOrNull()
        if (scope == null) {
            showOpenFailure(context)
            return
        }
        val provider = GameHistory.provider
        val realGameId = slot?.id?.takeIf { it.isNotBlank() && it != GameSlot.GAME_CENTER_CONTENT_ID }
        // Record in click order off the UI thread; persistence failure never blocks navigation.
        if (provider != null && realGameId != null) {
            GameHistory.recordOpen(scope, realGameId)
        }
        try {
            if (scope.container.startsWith("cct:")) {
                if (provider is BrowserGameHistoryProvider) {
                    val appContext = context.applicationContext
                    provider.launch(context, url, scope) { showOpenFailure(appContext) }
                    return
                }
                // CCT cannot supply WebView game lifecycle callbacks. Never retain this listener.
                val tab = CustomTabsIntent.Builder().setShowTitle(true).build()
                tab.intent.setPackage(scope.container.removePrefix("cct:"))
                if (context !is Activity) tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                tab.launchUrl(context, Uri.parse(url))
            } else {
                openInBrowser(context, url, slot, listener, hall)
            }
        } catch (_: Exception) {
            showOpenFailure(context)
        }
    }

    private fun showOpenFailure(context: Context) {
        Handler(Looper.getMainLooper()).post {
            val app = context.applicationContext
            val text = ComponentStrings.text(app, R.string.unite_game_open_failed)
            Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openInBrowser(context: Context, url: String, slot: GameSlot?, listener: SlotListener?, hall: GameCenterEntry?) {
        val intent = Intent(context, webViewActivity)
        intent.putExtra("URL", url)
        if (hall != null) {
            intent.putExtra(HALL_SLOT, hall.slotId)
            intent.putExtra(HALL_ENTRY, hall.saveState())
        }
        if (slot != null && slot.id != GameSlot.GAME_CENTER_CONTENT_ID) {
            intent.putExtra("GAME_ID", slot.id)
            intent.putExtra("GAME_TITLE", slot.title)
            intent.putExtra("GAME_ICON", slot.icon)
        }
        val session = if (slot != null && listener != null) {
            java.util.UUID.randomUUID().toString().also {
                pendingCallbacks[it] = GameCallbacks(slot, listener)
                intent.putExtra("GAME_SESSION", it)
            }
        } else null
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (failure: Exception) {
            session?.let { pendingCallbacks.remove(it) }
            throw failure
        }
    }
}
