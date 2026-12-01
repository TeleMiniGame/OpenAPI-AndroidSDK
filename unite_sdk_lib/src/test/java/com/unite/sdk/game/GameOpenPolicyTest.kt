package com.unite.sdk.game

import org.junit.Assert.*
import org.junit.Test

class GameOpenPolicyTest {
    @Test fun legacyDefaultsToWebViewAndNewIntegrationSelectsCustomTab() {
        val policy = GameOpenPolicy()
        assertEquals(GameOpenMode.WEB_VIEW, policy.mode)
        policy.forNewIntegration()
        assertEquals(GameOpenMode.CUSTOM_TAB, policy.mode)
        policy.mode = GameOpenMode.WEB_VIEW
        assertEquals(GameOpenMode.WEB_VIEW, policy.mode)
    }

    @Test fun browserSelectionRemainsPinnedUntilExplicitOverride() {
        val policy = GameOpenPolicy()
        assertEquals("first.browser", policy.selectBrowser { "first.browser" })
        assertEquals("first.browser", policy.selectBrowser { "other.browser" })
        policy.browserPackage = "chosen.browser"
        assertEquals("chosen.browser", policy.selectBrowser { "other.browser" })
    }

    @Test fun savedBrowserWinsAfterProcessRestartAndNewSelectionIsSaved() {
        var saved: String? = null
        val firstProcess = GameOpenPolicy()
        assertEquals("first.browser", firstProcess.selectBrowser(saved, { saved = it }) { "first.browser" })
        assertEquals("first.browser", saved)
        val nextProcess = GameOpenPolicy()
        assertEquals("first.browser", nextProcess.selectBrowser(saved, { saved = it }) { "new.default" })
        nextProcess.browserPackage = "explicit.browser"
        assertEquals("explicit.browser", nextProcess.selectBrowser(saved, { saved = it }) { "new.default" })
        assertEquals("explicit.browser", saved)
    }
}
