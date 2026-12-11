package com.unite.sdk.slot

import android.os.Bundle
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.network.SlotApi
import com.unite.sdk.tracking.ImpressionPage
import com.unite.sdk.tracking.TrackingReporter
import java.net.URI

internal data class HallAddress(val url: String, val receivedAt: Long) {
    fun isFresh(now: Long): Boolean = receivedAt > 0 && now >= receivedAt && now - receivedAt < 86_400_000L
}

/** Standard gameCenter entry for hosts that display the hall in their own WebView. Use on the main thread. */
class GameCenterEntry private constructor(
    internal val slotId: String, private val address: HallAddress, private val scope: String
) {
    val url: String get() = address.url
    private var opened = false
    private var shown = false

    fun reportOpen() {
        if (opened || !isCurrent()) return
        opened = true
        TrackingReporter.reportClick(GameSlot.gameCenter(url), slotId = slotId)
    }

    fun reportImpression() {
        if (shown || !belongsToCurrentScope()) return
        sendImpression()
    }

    /** Report after the hall meets the visibility threshold within the host's logical page. */
    fun reportImpression(page: ImpressionPage) {
        if (belongsToCurrentScope() && page.first(slotId, GameSlot.GAME_CENTER_CONTENT_ID)) sendImpression()
    }

    private fun sendImpression() {
        shown = true
        val id = GameSlot.GAME_CENTER_CONTENT_ID
        TrackingReporter.reportImpression(listOf(id), slotIds = mapOf(id to slotId))
    }

    private fun belongsToCurrentScope() = GameSlotSdk.isInitialized() && scope == currentScope()

    fun isCurrent(): Boolean {
        if (!belongsToCurrentScope() || !address.isFresh(System.currentTimeMillis())) return false
        // A forced refresh by another host (or before process death) can supersede a young saved entry.
        val latest = SlotApi.cachedHall(slotId, scope, 86_400_000)
        return latest == null || latest.receivedAt < address.receivedAt || latest.url == url
    }

    /** Whether an existing WebView belongs to this exact merchant, slot and complete entry URL. */
    fun hasSameDestination(other: GameCenterEntry?) =
        other != null && scope == other.scope && slotId == other.slotId && url == other.url

    /** For the hosting Android component's private instance state. */
    fun saveState() = Bundle().apply {
        putString("slot", slotId)
        putString("scope", scope)
        putString("url", url)
        putLong("receivedAt", address.receivedAt)
        putBoolean("opened", opened)
        putBoolean("shown", shown)
    }

    companion object {
        internal fun currentScope() = listOf(GameSlotSdk.historyConfigurationId(), GameSlotSdk.app_version,
            com.unite.sdk.utils.Device.getLanguage(), com.unite.sdk.utils.Device.getCountry()).joinToString("|")

        @JvmStatic fun load(slotId: String, callback: (Result<GameCenterEntry>) -> Unit) {
            resolve(slotId, null, false, callback)
        }

        /** Call on entry, including re-entry. A user retry must set forceRefresh to true. */
        @JvmStatic fun resolve(slotId: String, previous: GameCenterEntry?, forceRefresh: Boolean,
                               callback: (Result<GameCenterEntry>) -> Unit) {
            if (slotId.isBlank() || !GameSlotSdk.isInitialized()) {
                callback(Result.failure(IllegalStateException("GameCenter is not configured")))
                return
            }
            val scope = currentScope()
            if (!forceRefresh && previous?.slotId == slotId && previous.isCurrent()) {
                callback(Result.success(previous))
                return
            }
            SlotApi.loadHallAddress(slotId, scope, forceRefresh) { result ->
                callback(result.mapCatching { address ->
                    require(isWebUrl(address.url)) { "Invalid gameCenter hall_url" }
                    check(scope == currentScope()) { "GameCenter configuration changed" }
                    GameCenterEntry(slotId, address, scope).also {
                        if (previous != null && it.hasSameDestination(previous)) {
                            it.opened = previous.opened
                            it.shown = previous.shown
                        }
                    }
                })
            }
        }

        /** Restore only state produced by [saveState] for the same merchant, SDK configuration and slot. */
        @JvmStatic fun restore(slotId: String, state: Bundle?): GameCenterEntry? {
            if (state == null || !GameSlotSdk.isInitialized() || state.getString("slot") != slotId) return null
            val url = state.getString("url") ?: return null
            val scope = currentScope()
            if (state.getString("scope") != scope || !isWebUrl(url)) return null
            val address = HallAddress(url, state.getLong("receivedAt"))
            val entry = GameCenterEntry(slotId, address, scope)
            if (!entry.isCurrent()) return null
            return entry.apply {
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
