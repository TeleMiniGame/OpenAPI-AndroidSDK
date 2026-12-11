package com.unite.sdk.demo

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.Gravity
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.WebActivity
import com.unite.sdk.game.GameLauncher
import com.unite.sdk.game.GameOpenMode
import com.unite.sdk.slot.GameSlot
import com.unite.sdk.slot.SlotListener
import com.unite.sdk.view.BigCardView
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
class DisplayedSlotRebindTest {
    @Test fun delayedCoverAndReentrantClickKeepTheDisplayedSlot() {
        assumeTrue(BuildConfig.UNITE_CLIENT_ID.isBlank() && BuildConfig.UNITE_SECRET_KEY.isBlank())
        val test = InstrumentationRegistry.getInstrumentation()
        val context = test.targetContext
        val png = ByteArrayOutputStream().use { out ->
            val bitmap = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xff376eaa.toInt())
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
        val requestedB = CountDownLatch(1)
        val releaseB = CountDownLatch(1)
        val slowCover = LocalSlotFixture { _, _, _ ->
            requestedB.countDown()
            releaseB.await(20, TimeUnit.SECONDS)
            LocalReply(png, "image/png")
        }
        val events = CopyOnWriteArrayList<List<String>>()
        val fixture = LocalSlotFixture { origin, uri, body ->
            val route = uri.path.orEmpty()
            when {
                route.endsWith(".png") -> LocalReply(png, "image/png")
                route.endsWith("/game/slot") -> {
                    val slot = uri.getQueryParameter("slot_id").orEmpty()
                    val id = "game-$slot"
                    val asset = if (slot == "slot-B") slowCover.origin else origin
                    val item = JSONObject().put("id", id).put("link", "$origin/game/$id").put("detail",
                        JSONObject().put("name", id).put("banner", "$asset/$id.png").put("icon", "$origin/$id-icon.png"))
                    val data = JSONObject().put("request_id", "session-$slot").put("total", 1).put("items", JSONArray().put(item))
                    LocalReply(JSONObject().put("code", 200).put("data", data).toString().toByteArray())
                }
                route.endsWith("/show") || route.endsWith("/click") -> {
                    val payload = JSONObject(String(body, Charsets.UTF_8))
                    events.add(listOf(route.substringAfterLast('/'), payload.optString("slot_id"), payload.optString("content_ids")))
                    LocalReply("""{"code":200}""".toByteArray())
                }
                else -> LocalReply(byteArrayOf())
            }
        }
        var host: MainActivity? = null
        val monitor = test.addMonitor(WebActivity::class.java.name, null, true)
        try {
            val activity = test.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            host = activity
            val first = CountDownLatch(1)
            val last = CountDownLatch(1)
            val loaded = CopyOnWriteArrayList<String>()
            lateinit var view: BigCardView
            test.runOnMainSync {
                GameSlotSdk.setServerBaseUrl(fixture.origin)
                GameSlotSdk.setEventUrl(fixture.origin)
                GameSlotSdk.init(context, GameSlotSdk.GameSlotConfig("rebind-fixture", "local-only", "fixture"))
                GameSlotSdk.setImpressionTtlMillis(100)
                GameSlotSdk.setGameOpenMode(GameOpenMode.WEB_VIEW)
                GameLauncher.setWebViewActivity(null)
                view = BigCardView(activity)
                val container = FrameLayout(activity)
                container.addView(view, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
                activity.setContentView(container)
                view.setContentStateListener { }
                view.setSlotListener(object : SlotListener {
                    override fun onSlotLoaded(gs: GameSlot, slotId: String) {
                        loaded.add("${gs.id}@$slotId")
                        if (slotId == "slot-A") first.countDown()
                        if (slotId == "slot-C") last.countDown()
                    }
                    override fun onSlotClick(gs: GameSlot, slotId: String) {
                        assertEquals("game-slot-A@slot-A", "${gs.id}@$slotId")
                        view.loadSlot("slot-C")
                    }
                })
                view.loadSlot("slot-A")
            }
            assertTrue(first.await(15, TimeUnit.SECONDS))
            test.runOnMainSync { view.loadSlot("slot-B") }
            assertTrue(requestedB.await(15, TimeUnit.SECONDS))
            fun awaitEvent(type: String, slot: String) {
                val record = listOf(type, slot, "game-$slot")
                val timeout = SystemClock.elapsedRealtime() + 8000
                while (record !in events && SystemClock.elapsedRealtime() < timeout) SystemClock.sleep(50)
                assertEquals("receiver: $type@$slot", 1, events.count { it == record })
            }
            awaitEvent("show", "slot-A")
            test.runOnMainSync { assertTrue(view.performClick()) }
            assertTrue(last.await(15, TimeUnit.SECONDS))
            releaseB.countDown()
            awaitEvent("click", "slot-A")
            awaitEvent("show", "slot-C")
            assertEquals(listOf("game-slot-A@slot-A", "game-slot-C@slot-C"), loaded.toList())
            assertEquals(3, events.size)
            File(context.getExternalFilesDir(null), "displayed-slot-rebind.json").writeText(
                JSONObject().put("loaded", JSONArray(loaded)).put("show_click_payloads", JSONArray(events)).toString(2))
        } finally {
            releaseB.countDown()
            test.removeMonitor(monitor)
            test.runOnMainSync { host?.finish(); GameSlotSdk.setImpressionTtlMillis(180000) }
            fixture.close()
            slowCover.close()
        }
    }
}
