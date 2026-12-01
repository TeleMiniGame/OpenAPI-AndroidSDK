package com.unite.sdk.slot

import com.unite.sdk.GameSlotSdk
import com.unite.sdk.view.components.LongBannerPresentation
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class CustomerMIconModeTest {
    private val fixture get() = LongBannerContract.parse(javaClass.getResource("/long-banner-response.json")!!.readText())

    @After fun restoreDefault() = GameSlotSdk.setMIconEnabled(true)

    @Test fun bothModesUseExactLongBannerPrimaryAndReserveInAllSizes() {
        val games = fixture
        for (enabled in listOf(false, true)) {
            GameSlotSdk.setMIconEnabled(enabled)
            for (size in LongBannerSize.values()) {
                val model = LongBannerPresentation()
                model.resize(size)
                model.accept(model.begin("test"), games)
                for (game in games) {
                    val ticket = model.next()!!
                    val source = game.detail.bannerVariants.single { it.width == size.width && it.height == size.height }.url
                    assertEquals(if (enabled) source else source.substringBefore('?'), ticket.url)
                    assertEquals(game.id, ticket.game.id)
                    assertTrue(model.failed(ticket))
                }
                assertNull(model.next())
            }
        }
    }

    @Test fun cardAndIconGettersUseTheirOwnObjectAndSuppressAllOverlays() {
        val sample = fixture.last()
        val raw = sample.detail.bannerVariants.first().url
        val game = sample.copy(detail = sample.detail.copy(icon = raw, banner = raw, bigIcon = raw,
            smallIcon = raw, flash = raw))
        GameSlotSdk.setMIconEnabled(false)
        val expected = raw.substringBefore('?')
        assertEquals(List(8) { expected }, listOf(game.icon, game.smallIcon, game.bigIcon, game.banner,
            game.flash, game.cover, game.image, game.thumbnailUrl))
        assertTrue(game.mIconHidden)
        assertFalse(game.overlayBadgeOn(game.flash))
        assertFalse(game.overlayBadgeOnVideo)
        GameSlotSdk.setMIconEnabled(true)
        assertEquals(raw, game.icon)
        assertFalse(game.mIconHidden)
        assertTrue(game.overlayBadgeOnVideo)
        assertFalse(game.overlayBadgeOn(game.flash))
    }

    @Test fun unrelatedTransformsAndSignedObjectsAreNeverRewritten() {
        GameSlotSdk.setMIconEnabled(false)
        val sample = fixture.last()
        val known = sample.detail.bannerVariants.first().url
        val signed = "https://static.minigame.com/gc-assets/a.png?width=250&sig=test"
        fun icon(raw: String) = sample.copy(detail = sample.detail.copy(icon = raw)).icon
        assertEquals(signed, icon(signed))
        assertEquals("", icon(known + "&sig=test"))
        assertEquals("", icon(known.replace("static.minigame.com", "example.org")))
        assertEquals("", icon(known.replaceAfter("image_", "unknown,g_se,x_0,y_0")))
        assertEquals("", sample.copy(detail = sample.detail.copy(icon = known,
            mIcon = "https://static.minigame.com/gc-assets/custom/other.png")).icon)
        val overlay = sample.copy(detail = sample.detail.copy(icon = signed), mIconMode = "overlay")
        assertEquals(signed, overlay.icon)
        assertFalse(overlay.overlayBadgeOn(overlay.icon))
    }
}
