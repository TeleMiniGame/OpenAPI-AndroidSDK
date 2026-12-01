package com.unite.sdk.view.components

internal object PublicationAge {
    fun days(publishedSeconds: Long?, nowSeconds: Long): Long? {
        if (publishedSeconds == null || publishedSeconds <= 0 || publishedSeconds > nowSeconds) return null
        return (nowSeconds - publishedSeconds) / 86_400L
    }
}

/** Reserves are consumed in failure callback order; only the first four API positions count. */
internal class BannerCandidates(ids: List<String>) {
    private val candidates = ids.take(4).filter { it.isNotBlank() }.distinct()
    private var next = minOf(2, candidates.size)
    fun initial(): List<String> = candidates.take(2)
    fun replacement(): String? = candidates.getOrNull(next++)
}
