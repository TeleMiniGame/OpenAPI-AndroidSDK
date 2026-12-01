package com.unite.sdk.slot

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.google.gson.TypeAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter
import java.net.URI

data class BannerVariant(val width: Int, val height: Int, val url: String)

enum class LongBannerSize(val width: Int, val height: Int) {
    BANNER_720_90(720, 90),
    BANNER_746_90(746, 90),
    BANNER_750_200(750, 200)
}

internal object LongBannerContract {
    private val gson = Gson()

    fun parse(json: String): List<GameSlot> {
        val root = JsonParser.parseString(json)
        require(root.isJsonObject) { "Invalid longBanner response" }
        require(root.asJsonObject.get("code").integerOrNull() == 200) { "Unsuccessful longBanner response" }
        val data = root.asJsonObject.get("data")
        require(data != null && data.isJsonObject) { "Missing longBanner data" }
        val obj = data.asJsonObject
        val total = obj.get("total").integerOrNull()
        val items = obj.get("items")
        require(total != null && total in 0..2 && items != null && items.isJsonArray && items.asJsonArray.size() == total) {
            "Invalid longBanner inventory"
        }
        val requestId = obj.get("request_id").stringOrNull()
        require(!requestId.isNullOrBlank()) { "Missing longBanner request_id" }
        val mode = obj.get("m_icon_mode").stringOrNull()
        require(mode == GameSlot.M_ICON_MODE_COMPOSITED || mode == GameSlot.M_ICON_MODE_OVERLAY) {
            "Invalid longBanner m_icon_mode"
        }
        val seen = mutableSetOf<String>()
        val games = items.asJsonArray.mapNotNull { element ->
            runCatching {
                if (!element.isJsonObject) return@runCatching null
                val item = element.asJsonObject
                val id = item.get("id").stringOrNull()
                val link = item.get("link").stringOrNull()
                val detail = item.get("detail")
                if (id.isNullOrBlank() || !isHttpUrl(link) || detail == null || !detail.isJsonObject) return@runCatching null
                val parsedDetail = gson.fromJson(detail, GameDetail::class.java)
                if (!seen.add(id)) return@runCatching null
                GameSlot(id, parsedDetail, link, mode, requestId = requestId)
            }.getOrNull()
        }
        require(total == 0 || games.isNotEmpty()) { "No valid games in nonempty longBanner inventory" }
        return games
    }

    fun urlFor(game: GameSlot, size: LongBannerSize): String? =
        game.detail.bannerVariants.firstOrNull {
            it.width == size.width && it.height == size.height && isHttpUrl(it.url)
        }?.let { game.materialUrl(it.url, longBanner = true).ifEmpty { null } }
}

/** Invalid optional variants do not invalidate an otherwise usable legacy game detail. */
internal class BannerVariantsAdapter : TypeAdapter<List<BannerVariant>>() {
    override fun read(reader: JsonReader): List<BannerVariant> {
        val element = JsonParser.parseReader(reader)
        if (!element.isJsonArray) return emptyList()
        return element.asJsonArray.mapNotNull { entry ->
            if (!entry.isJsonObject) return@mapNotNull null
            val obj = entry.asJsonObject
            val width = obj.get("width").integerOrNull() ?: return@mapNotNull null
            val height = obj.get("height").integerOrNull() ?: return@mapNotNull null
            val url = obj.get("url").stringOrNull() ?: return@mapNotNull null
            BannerVariant(width, height, url)
        }
    }

    override fun write(writer: JsonWriter, value: List<BannerVariant>?) {
        writer.beginArray()
        value.orEmpty().forEach {
            writer.beginObject()
            writer.name("width").value(it.width)
            writer.name("height").value(it.height)
            writer.name("url").value(it.url)
            writer.endObject()
        }
        writer.endArray()
    }
}

private fun JsonElement?.integerOrNull(): Int? {
    if (this == null || !isJsonPrimitive || !asJsonPrimitive.isNumber) return null
    val raw = asString
    return if (raw.matches(Regex("-?[0-9]+"))) raw.toIntOrNull() else null
}

private fun JsonElement?.stringOrNull(): String? =
    if (this != null && isJsonPrimitive && asJsonPrimitive.isString) asString else null

private fun isHttpUrl(value: String?): Boolean {
    if (value.isNullOrBlank()) return false
    return runCatching {
        val uri = URI(value)
        (uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)) &&
            !uri.host.isNullOrBlank() && uri.rawUserInfo == null
    }.getOrDefault(false)
}
