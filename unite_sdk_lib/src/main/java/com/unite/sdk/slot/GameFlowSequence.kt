package com.unite.sdk.slot

import com.google.gson.Gson
import com.google.gson.JsonParser

/** One fixed ordering. The service pages in tens; attribution retains the source offset after filtering. */
internal class GameFlowSequence {
    data class Entry(val game: GameSlot, val position: Int)
    private val ids = mutableSetOf<String>()
    var nextPage = 1
        private set
    var requestId = ""
        private set
    var hadInventory = false
        private set
    var hasMore = true
        private set

    fun accept(body: String): List<Entry> {
        val root = JsonParser.parseString(body).asJsonObject
        require(root.get("code")?.toString() == "200") { "GameFlow request rejected" }
        val data = requireNotNull(root.getAsJsonObject("data"))
        val total = data.get("total")?.toString()?.toIntOrNull()
        require(total != null && total >= 0) { "Invalid GameFlow total" }
        val session = data.get("request_id")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        require(!session.isNullOrBlank() && (nextPage == 1 || requestId == session)) { "GameFlow session changed" }
        val items = requireNotNull(data.getAsJsonArray("items"))
        require(items.size() <= 10 && items.size() <= total) { "Invalid GameFlow page size" }
        val mode = GameSlot.normalizeMIconMode(data.get("m_icon_mode")?.asString)
        val offset = (nextPage - 1) * 10
        val entries = items.mapIndexedNotNull { index, element ->
            val game = runCatching { gson.fromJson(element, GameItem::class.java).toGameSlot(mode) }.getOrNull()
                ?: return@mapIndexedNotNull null
            if (!ComponentContract.validId(game.id) || ComponentContract.origin(game.clickUrl) == null ||
                ComponentContract.origin(game.icon) == null || !ids.add(game.id)) return@mapIndexedNotNull null
            Entry(game.copy(requestId = session), offset + index + 1)
        }
        hadInventory = hadInventory || items.size() > 0
        requestId = session
        nextPage++
        hasMore = items.size() > 0 && offset.toLong() + 10 < total
        return entries
    }

    private companion object { val gson = Gson() }
}
