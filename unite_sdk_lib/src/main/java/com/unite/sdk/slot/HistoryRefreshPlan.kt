package com.unite.sdk.slot

/** Split history queries without silently truncating records from an optional custom provider. */
internal object HistoryRefreshPlan {
    fun batches(ids: List<String>): List<List<String>> {
        val unique = ids.distinct()
        require(unique.all { ComponentContract.validId(it) && it.toByteArray(Charsets.UTF_8).size <= 4096 }) {
            "Invalid IDs in game history"
        }
        val result = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        var bytes = 0
        for (id in unique) {
            val size = id.toByteArray(Charsets.UTF_8).size
            if (current.size == 20 || (current.isNotEmpty() && bytes + 1 + size > 4096)) {
                result += current
                current = mutableListOf()
                bytes = 0
            }
            bytes += size + if (current.isEmpty()) 0 else 1
            current += id
        }
        if (current.isNotEmpty()) result += current
        return result
    }

    fun missing(queried: List<String>, returned: List<String>, complete: Boolean): List<String> {
        if (!complete) return emptyList()
        require(returned.all { it in queried }) { "Unexpected history game ID" }
        return queried.distinct().filterNot { it in returned }
    }
}
