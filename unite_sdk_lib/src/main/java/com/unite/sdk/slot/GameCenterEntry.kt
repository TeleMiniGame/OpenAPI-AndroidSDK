package com.unite.sdk.slot

import android.os.Bundle
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.network.SlotApi
import com.unite.sdk.tracking.TrackingReporter
import java.net.URI

/** Standard gameCenter entry for hosts that display the hall in their own WebView. Use on the main thread. */
class GameCenterEntry private constructor(
    private val slotId: String, val url: String, private val scope: String
) {
    private var opened = false
    private var shown = false

    fun reportOpen() {
        if (opened || !isCurrent()) return
        opened = true
        TrackingReporter.reportClick(GameSlot.gameCenter(url), slotId = slotId)
    }

    fun reportImpression() {
        if (shown || !isCurrent()) return
        shown = true
        val id = GameSlot.GAME_CENTER_CONTENT_ID
        TrackingReporter.reportImpression(listOf(id), slotIds = mapOf(id to slotId))
    }

    fun isCurrent() = GameSlotSdk.isInitialized() && scope == GameSlotSdk.historyConfigurationId()

    /** For the hosting Android component's private instance state. */
    fun saveState() = Bundle().apply {
        putString("slot", slotId)
        putString("scope", scope)
        putString("url", url)
        putBoolean("opened", opened)
        putBoolean("shown", shown)
    }

    companion object {
        @JvmStatic fun load(slotId: String, callback: (Result<GameCenterEntry>) -> Unit) {
            if (slotId.isBlank() || !GameSlotSdk.isInitialized()) {
                callback(Result.failure(IllegalStateException("GameCenter is not configured")))
                return
            }
            val scope = GameSlotSdk.historyConfigurationId()
            SlotApi.loadHallUrl(slotId) { result ->
                callback(result.mapCatching { url ->
                    require(isWebUrl(url)) { "Invalid gameCenter hall_url" }
                    check(scope == GameSlotSdk.historyConfigurationId()) { "GameCenter configuration changed" }
                    GameCenterEntry(slotId, url, scope)
                })
            }
        }

        /** Restore only state produced by [saveState] for the same merchant, SDK configuration and slot. */
        @JvmStatic fun restore(slotId: String, state: Bundle?): GameCenterEntry? {
            if (state == null || !GameSlotSdk.isInitialized() || state.getString("slot") != slotId) return null
            val url = state.getString("url") ?: return null
            val scope = GameSlotSdk.historyConfigurationId()
            if (state.getString("scope") != scope || !isWebUrl(url)) return null
            return GameCenterEntry(slotId, url, scope).apply {
                opened = state.getBoolean("opened")
                shown = state.getBoolean("shown")
            }
        }

        /** Accept absolute HTTP(S) web URLs without credentials, ambiguous slashes or invalid ports. */
        @JvmStatic fun isWebUrl(value: String?): Boolean {
            if (value.isNullOrBlank() || '\\' in value) return false
            val uri = runCatching { URI(value) }.getOrNull() ?: return false
            return (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
                !uri.host.isNullOrBlank() && uri.rawUserInfo == null && (uri.port == -1 || uri.port in 1..65535)
        }
    }
}
