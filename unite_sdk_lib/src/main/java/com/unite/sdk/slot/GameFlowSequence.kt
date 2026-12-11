package com.unite.sdk.slot

import com.google.gson.Gson
import com.google.gson.JsonParser

/** One server ordering. Filtering a tile never renumbers subsequent pages. */
internal class GameFlowSequence(private val explicitPageSize: Int? = null) {
    private val pageSize = explicitPageSize ?: 10
    init { require(pageSize in 1..50) { "pageSize must be between 1 and 50" } }
    private var restarted = false
    private var sessionTotal: Int? = null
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

    /** request_id travels separately because it is excluded from both signatures. */
    fun signedPageParams(): Map<String, String> = buildMap {
        put("page", nextPage.toString())
        if (nextPage == 1 && explicitPageSize != null) put("page_size", explicitPageSize.toString())
    }

    /** Only the two documented continuation errors warrant starting a new ordering. */
    fun restartAfterRejection(body: String): Boolean {
        if (nextPage == 1 || restarted) return false
        val error = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return false
        if (error.get("code")?.toString() != "500") return false
        val message = error.get("message")?.takeIf { it.isJsonPrimitive }?.asString
        if (message != "paging session expired, please request from page 1" &&
            message != "paging session invalid, please request from page 1") return false
        restarted = true
        ids.clear()
        requestId = ""
        nextPage = 1
        sessionTotal = null
        hadInventory = false
        hasMore = true
        return true
    }

    fun accept(body: String): List<Entry> {
        val root = JsonParser.parseString(body).asJsonObject
        require(root.get("code")?.toString() == "200") { "GameFlow request rejected" }
        val data = requireNotNull(root.getAsJsonObject("data"))
        val total = data.get("total")?.toString()?.toIntOrNull()
        require(total != null && total >= 0) { "Invalid GameFlow total" }
        val session = data.get("request_id")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        require(!session.isNullOrBlank() && (nextPage == 1 || requestId == session)) { "GameFlow session changed" }
        val items = requireNotNull(data.getAsJsonArray("items"))
        val offset = (nextPage - 1L) * pageSize
        require(sessionTotal == null || total == sessionTotal) { "GameFlow session total changed" }
        require(items.size() <= pageSize && offset + items.size() <= total) { "Invalid GameFlow page size" }
        val mode = GameSlot.normalizeMIconMode(data.get("m_icon_mode")?.asString)
        val entries = items.mapIndexedNotNull { index, element ->
            val game = runCatching { gson.fromJson(element, GameItem::class.java).toGameSlot(mode) }.getOrNull()
                ?: return@mapIndexedNotNull null
            if (!ComponentContract.validId(game.id) || ComponentContract.origin(game.clickUrl) == null ||
                ComponentContract.origin(game.icon) == null || !ids.add(game.id)) return@mapIndexedNotNull null
            Entry(game.copy(requestId = session), (offset + index + 1).toInt())
        }
        hadInventory = hadInventory || items.size() > 0
        requestId = session
        sessionTotal = total
        hasMore = offset + pageSize < total
        if (hasMore) nextPage++
        return entries
    }

    private companion object { val gson = Gson() }
}
