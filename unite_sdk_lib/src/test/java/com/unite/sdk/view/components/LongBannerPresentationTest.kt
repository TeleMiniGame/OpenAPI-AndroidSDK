package com.unite.sdk.view.components

import com.google.gson.Gson
import com.unite.sdk.slot.*
import org.junit.Assert.*
import org.junit.Test

class LongBannerPresentationTest {
    private fun game(id: String, missing: Boolean = false): GameSlot {
        val variants = if (missing) "[]" else
            """[{"width":746,"height":90,"url":"https://image.test:9443/$id.png?x-oss-process=a%2Fb"},{"width":750,"height":200,"url":"https://image.test/$id-large.png"}]"""
        val item = Gson().fromJson(
            """{"id":"$id","link":"https://hall.test/game/$id?slot_id=s#request_id=r","detail":{"banner_variants":$variants}}""",
            GameItem::class.java
        )
        return item.toGameSlot("composited")!!.copy(requestId = "r")
    }

    @Test
    fun failedPrimaryNeverShowsAndBackupClickKeepsAttribution() {
        val m = LongBannerPresentation()
        assertEquals(LongBannerSize.BANNER_746_90, m.size)
        val request = m.begin("long-slot")
        assertTrue(m.accept(request, listOf(game("primary"), game("backup"))))
        val primary = m.next()!!
        assertNull(m.click())
        assertTrue(m.failed(primary))
        val backup = m.next()!!
        assertFalse(m.loaded(primary))
        assertTrue(m.loaded(backup))
        val show = m.exposure()!!
        assertEquals("backup", show.game.id)
        assertEquals("long-slot", show.slotId)
        assertNull(m.exposure())
        assertEquals("https://hall.test/game/backup?slot_id=s#request_id=r", m.click()!!.game.link)
        assertEquals("r", m.click()!!.game.requestId)
    }

    @Test
    fun visiblePrimaryThenBackupEachExposeOnceAndSizeChangeRetainsDedupe() {
        val m = LongBannerPresentation()
        m.accept(m.begin("s"), listOf(game("a"), game("b")))
        val a = m.next()!!
        m.loaded(a)
        assertEquals("a", m.exposure()!!.game.id)
        m.failed(a)
        val b = m.next()!!
        m.loaded(b)
        assertEquals("b", m.exposure()!!.game.id)
        m.resize(LongBannerSize.BANNER_750_200)
        val again = m.next()!!
        m.loaded(again)
        assertNull(m.exposure())
        m.suspendImages()
        assertNull(m.click())
        val restored = m.next()!!
        m.loaded(restored)
        assertNull(m.exposure())
    }

    @Test
    fun oldResponsesAndImagesCannotWinSlotRefreshOrResize() {
        val m = LongBannerPresentation()
        val old = m.begin("old")
        val fresh = m.begin("new")
        assertFalse(m.accept(old, listOf(game("old"))))
        m.accept(fresh, listOf(game("new")))
        val stale = m.next()!!
        m.resize(LongBannerSize.BANNER_750_200)
        assertFalse(m.loaded(stale))
        val current = m.next()!!
        m.suspendImages()
        assertFalse(m.loaded(current))
        assertNull(m.click())
    }

    @Test
    fun missingSpecSkipsGameAndAllFailuresAreBounded() {
        val m = LongBannerPresentation()
        m.accept(m.begin("s"), listOf(game("a", true), game("b"), game("c", true), game("d")))
        val b = m.next()!!
        assertEquals("b", b.game.id)
        m.failed(b)
        val d = m.next()!!
        assertEquals("d", d.game.id)
        m.failed(d)
        assertNull(m.next())
        assertNull(m.click())
        m.accept(m.begin("s"), emptyList())
        assertNull(m.next())
    }

    @Test
    fun newExplicitLoadStartsNewDisplayButProvisionalCannotExpose() {
        val m = LongBannerPresentation()
        val r = m.begin("s")
        m.accept(r, listOf(game("a").copy(provisional = true)))
        m.loaded(m.next()!!)
        assertNull(m.exposure())
        m.accept(r, listOf(game("a")))
        m.loaded(m.next()!!)
        assertNotNull(m.exposure())
        m.accept(m.begin("s"), listOf(game("a")))
        m.loaded(m.next()!!)
        assertNotNull(m.exposure())
    }

    @Test
    fun fittedImageAndBadgeUseActualAreaNotPaddingOrLetterbox() {
        val box = LongBannerGeometry.fit(400f, 200f, 720f, 90f)
        assertEquals(75f, box.top, 0.001f)
        assertEquals(50f, box.height, 0.001f)
        val badge = LongBannerGeometry.badge(box, 2f)
        assertEquals(16.12f, badge.width, 0.001f)
        assertEquals(8.06f, badge.height, 0.001f)
        assertEquals(box.left + box.width, badge.left + badge.width, 0.001f)
        assertEquals(box.top + box.height, badge.top + badge.height, 0.001f)
    }
}
