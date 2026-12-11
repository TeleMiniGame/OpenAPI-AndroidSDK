package com.unite.sdk.demo

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.widget.LinearLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.WebActivity
import com.unite.sdk.game.GameLauncher
import com.unite.sdk.game.GameOpenMode
import com.unite.sdk.view.ComponentContentState
import com.unite.sdk.view.GameFlowView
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
class GameFlowPagingTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val context = test.targetContext

    @Test fun pairedPageOfFiftyAndRestartedShortPagesKeepOriginalPositions() {
        assumeTrue(BuildConfig.UNITE_CLIENT_ID.isBlank() && BuildConfig.UNITE_SECRET_KEY.isBlank())
        val calls = CopyOnWriteArrayList<List<String?>>()
        val events = CopyOnWriteArrayList<List<String>>()
        val png = ByteArrayOutputStream().use { out ->
            val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xffb97a41.toInt())
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
        val server = LocalSlotFixture { origin, uri, body ->
            val route = uri.path.orEmpty()
            when {
                route.endsWith("/game/slot") -> {
                    val slot = uri.getQueryParameter("slot_id")
                    val page = uri.getQueryParameter("page")
                    val session = uri.getQueryParameter("request_id")
                    calls.add(listOf(slot, page, uri.getQueryParameter("page_size"), session))
                    fun pageData(ids: List<String>, total: Int, token: String): LocalReply {
                        val games = JSONArray()
                        ids.forEach { id ->
                            games.put(JSONObject().put("id", id).put("link", "$origin/play/$id")
                                .put("detail", JSONObject().put("name", id).put("icon", "$origin/$id.png")))
                        }
                        return LocalReply(JSONObject().put("code", 200).put("data", JSONObject().put("request_id", token)
                            .put("total", total).put("items", games)).toString().toByteArray())
                    }
                    when {
                        slot == "flow-pair" -> pageData((1..50).map { "tile-$it" }, 75, "paired")
                        page == "1" && calls.count { it[0] == "flow-small" && it[1] == "1" } == 1 ->
                            pageData(listOf("old-A", "old-B"), 6, "expired")
                        session == "expired" -> LocalReply("""{"code":500,"message":"paging session expired, please request from page 1"}""".toByteArray())
                        page == "1" -> pageData(listOf("new-A", "new-A"), 6, "current")
                        page == "2" -> pageData(emptyList(), 6, "current")
                        else -> pageData(listOf("new-A", "new-B"), 6, "current")
                    }
                }
                route == "/tile-2.png" -> LocalReply(byteArrayOf(), "text/plain", "404 Not Found")
                route.endsWith(".png") -> LocalReply(png, "image/png")
                route.endsWith("/show") || route.endsWith("/click") -> {
                    val json = JSONObject(String(body, Charsets.UTF_8))
                    events.add(listOf(route.substringAfterLast('/'), json.optString("slot_id"), json.optString("content_ids"),
                        json.optString("position"), json.optString("session_id")))
                    LocalReply("""{"code":200}""".toByteArray())
                }
                else -> LocalReply("local game fixture".toByteArray(), "text/plain")
            }
        }

        var host: MainActivity? = null
        try {
            val activity = test.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            host = activity
            val pairedReady = CountDownLatch(2)
            lateinit var first: GameFlowView
            lateinit var second: GameFlowView
            test.runOnMainSync {
                GameSlotSdk.setServerBaseUrl(server.origin)
                GameSlotSdk.setEventUrl(server.origin)
                GameSlotSdk.init(context, GameSlotSdk.GameSlotConfig("flow-fixture", "local-only", "fixture"))
                GameSlotSdk.setMIconEnabled(false)
                GameSlotSdk.setGameOpenMode(GameOpenMode.WEB_VIEW)
                GameLauncher.setWebViewActivity(null)
                val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                first = GameFlowView(activity)
                second = GameFlowView(activity)
                for (view in listOf(first, second)) {
                    root.addView(view, LinearLayout.LayoutParams(-1, -2))
                    view.setContentStateListener { if (it == ComponentContentState.READY) pairedReady.countDown() }
                }
                activity.setContentView(root)
                first.loadSlot("flow-pair", second, 50)
            }
            assertTrue("paired grids did not load", pairedReady.await(20, TimeUnit.SECONDS))
            fun titles(view: GameFlowView) = (0 until view.childCount).map { view.getChildAt(it).contentDescription.toString() }
            val nextReady = CountDownLatch(1)
            test.runOnMainSync {
                val available = (1..19).filter { it != 2 }.map { "tile-$it" }
                assertEquals(available.take(9), titles(first))
                assertEquals(available.drop(9), titles(second))
                assertEquals(listOf(listOf("flow-pair", "1", "50", null)), calls.toList())
                // A fresh single-grid load uses its own session, with a different page size.
                first.setContentStateListener { if (it == ComponentContentState.READY) nextReady.countDown() }
                first.loadSlot("flow-small", 2)
            }
            assertTrue("restarted sequence did not load", nextReady.await(20, TimeUnit.SECONDS))
            test.runOnMainSync { assertEquals(listOf("new-A", "new-B"), titles(first)) }
            assertEquals(listOf(
                listOf("flow-small", "1", "2", null), listOf("flow-small", "2", null, "expired"),
                listOf("flow-small", "1", "2", null), listOf("flow-small", "2", null, "current"),
                listOf("flow-small", "3", null, "current")
            ), calls.filter { it[0] == "flow-small" })
            fun awaitEvent(type: String, id: String, position: Int) {
                val expected = listOf(type, "flow-small", id, "$position", "current")
                val timeout = SystemClock.elapsedRealtime() + 9000
                while (expected !in events && SystemClock.elapsedRealtime() < timeout) SystemClock.sleep(50)
                assertEquals("wire event $expected", 1, events.count { it == expected })
            }
            awaitEvent("show", "new-A", 1)
            awaitEvent("show", "new-B", 6)
            val monitor = test.addMonitor(WebActivity::class.java.name, null, true)
            try {
                test.runOnMainSync { assertTrue(first.getChildAt(1).performClick()) }
                awaitEvent("click", "new-B", 6)
            } finally {
                test.removeMonitor(monitor)
            }
            assertEquals(3, events.count { it[1] == "flow-small" })
            File(context.getExternalFilesDir(null), "game-flow-pages.json").writeText(
                JSONObject().put("requests_slot_page_size_session", JSONArray(calls))
                    .put("events_type_slot_game_position_session", JSONArray(events)).toString(2))
        } finally {
            test.runOnMainSync { host?.finish() }
            server.close()
        }
    }
}
