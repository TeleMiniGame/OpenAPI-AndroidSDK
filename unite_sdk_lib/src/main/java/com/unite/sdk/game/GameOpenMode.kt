package com.unite.sdk.game

enum class GameOpenMode { WEB_VIEW, CUSTOM_TAB }

/** Pins the selected browser; the Android launcher supplies persisted configuration. */
internal class GameOpenPolicy {
    @Volatile var mode = GameOpenMode.WEB_VIEW
    @Volatile var browserPackage: String? = null

    fun forNewIntegration() { mode = GameOpenMode.CUSTOM_TAB }

    @Synchronized fun selectBrowser(resolve: () -> String?): String? {
        return selectBrowser(null, {}, resolve)
    }

    @Synchronized fun selectBrowser(savedPackage: String?, persist: (String) -> Unit, resolve: () -> String?): String? {
        if (browserPackage == null) browserPackage = savedPackage?.takeIf { it.isNotBlank() } ?: resolve()
        browserPackage?.let(persist)
        return browserPackage
    }
}
