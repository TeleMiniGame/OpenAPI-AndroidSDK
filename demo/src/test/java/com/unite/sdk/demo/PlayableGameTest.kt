package com.unite.sdk.demo

import org.junit.Assert.*
import org.junit.Test

class PlayableGameTest {
    private val launch = "https://hall.example/en/game/alpha/play/m?private=unused#section"
    private fun page(url: String) = PlayableGame.current(launch, url, "42", "First game", "art")

    @Test fun shareAndShortcutReceiveOnlyTheCurrentGamePublicPath() {
        assertEquals(PlayableGame("42", "First game", launch.substringBefore('?'), "art"), page(launch))
        assertEquals(PlayableGame("beta-game", "beta game", "https://hall.example/en/game/beta-game/play/m", ""),
            page("https://hall.example/en/game/beta-game/play/m?private=unused"))
    }

    @Test fun hallForeignOriginAndAuthenticationEndpointsAreNeverShareTargets() {
        listOf("https://hall.example/en", "https://hall.example/en/recetlyplayed", "https://hall.example/oauth/token",
            "https://elsewhere.example/en/game/alpha", "https://name@hall.example/en/game/alpha").forEach {
            assertNull(page(it))
        }
    }
}
