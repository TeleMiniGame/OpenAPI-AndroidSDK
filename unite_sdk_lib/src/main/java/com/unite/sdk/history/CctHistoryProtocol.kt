package com.unite.sdk.history

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Replaceable wire format. null means unrelated, incomplete or invalid response. */
interface CctHistoryProtocol {
    fun request(requestId: String): String
    fun response(message: String, requestId: String): List<String>?
}

/** Assumed contract, pending verification against the production website. */
class GameHistoryListProtocol : CctHistoryProtocol {
    override fun request(requestId: String): String = JsonObject().apply {
        addProperty("type", "getGameHistoryList")
        addProperty("requestId", requestId)
    }.toString()
    override fun response(message: String, requestId: String): List<String>? = runCatching {
        require(message.toByteArray(Charsets.UTF_8).size <= 65536)
        val root = JsonParser.parseString(message).asJsonObject
        val id = root.get("requestId")
        require(id?.isJsonPrimitive == true && id.asJsonPrimitive.isString && id.asString == requestId)
        root.get("type")?.let { require(it.isJsonPrimitive && it.asString == "gameHistoryList") }
        root.get("complete")?.let { require(it.isJsonPrimitive && it.asJsonPrimitive.isBoolean && it.asBoolean) }
        val history = root.get("gameHistoryList")
        require(history != null && history.isJsonArray)
        WebStorageSnapshot.decode(history.toString())
    }.getOrNull()
}

internal class CctHistoryExchange(private val protocol: CctHistoryProtocol) {
    private var pending: Pair<String, Long>? = null
    fun begin(id: String, deadline: Long): String {
        pending = id to deadline
        return protocol.request(id)
    }
    fun cancel() { pending = null }
    fun receive(message: String, now: Long): List<String>? {
        val (id, deadline) = pending ?: return null
        if (now > deadline) { cancel(); return null }
        val ids = runCatching { protocol.response(message, id) }.getOrNull() ?: return null
        // Enforce the same limits even for a host-supplied protocol implementation.
        val checked = runCatching {
            require(ids.size <= 4096)
            val array = com.google.gson.JsonArray()
            ids.forEach { value -> array.add(JsonObject().apply { addProperty("id", value) }) }
            WebStorageSnapshot.decode(array.toString())
        }.getOrNull() ?: return null
        cancel()
        return checked
    }
}
