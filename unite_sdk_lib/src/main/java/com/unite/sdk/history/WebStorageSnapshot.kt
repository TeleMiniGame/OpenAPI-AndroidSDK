package com.unite.sdk.history

import com.google.gson.JsonParser

/** Schema verified in minigame.com chunk 1496-76c1abbb9094b811.js on 2026-11-12. */
internal object WebStorageSnapshot {
    fun decode(raw: String?): List<String> {
        if (raw == null) return emptyList()
        require(raw.toByteArray(Charsets.UTF_8).size <= 65536) { "History snapshot too large" }
        val array = JsonParser.parseString(raw)
        require(array.isJsonArray && array.asJsonArray.size() <= 4096) { "Invalid history snapshot" }
        return array.asJsonArray.map { item ->
            require(item.isJsonObject) { "Invalid history entry" }
            val id = item.asJsonObject.get("id")
            require(id != null && id.isJsonPrimitive && id.asJsonPrimitive.isString) { "Invalid history ID" }
            id.asString.trim().also {
                require(it.length in 1..128 && it != "." && it != ".." && it.matches(Regex("[A-Za-z0-9_.-]+"))) {
                    "Invalid history ID"
                }
            }
        }.distinct()
    }
}
