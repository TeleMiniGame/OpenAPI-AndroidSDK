package com.unite.sdk.network

import android.os.Handler
import android.os.Looper
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.history.GameHistory
import com.unite.sdk.slot.ComponentContract
import com.unite.sdk.slot.ComponentPage
import com.unite.sdk.slot.ComponentType
import com.unite.sdk.utils.Device
import com.unite.sdk.utils.PublicIp

/** New component adapter over the existing transport/authentication. Explicit load always refreshes. */
object ComponentApi {
    internal fun identity(): List<String> = listOf(GameSlotSdk.client_id, GameSlotSdk.uid, GameSlotSdk.app_id,
        GameSlotSdk.baseUrl, GameSlotSdk.environment.name, Device.getLanguage(), GameSlotSdk.country,
        GameSlotSdk.historyConfigurationId())
    fun load(slotId: String, type: ComponentType, appIds: String? = null, callback: (Result<ComponentPage>) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        main.post {
            val prepared = runCatching {
                check(GameSlotSdk.isInitialized()) { "GameSlotSdk not initialized" }
                val url = Api.slotListUrl(GameSlotSdk.baseUrl) ?: error("Invalid baseUrl")
                url to ComponentContract.params(Device.buildSlotParams(slotId), type, appIds)
            }
            prepared.onFailure { callback(Result.failure(it)) }.onSuccess { (url, params) ->
                val identity = identity()
                val hallRequest = if (type == ComponentType.HISTORY_GAMES && url.startsWith("https://"))
                    GameHistory.halls.begin(GameSlotSdk.historyConfigurationId(), slotId) else null
                val headers = PublicIp.current().takeIf { it.isNotEmpty() }?.let { mapOf("x-user-ip" to it) }
                HttpUtil.getComponent(url, params, headers) { result ->
                    callback(if (identity != identity()) Result.failure(IllegalStateException("SDK identity changed during request"))
                        else result.mapCatching {
                            ComponentContract.parse(it, type).also { page ->
                                // Only a complete authenticated history response establishes trust.
                                if (hallRequest != null) GameHistory.halls.accept(hallRequest, page.hallUrl)
                            }
                        })
                }
            }
        }
    }
}
