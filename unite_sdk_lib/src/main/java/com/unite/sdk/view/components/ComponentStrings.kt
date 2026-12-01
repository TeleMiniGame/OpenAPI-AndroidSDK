package com.unite.sdk.view.components

import android.content.Context
import android.content.res.Configuration
import com.unite.sdk.utils.Device
import java.util.Locale

internal object ComponentStrings {
    fun text(context: Context, resource: Int, vararg args: Any): String {
        return localized(context).getString(resource, *args)
    }

    fun quantity(context: Context, resource: Int, count: Long): String =
        localized(context).resources.getQuantityString(resource, count.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), count)

    private fun localized(context: Context): Context {
        val language = runCatching { Device.getLanguage() }.getOrDefault("")
        val locale = if (language.isBlank()) null else if (language.startsWith("zh", true)) Locale.SIMPLIFIED_CHINESE else Locale.ENGLISH
        return if (locale == null) context else context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(locale) }
        )
    }
}
