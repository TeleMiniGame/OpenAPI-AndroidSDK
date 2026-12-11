package com.unite.sdk.view.components

internal object PublicationAge {
    fun days(publishedSeconds: Long?, nowSeconds: Long): Long? {
        if (publishedSeconds == null || publishedSeconds <= 0 || publishedSeconds > nowSeconds) return null
        return (nowSeconds - publishedSeconds) / 86_400L
    }
}
