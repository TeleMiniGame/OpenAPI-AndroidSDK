package com.unite.sdk.demo

import android.app.Application
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.game.GameLauncher
import com.unite.sdk.game.GameOpenMode
import java.util.UUID

class CustomerDemoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.UNITE_CLIENT_ID.isBlank() || BuildConfig.UNITE_SECRET_KEY.isBlank()) return
        val preferences = getSharedPreferences("customer_demo", MODE_PRIVATE)
        val uid = BuildConfig.UNITE_UID.ifBlank {
            preferences.getString("installation_uid", null) ?: UUID.randomUUID().toString().also {
                preferences.edit().putString("installation_uid", it).apply()
            }
        }
        GameSlotSdk.setServerBaseUrl(BuildConfig.UNITE_COMPONENT_BASE_URL)
        GameSlotSdk.setEventUrl(BuildConfig.UNITE_EVENT_BASE_URL)
        GameSlotSdk.setMIconEnabled(BuildConfig.UNITE_M_ICON_ENABLED)
        GameSlotSdk.setGameOpenMode(GameOpenMode.WEB_VIEW)
        GameLauncher.setWebViewActivity(CustomerGameActivity::class.java)
        GameSlotSdk.init(this, GameSlotSdk.GameSlotConfig(
            clientId = BuildConfig.UNITE_CLIENT_ID,
            secretKey = BuildConfig.UNITE_SECRET_KEY,
            uid = uid,
            environment = GameSlotSdk.Environment.PROD
        ))
    }
}
