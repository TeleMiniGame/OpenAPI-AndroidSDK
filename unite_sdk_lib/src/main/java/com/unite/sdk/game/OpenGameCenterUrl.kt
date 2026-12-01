package com.unite.sdk.game

import android.content.Context

object OpenGameCenterUrl {
    fun open(context: Context, url: String) {
        if (url.isBlank()) return
        GameLauncher.openUrl(context, url)
    }
}
