package com.unite.sdk.history

/** In-memory trust learned only from successful authenticated component responses. */
internal class MerchantHallRegistry {
    data class Request(val configuration: String, val slot: String, val sequence: Long)
    private var configuration: String? = null
    private var sequence = 0L
    private val requests = linkedMapOf<String, Long>()
    private val origins = mutableMapOf<String, String>()

    @Synchronized fun begin(configuration: String, slot: String): Request {
        if (this.configuration != configuration) {
            this.configuration = configuration
            requests.clear(); origins.clear()
        }
        val next = ++sequence
        requests.remove(slot); requests[slot] = next
        if (requests.size > 64) requests.keys.first().let { requests.remove(it); origins.remove(it) }
        return Request(configuration, slot, next)
    }
    @Synchronized fun accept(request: Request, hallUrl: String): Boolean {
        if (configuration != request.configuration || requests[request.slot] != request.sequence) return false
        val origin = GameHistoryScope.fromUrl(hallUrl, "api", "", "", "")?.origin
            ?.takeIf { it.startsWith("https://") } ?: return false
        origins[request.slot] = origin
        return true
    }
    @Synchronized fun permits(configuration: String, origin: String): Boolean =
        this.configuration == configuration && origin in origins.values
}
