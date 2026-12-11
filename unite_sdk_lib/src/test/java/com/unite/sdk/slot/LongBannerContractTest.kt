package com.unite.sdk.slot

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class LongBannerContractTest {
    private val gson = Gson()
    private fun item(id: String = "a", link: String = "https://games.example:9443/a%2Fb?slot_id=s#request_id=r", variants: String = "[]") =
        """{"id":"$id","link":"$link","detail":{"banner":"https://img.example/legacy","banner_variants":$variants}}"""
    private fun response(items: String = item(), total: Int = 1, mode: String = "composited") =
        """{"code":200,"data":{"request_id":"r","total":$total,"m_icon_mode":"$mode","items":[$items]}}"""
    private fun variant(width: String = "720", height: String = "90", url: String = "\"https://img.example/a\"") =
        """{"width":$width,"height":$height,"url":$url}"""

    @Test fun `published fixture retains primary reserve complete URLs and response association`() {
        val fixture = javaClass.getResource("/long-banner-response.json")!!.readText()
        val games = LongBannerContract.parse(fixture)
        assertEquals(listOf("game-00", "game-01"), games.map { it.id })
        games.forEachIndexed { index, game ->
            assertEquals("92efe7bb4aae37a0e3bafe5c38125744", game.requestId)
            assertEquals("composited", game.mIconMode)
            assertEquals("https://site.example/en/game/game-0$index/play/m?slot_id=S1#request_id=92efe7bb4aae37a0e3bafe5c38125744", game.link)
            val detail = gson.fromJson(fixture, GameListApiResponse::class.java).data!!.items!![index].detail!!
            LongBannerSize.values().forEachIndexed { i, size ->
                assertEquals(detail.bannerVariants[i].url, LongBannerContract.urlFor(game, size))
            }
        }
        assertTrue(LongBannerContract.urlFor(games[0], LongBannerSize.BANNER_720_90)!!.startsWith("https://res.minigame.work:9443/"))
    }

    @Test fun `zero one and two games preserve order without padding`() {
        val ordered = listOf("b", "c", "d", "e")
        assertEquals(ordered, LongBannerContract.parse(response(ordered.joinToString(",") { item(it) }, ordered.size)).map { it.id })
        assertTrue(LongBannerContract.parse(response("", 0)).isEmpty())
        assertEquals(listOf("a"), LongBannerContract.parse(response()).map { it.id })
        assertEquals(listOf("b", "a"), LongBannerContract.parse(response(item("b") + "," + item("a"), 2, "overlay")).map { it.id })
    }

    @Test fun `invalid envelope is failure rather than empty inventory`() {
        val valid = response()
        val invalid = listOf("not json", "null", "[]", "{}",
            valid.replace("200", "201"), valid.replace("200", "\"200\""),
            valid.replace("\"total\":1", "\"total\":1.5"), valid.replace("\"total\":1", "\"total\":\"1\""),
            response("", -1), response("", 3), response("", 1),
            valid.replace("\"request_id\":\"r\",", ""), valid.replace("\"r\"", "null"), valid.replace("\"r\"", "\" \""),
            valid.replace("\"m_icon_mode\":\"composited\",", ""), response(mode = "unknown"), response(mode = "Composited"), response(mode = " overlay"))
        invalid.forEach { assertTrue(it, runCatching { LongBannerContract.parse(it) }.isFailure) }
    }

    @Test fun `invalid individual games and duplicates are skipped without losing valid reserve`() {
        val bad = listOf("null", "3", "{}", item(""), item(" "), item(link = "https://user:pass@games.example/a"),
            item(link = "javascript:alert(1)"), item(link = " https://games.example/a"), item(link = "https:///a"),
            """{"id":"bad","link":"https://games.example/a","detail":{"categories":{}}}""")
        bad.forEach { assertEquals(listOf("reserve"), LongBannerContract.parse(response(it + "," + item("reserve"), 2)).map { g -> g.id }) }
        assertEquals(listOf("a"), LongBannerContract.parse(response(item() + "," + item(), 2)).map { it.id })
    }

    @Test fun `nonempty inventory with no valid games fails rather than signaling no inventory`() {
        for (invalid in listOf(response("null"), response("null,{}", 2), response(item(link = "javascript:alert(1)")))) {
            assertTrue(invalid, runCatching { LongBannerContract.parse(invalid) }.isFailure)
        }
        assertTrue(LongBannerContract.parse(response("", 0)).isEmpty())
    }

    @Test fun `legacy detail and malformed variants remain safely parseable`() {
        val missing = gson.fromJson("""{"banner":"https://img.example/legacy"}""", GameDetail::class.java)
        assertEquals("https://img.example/legacy", missing.banner)
        assertEquals(emptyList<BannerVariant>(), missing.bannerVariants)
        listOf("null", "{}", "3", "\"wrong\"", "[]").forEach {
            val detail = gson.fromJson("""{"banner":"legacy","banner_variants":$it}""", GameDetail::class.java)
            assertEquals(emptyList<BannerVariant>(), detail.bannerVariants)
            assertEquals("legacy", detail.banner)
        }
        val invalid = listOf("null", "4", "{}", variant("\"720\""), variant("720.5"), variant("2147483648"),
            variant(height = "true"), variant(height = "null"), variant(url = "9"), variant(url = "null"))
        val game = LongBannerContract.parse(response(item(variants = "[${invalid.joinToString(",")},${variant()}]"))).single()
        assertEquals(listOf(BannerVariant(720, 90, "https://img.example/a")), game.detail.bannerVariants)
    }

    @Test fun `selection requires exact dimensions and first valid full URL without fallback`() {
        val full = "https://img.example:9443/a%2Fb.png?x-oss-process=image/watermark,image_abc,g_se,x_0,y_0&sig=a%2Bb#tail"
        val variants = listOf(variant("746"), variant(height = "200"), variant(url = "\"\""),
            variant(url = "\" https://img.example/trim\""), variant(url = "\"ftp://img.example/a\""),
            variant(url = "\"https://user@img.example/a\""), variant(url = "\"$full\""), variant())
        val game = LongBannerContract.parse(response(item(variants = "[${variants.joinToString(",")}]"))).single()
        assertEquals(full, LongBannerContract.urlFor(game, LongBannerSize.BANNER_720_90))
        assertEquals("https://img.example/a", LongBannerContract.urlFor(game, LongBannerSize.BANNER_746_90))
        assertNull(LongBannerContract.urlFor(game, LongBannerSize.BANNER_750_200))
        assertNull(LongBannerContract.urlFor(LongBannerContract.parse(response()).single(), LongBannerSize.BANNER_720_90))
    }
}
