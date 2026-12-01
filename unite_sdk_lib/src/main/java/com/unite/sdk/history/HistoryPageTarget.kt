package com.unite.sdk.history

import java.net.URI

private val englishFallbackRoute = Regex("/(zh|vi|ar|ja|ko|id|th|tr)/recetlyplayed/?")

/** Called only for history_url after the standard history response passed same-origin validation. */
internal fun historyPageTarget(trustedUrl: String): String {
    val uri = URI(trustedUrl)
    val route = englishFallbackRoute.matchEntire(uri.rawPath) ?: return trustedUrl
    // Replace within the original string so even empty delimiters and escape casing survive.
    val pathStart = uri.scheme.length + "://".length + uri.rawAuthority.length
    val language = route.groups[1]!!.range
    return trustedUrl.replaceRange(pathStart + language.first, pathStart + language.last + 1, "en")
}
