package com.unite.sdk.demo

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.game.GameOpenMode
import com.unite.sdk.history.GameHistoryProvider
import com.unite.sdk.history.GameHistoryResult
import com.unite.sdk.history.GameHistoryScope
import com.unite.sdk.history.GameHistoryWriteResult
import com.unite.sdk.view.ComponentContentState
import com.unite.sdk.view.HistoryGamesView
import com.unite.sdk.view.LongBannerView
import com.unite.sdk.view.RandomGamesView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ExpandedInventoryTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val context = test.targetContext
    private val played = listOf("history-17", "history-2", "history-23")

    @Test fun onlyDisplayedCandidatesBindAndReportForRandomHistoryAndLongBanner() {
        assumeTrue(BuildConfig.UNITE_CLIENT_ID.isBlank() && BuildConfig.UNITE_SECRET_KEY.isBlank())
        val images = CopyOnWriteArrayList<String>()
        val appIds = CopyOnWriteArrayList<String>()
        val events = CopyOnWriteArrayList<JSONObject>()
        val asset = ByteArrayOutputStream().use { out ->
            val bitmap = Bitmap.createBitmap(746, 90, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xff3546a9.toInt())
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
        val fixture = LocalSlotFixture { origin, uri, body ->
            val route = uri.path.orEmpty()
            when {
                route.endsWith(".png") -> {
                    images.add(route)
                    if (route == "/banner-2.png") LocalReply(byteArrayOf(), "text/plain", "404 Not Found")
                    else LocalReply(asset, "image/png")
                }
                route.endsWith("/game/slot") -> {
                    val slot = uri.getQueryParameter("slot_id")
                    val prefix = when (slot) {
                        "qa-random" -> "random"
                        "qa-history" -> "history"
                        else -> "banner"
                    }
                    if (prefix == "history") appIds.add(uri.getQueryParameter("app_ids").orEmpty())
                    val count = if (prefix == "banner") 4 else 25
                    val games = JSONArray()
                    for (n in 1..count) {
                        val id = "$prefix-$n"
                        val detail = JSONObject().put("name", id)
                        if (prefix == "banner") {
                            val variant = JSONObject().put("width", if (n == 1) 720 else 746).put("height", 90)
                                .put("url", "$origin/$id.png")
                            detail.put("banner_variants", JSONArray().put(variant))
                        } else detail.put("icon", "$origin/$id.png")
                        games.put(JSONObject().put("id", id).put("link", "$origin/play/$id").put("detail", detail))
                    }
                    val data = JSONObject().put("items", games).put("total", count).put("request_id", "fixture-$prefix")
                        .put("m_icon_mode", "overlay").put("hall_url", "$origin/hall").put("history_url", "$origin/en/recetlyplayed")
                    LocalReply(JSONObject().put("code", 200).put("data", data).toString().toByteArray())
                }
                else -> {
                    if (route.endsWith("/show")) events.add(JSONObject(String(body, Charsets.UTF_8)))
                    LocalReply("""{"code":200}""".toByteArray())
                }
            }
        }
        var activity: MainActivity? = null
        try {
            val host = test.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            activity = host
            lateinit var root: FrameLayout
            lateinit var random: RandomGamesView
            val randomReady = CountDownLatch(1)
            fun show(view: View) {
                root.removeAllViews()
                root.addView(view, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            }
            fun shown(slot: String): List<String> = events.filter { payload ->
                payload.optString("slot_id").split(',').all { it == slot }
            }.flatMap { it.getString("content_ids").split(',') }
            fun awaitExposures(slot: String, minCount: Int): List<String> {
                val timeout = SystemClock.elapsedRealtime() + 8000
                while (shown(slot).size < minCount && SystemClock.elapsedRealtime() < timeout) SystemClock.sleep(50)
                return shown(slot)
            }
            test.runOnMainSync {
                GameSlotSdk.setServerBaseUrl(fixture.origin)
                GameSlotSdk.setEventUrl(fixture.origin)
                GameSlotSdk.init(context, GameSlotSdk.GameSlotConfig("inventory-fixture", "local-only", "fixture"))
                GameSlotSdk.setImpressionTtlMillis(100)
                GameSlotSdk.setMIconEnabled(false)
                GameSlotSdk.setGameOpenMode(GameOpenMode.WEB_VIEW)
                GameSlotSdk.setGameHistoryProvider(object : GameHistoryProvider {
                    override fun read(scope: GameHistoryScope, callback: (GameHistoryResult) -> Unit) {
                        callback(if (scope.origin == fixture.origin) GameHistoryResult.Data(played)
                            else GameHistoryResult.Failure("fixture origin mismatch"))
                    }
                    override fun recordOpen(scope: GameHistoryScope, gameId: String, callback: (GameHistoryWriteResult) -> Unit) =
                        callback(GameHistoryWriteResult.Success)
                    override fun removeUnavailable(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>,
                                                   callback: (GameHistoryWriteResult) -> Unit) = callback(GameHistoryWriteResult.Success)
                })
                root = FrameLayout(host)
                host.setContentView(root)
                random = RandomGamesView(host)
                show(random)
                random.setContentStateListener { if (it == ComponentContentState.READY) randomReady.countDown() }
                random.loadSlot("qa-random")
            }
            assertTrue("25 random candidates rejected", randomReady.await(20, TimeUnit.SECONDS))
            val randomIds = (1..20).map { "random-$it" }
            test.runOnMainSync { assertEquals(randomIds, labels(random, "random-")) }
            assertEquals(randomIds.map { "/$it.png" }.sorted(), images.filter { it.startsWith("/random-") }.sorted())
            val visible = awaitExposures("qa-random", 1)
            assertTrue(visible.isNotEmpty() && visible.all { it in randomIds })

            lateinit var history: HistoryGamesView
            val historyReady = CountDownLatch(1)
            test.runOnMainSync {
                history = HistoryGamesView(host)
                history.setMyGamesEntryVisible(false)
                show(history)
                history.setHistoryStateListener { if (it == HistoryGamesView.HistoryState.CONTENT) historyReady.countDown() }
                history.loadSlot("qa-history")
            }
            assertTrue("25 history candidates rejected", historyReady.await(20, TimeUnit.SECONDS))
            assertEquals(listOf("", played.joinToString(",")), appIds.toList())
            test.runOnMainSync { assertEquals(played, labels(history, "history-")) }
            assertEquals(played.sorted(), awaitExposures("qa-history", 3).sorted())
            assertEquals(played.map { "/$it.png" }.sorted(), images.filter { it.startsWith("/history-") }.sorted())

            lateinit var banner: LongBannerView
            val bannerReady = CountDownLatch(1)
            test.runOnMainSync {
                banner = LongBannerView(host)
                show(banner)
                banner.setContentStateListener { if (it == ComponentContentState.READY) bannerReady.countDown() }
                banner.loadSlot("qa-banner-expanded")
            }
            assertTrue("third exact-size banner not loaded", bannerReady.await(20, TimeUnit.SECONDS))
            test.runOnMainSync { assertEquals(listOf("banner-3"), labels(banner, "banner-")) }
            assertEquals(listOf("banner-3"), awaitExposures("qa-banner-expanded", 1))
            assertEquals(listOf("/banner-2.png", "/banner-3.png"), images.filter { it.startsWith("/banner-") })
            val payloads = JSONArray()
            events.forEach { payload -> payloads.put(JSONObject().put("content_ids", payload.getString("content_ids"))
                .put("slot_id", payload.optString("slot_id")).put("position", payload.optString("position"))) }
            File(context.getExternalFilesDir(null), "expanded-inventory.json").writeText(JSONObject()
                .put("images", JSONArray(images)).put("history_app_ids", JSONArray(appIds))
                .put("received_show_payloads", payloads).toString(2))
        } finally {
            test.runOnMainSync {
                activity?.finish()
                GameSlotSdk.setImpressionTtlMillis(180000)
                GameSlotSdk.setGameHistoryProvider(null)
            }
            fixture.close()
        }
    }

    private fun labels(view: View, prefix: String): List<String> {
        val own = listOfNotNull(view.contentDescription?.toString()?.takeIf { it.startsWith(prefix) })
        return if (view is ViewGroup) own + (0 until view.childCount).flatMap { labels(view.getChildAt(it), prefix) } else own
    }
}
