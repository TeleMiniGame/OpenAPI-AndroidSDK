package com.unite.sdk.demo

import java.net.URI

/** Only expose the documented public game path. Attribution and authentication stay in the WebView. */
internal data class PlayableGame(val id: String, val title: String, val publicUrl: String, val icon: String) {
    companion object {
        private val route = Regex("""/(?:[a-zA-Z]{2,3}(?:-[a-zA-Z]+)?/)?game/([A-Za-z0-9_-]+)(?:/play(?:/m)?)?/?""")

        fun current(launch: String, current: String, id: String, name: String, icon: String): PlayableGame? {
            val entry = parse(launch) ?: return null
            val page = parse(current) ?: return null
            if (!entry.host.equals(page.host, true) || entry.port != page.port) return null
            val slug = route.matchEntire(page.rawPath.orEmpty())?.groupValues?.get(1) ?: return null
            val original = route.matchEntire(entry.rawPath.orEmpty())?.groupValues?.get(1) == slug
            val label = name.takeIf { original && it.isNotBlank() } ?: slug.replace('-', ' ').replace('_', ' ')
            return PlayableGame(if (original && id.isNotBlank()) id else slug, label,
                "https://${page.rawAuthority}${page.rawPath}", if (original) icon else "")
        }

        private fun parse(value: String): URI? = runCatching { URI(value) }.getOrNull()?.takeIf {
            it.scheme.equals("https", true) && it.host != null && it.rawUserInfo == null
        }
    }
}
