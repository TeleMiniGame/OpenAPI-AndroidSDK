package com.unite.sdk.slot

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameCenterEntryUrlTest {
    @Test fun preservesCompleteWebNavigationTargets() {
        listOf("https://merchant.example", "https://merchant.example/en/?next=a%2Fb#play",
            "http://127.0.0.1:8768/hall", "https://[::1]:443/").forEach {
            assertTrue(it, GameCenterEntry.isWebUrl(it))
        }
    }

    @Test fun rejectsNonWebAndMalformedAuthorities() {
        listOf(null, "", "about:blank", "intent://game", "file:///android_asset/hall",
            "content://provider", "//merchant.example", "https:///empty", "https://guest@merchant.example",
            "https://merchant.example:0", "https://merchant.example:99999",
            " https://merchant.example", "https://bad host").forEach {
            assertFalse(it, GameCenterEntry.isWebUrl(it))
        }
    }
}
