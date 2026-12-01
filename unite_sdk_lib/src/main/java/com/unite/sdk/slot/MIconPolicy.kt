package com.unite.sdk.slot

import java.net.URI
import okio.ByteString.Companion.decodeBase64

internal object MIconPolicy {
    @Volatile var enabled = true

    // OpenAPI channel.go: isMIconOverlayHost, overlayBadge and watermarkURL.
    private val cdnHosts = setOf("res.minigame.vip", "static.minigame.com",
        "res0.debug.minigame.vip", "res.minigame.work:19443")
    private const val DEFAULT_BADGE_KEY = "0/mg_corner.png"
    private val watermark = Regex("x-oss-process=image/watermark,image_([A-Za-z0-9_-]+),g_se,x_0,y_[0-9]+")
    private val resize = Regex("image/resize,P_[1-9][0-9]*")

    /** Resolve only the compositing operation the slot service adds to a query-free image object. */
    fun material(raw: String, game: GameSlot, longBanner: Boolean): String {
        if (enabled || !game.mIconComposited || !raw.contains(GameSlot.OSS_WATERMARK_MARKER, ignoreCase = true)) return raw
        val uri = runCatching { URI(raw) }.getOrNull() ?: return ""
        val host = uri.rawAuthority.orEmpty().lowercase()
        val allowedHost = host in cdnHosts || (longBanner && host == "res.minigame.work:9443")
        if (!allowedHost || uri.scheme !in setOf("http", "https") || uri.rawFragment != null ||
            uri.path.substringAfterLast('.').lowercase() !in setOf("jpg", "jpeg", "webp", "png")) return ""
        val match = watermark.matchEntire(uri.rawQuery.orEmpty()) ?: return ""
        val badge = match.groupValues[1].decodeBase64()?.utf8() ?: return ""
        val key = badge.substringBefore("?x-oss-process=")
        if (key != badgeKey(game.mIcon) || !resize.matches(badge.substringAfter("?x-oss-process=", ""))) return ""
        return raw.substringBefore('?')
    }

    private fun badgeKey(badgeUrl: String): String {
        val uri = runCatching { URI(badgeUrl) }.getOrNull()
        if (uri?.rawAuthority?.lowercase() !in cdnHosts) return DEFAULT_BADGE_KEY
        return uri?.path.orEmpty().removePrefix("/").removePrefix("gc-assets/").ifEmpty { DEFAULT_BADGE_KEY }
    }
}
