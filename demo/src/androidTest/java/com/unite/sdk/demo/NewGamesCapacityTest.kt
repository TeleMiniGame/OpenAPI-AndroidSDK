package com.unite.sdk.demo

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.slot.SlotListener
import com.unite.sdk.view.ComponentContentState
import com.unite.sdk.view.NewGamesView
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
class NewGamesCapacityTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val context = test.targetContext

    @Test fun expandedResponsesRenderAndReportOnlyTheFirstTwoGames() {
        assumeTrue(BuildConfig.UNITE_CLIENT_ID.isBlank() && BuildConfig.UNITE_SECRET_KEY.isBlank())
        val images = CopyOnWriteArrayList<String>()
        val received = CopyOnWriteArrayList<JSONObject>()
        val asset = ByteArrayOutputStream().use { out ->
            val bitmap = Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xff1aa7a5.toInt())
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
        val receiver = LocalSlotFixture { origin, uri, body ->
            val route = uri.path.orEmpty()
            val bytes = when {
                route.endsWith(".png") -> {
                    images.add(route)
                    asset
                }
                route.endsWith("/game/slot") -> {
                    val slot = uri.getQueryParameter("slot_id").orEmpty()
                    val count = slot.substringAfterLast('-').toIntOrNull() ?: 1
                    val games = JSONArray()
                    for (n in 1..count) {
                        val id = "$slot-$n"
                        games.put(JSONObject().put("id", id).put("link", "$origin/game/$id")
                            .put("detail", JSONObject().put("name", id).put("banner", "$origin/$id.png")))
                    }
                    val total = if (slot == "capacity-bad") 3 else count
                    JSONObject().put("code", 200).put("data", JSONObject().put("request_id", "fixture-$slot")
                        .put("items", games).put("total", total)).toString().toByteArray()
                }
                else -> {
                    if (route.endsWith("/show")) received.add(JSONObject(String(body, Charsets.UTF_8)))
                    """{"code":200}""".toByteArray()
                }
            }
            val mime = if (route.endsWith(".png")) "image/png" else "application/json"
            LocalReply(bytes, mime)
        }
        val origin = receiver.origin

        var activity: MainActivity? = null
        try {
            val host = test.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            activity = host
            lateinit var view: NewGamesView
            val failures = mutableListOf<String>()
            test.runOnMainSync {
                GameSlotSdk.setServerBaseUrl(origin)
                GameSlotSdk.setEventUrl(origin)
                GameSlotSdk.init(context, GameSlotSdk.GameSlotConfig("capacity-fixture", "local-only", "fixture"))
                GameSlotSdk.setImpressionTtlMillis(100)
                GameSlotSdk.setMIconEnabled(false)
                view = NewGamesView(host)
                view.setSlotListener(object : SlotListener {
                    override fun onSlotFailed(message: String, slotId: String) { failures.add(slotId) }
                })
                host.setContentView(view)
            }
            val records = JSONArray()
            val expectedExposures = mutableListOf<String>()
            for (suffix in listOf("0", "1", "4", "5", "100", "101", "bad")) {
                val slot = "capacity-$suffix"
                val wanted = (1..(suffix.toIntOrNull() ?: 0).coerceAtMost(2)).map { "$slot-$it" }
                val done = CountDownLatch(1)
                var state: ComponentContentState? = null
                test.runOnMainSync {
                    view.setContentStateListener { state = it; done.countDown() }
                    view.loadSlot(slot)
                }
                assertTrue("$slot did not finish", done.await(12, TimeUnit.SECONDS))
                val expectedState = when {
                    suffix == "bad" -> ComponentContentState.FAILED
                    wanted.isEmpty() -> ComponentContentState.EMPTY
                    else -> ComponentContentState.READY
                }
                test.runOnMainSync {
                    assertEquals(expectedState, state)
                    assertEquals(if (suffix == "bad") listOf(slot) else emptyList<String>(), failures)
                    val cards = descendants(view).filter { it.isShown && it.contentDescription?.startsWith("capacity-") == true }
                    assertEquals(wanted, cards.map { it.contentDescription.toString() })
                }
                assertEquals(wanted.map { "/$it.png" }, images.filter { it.startsWith("/$slot-") })
                expectedExposures.addAll(wanted)
                fun ids() = received.toList().flatMap { it.getString("content_ids").split(',') }
                val timeout = SystemClock.elapsedRealtime() + 7000
                while (!ids().containsAll(wanted) && SystemClock.elapsedRealtime() < timeout) SystemClock.sleep(50)
                assertEquals("receiver events after $slot", expectedExposures.sorted(), ids().sorted())
                records.put(JSONObject().put("slot", slot).put("state", state?.name)
                    .put("displayed", JSONArray(wanted)).put("images", JSONArray(images.filter { it.startsWith("/$slot-") })))
            }
            val payloads = JSONArray()
            received.forEach { payload ->
                val ids = payload.getString("content_ids").split(',')
                val slots = payload.getString("slot_id").split(',')
                assertTrue(slots.size == 1 || slots.size == ids.size)
                ids.forEachIndexed { i, id -> assertEquals(id.substringBeforeLast('-'), slots.getOrElse(i) { slots.single() }) }
                payloads.put(JSONObject().put("content_ids", payload.getString("content_ids")).put("slot_id", payload.getString("slot_id")))
            }
            File(context.getExternalFilesDir(null), "new-games-capacity.json").writeText(
                JSONObject().put("cases", records).put("received_show_payloads", payloads).toString(2))
        } finally {
            test.runOnMainSync { activity?.finish(); GameSlotSdk.setImpressionTtlMillis(180000) }
            receiver.close()
        }
    }

    private fun descendants(root: View): List<View> =
        if (root is ViewGroup) listOf(root) + (0 until root.childCount).flatMap { descendants(root.getChildAt(it)) }
        else listOf(root)
}
