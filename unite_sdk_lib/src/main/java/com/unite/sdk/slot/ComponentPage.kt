package com.unite.sdk.slot

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.util.Locale

enum class ComponentType(val apiName: String, val maxItems: Int) {
    NEW_GAMES("newGames", 4), RANDOM_GAMES("randomGames", 20), HISTORY_GAMES("historyGames", 20)
}

data class ComponentGame(val game: GameSlot, val publishedAtSeconds: Long?)
data class ComponentPage(
    val items: List<ComponentGame>, val hallUrl: String, val historyUrl: String, val requestId: String
)

/** Strict envelope parsing: a malformed/partial payload must never authorize history deletion. */
internal object ComponentContract {
    private val gson = Gson()
    private val idPattern = Regex("[A-Za-z0-9_.-]+")

    fun params(base: Map<String, String>, type: ComponentType, rawIds: String?): Map<String, String> {
        require(base["slot_id"]?.isNotBlank() == true) { "slot_id is required" }
        require(type == ComponentType.HISTORY_GAMES || rawIds == null) { "app_ids only applies to historyGames" }
        val result = base.filterValues { it.isNotEmpty() }.toMutableMap()
        result.remove("page")
        result.remove("request_id")
        result.remove("app_ids")
        if (type == ComponentType.HISTORY_GAMES) {
            result.remove("orientation")
            if (rawIds != null) {
                require(rawIds.toByteArray(Charsets.UTF_8).size <= 4096) { "app_ids exceeds 4096 bytes" }
                if (rawIds.isNotBlank()) {
                    val ids = rawIds.split(',').map { it.trim() }
                    require(ids.all { validId(it) }) { "Invalid history game ID" }
                    require(ids.distinct().size <= 20) { "At most 20 distinct game IDs per request" }
                }
                if (rawIds.isNotEmpty()) result["app_ids"] = rawIds
            }
        }
        return result
    }

    fun validId(id: String) = idPattern.matches(id) && id != "." && id != ".."

    fun parse(body: String, type: ComponentType): ComponentPage {
        val root = JsonParser.parseString(body).asJsonObject
        require(root.get("code")?.toString() == "200") { "Component request failed: ${root.get("message")?.asString ?: "invalid code"}" }
        val data = root.getAsJsonObject("data") ?: error("Missing data")
        val raw = data.getAsJsonArray("items") ?: error("Missing items")
        require(raw.size() <= type.maxItems) { "Too many component items" }
        require(data.get("total")?.toString()?.toIntOrNull() == raw.size()) { "Incomplete component response" }
        val mode = GameSlot.normalizeMIconMode(data.string("m_icon_mode"))
        val seen = HashSet<String>()
        val items = raw.map { element ->
            val obj = element.asJsonObject
            val id = obj.string("id") ?: error("Missing game ID")
            require(validId(id) && seen.add(id)) { "Invalid or repeated game ID" }
            val link = obj.string("link") ?: error("Missing game link")
            require(isWebUrl(link)) { "Invalid game link" }
            val detail = obj.getAsJsonObject("detail") ?: error("Missing game detail")
            val parsed = gson.fromJson(obj, GameItem::class.java).toGameSlot(mode) ?: error("Invalid game item")
            val stamp = detail.get("new_game_published_at")
            // Seconds only: strings, fractional values, null, nonpositive and millisecond-shaped values are unknown.
            val seconds = if (type == ComponentType.NEW_GAMES && stamp?.isJsonPrimitive == true && stamp.asJsonPrimitive.isNumber) {
                stamp.toString().toLongOrNull()?.takeIf { it in 1..253402300799L }
            } else null
            ComponentGame(parsed, seconds)
        }
        val hall = data.string("hall_url").orEmpty()
        val history = data.string("history_url").orEmpty()
        if (type == ComponentType.HISTORY_GAMES) {
            require(isWebUrl(hall) && isWebUrl(history)) { "Missing history entry links" }
            require(origin(hall) == origin(history) && items.all { origin(it.game.clickUrl) == origin(hall) }) {
                "History and games must use the same origin"
            }
        }
        val requestId = data.string("request_id")
        require(!requestId.isNullOrBlank()) { "Missing request_id" }
        return ComponentPage(items, hall, history, requestId)
    }

    private fun JsonObject.string(key: String): String? = get(key)?.takeIf {
        it.isJsonPrimitive && it.asJsonPrimitive.isString
    }?.asString

    private fun isWebUrl(url: String): Boolean = origin(url) != null
    fun origin(url: String): String? = runCatching {
        val uri = URI(url)
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        require(scheme == "https" || scheme == "http")
        require(!uri.host.isNullOrBlank() && uri.userInfo == null)
        val port = if (uri.port == -1) (if (scheme == "https") 443 else 80) else uri.port
        require(port in 1..65535)
        "$scheme://${uri.host.lowercase(Locale.ROOT)}:$port"
    }.getOrNull()
}
