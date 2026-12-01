package com.unite.sdk.history

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryPageTargetTest {
    @Test fun standardRoutesRespectLanguageAndPreserveTheExactMerchantUrl() {
        val languages = mapOf(
            "zh" to "en", "vi" to "en", "ar" to "en", "ja" to "en",
            "ko" to "en", "id" to "en", "th" to "en", "tr" to "en",
            "en" to "en", "es" to "es", "pt" to "pt", "fr" to "fr",
            "de" to "de", "ru" to "ru", "hi" to "hi"
        )
        for (origin in listOf("https://merchant-a.example", "HTTPS://Games.Merchant-B.example:8443", "http://[::1]:8081")) {
            for ((language, expected) in languages) {
                for (suffix in listOf("", "/", "?lang=zh", "/?source=history#recent", "?#",
                    "?next=/zh/recetlyplayed&x=%2f%26%2B&x=a+b#%2Fzh%2frecetlyplayed")) {
                    val input = "$origin/$language/recetlyplayed$suffix"
                    val result = historyPageTarget(input)
                    assertEquals(input, "$origin/$expected/recetlyplayed$suffix", result)
                    assertEquals(URI(input).rawAuthority, URI(result).rawAuthority)
                }
            }
        }
    }

    @Test fun customAndUnlistedPathsRemainByteForByteUnchanged() {
        for (path in listOf("", "/", "/recetlyplayed", "/nl/recetlyplayed", "/zh-CN/recetlyplayed",
            "/ZH/recetlyplayed", "/%7Ah/recetlyplayed", "/zh%2Frecetlyplayed", "/zh/recentlyplayed",
            "/zh/recetlyplayed/more", "/zh/recetlyplayed//", "/other/zh/recetlyplayed",
            "/account/%E6%B8%B8%E6%88%8F?lang=zh&path=/zh/recetlyplayed#/zh/recetlyplayed")) {
            val url = "https://zh.example:443$path"
            assertEquals(url, url, historyPageTarget(url))
        }
    }
}
