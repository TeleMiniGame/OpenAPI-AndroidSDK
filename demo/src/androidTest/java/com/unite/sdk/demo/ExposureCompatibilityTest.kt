package com.unite.sdk.demo

import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.WebActivity
import com.unite.sdk.game.GameLauncher
import com.unite.sdk.history.*
import com.unite.sdk.utils.ExposureStore
import com.unite.sdk.view.BigVideoView
import com.unite.sdk.view.HistoryGamesView
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class ExposureCompatibilityTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val context = test.targetContext
    private val prefs get() = context.getSharedPreferences("unite_sdk_exposure", 0)

    private class Receiver(holdFirstShow: Boolean = false) : Closeable {
        private val rejectFirst = AtomicBoolean(holdFirstShow)
        val receivedFirstShow = CountDownLatch(1)
        val releaseFirstShow = CountDownLatch(1)
        val results = CopyOnWriteArrayList<Pair<JSONObject,Int>>()
        val events = CopyOnWriteArrayList<Pair<String, JSONObject>>()
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${server.localPort}"
        @Volatile var videoId = "A"
        val worker = thread(isDaemon = true) {
            val png = ByteArrayOutputStream().also {
                Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,it)
            }.toByteArray()
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { socket.use {
                    val input = socket.getInputStream().bufferedReader(Charsets.UTF_8)
                    val path = Uri.parse(input.readLine()?.split(' ')?.getOrNull(1) ?: return@use)
                    var length = 0
                    while (true) {
                        val line = input.readLine().orEmpty()
                        if (line.isEmpty()) break
                        if (line.startsWith("Content-Length:",true)) length=line.substringAfter(':').trim().toInt()
                    }
                    val route = path.path.orEmpty()
                    var status = 200
                    var event: JSONObject? = null
                    val bytes = when {
                        route == "/image.png" -> png
                        route.contains("/report/") -> {
                            // Fixture identity, titles and payload values are ASCII.
                            val data = CharArray(length)
                            var offset = 0
                            while (offset < length) {
                                val n = input.read(data,offset,length-offset)
                                if (n < 0) return@use
                                offset += n
                            }
                            val received = JSONObject(String(data))
                            events.add(route.substringAfterLast('/') to received)
                            event = received
                            if (route.endsWith("/show") && rejectFirst.compareAndSet(true,false)) {
                                receivedFirstShow.countDown()
                                releaseFirstShow.await(8,TimeUnit.SECONDS)
                                status = 503
                            }
                            """{"code":200}""".toByteArray()
                        }
                        route.endsWith("/game/slot") -> {
                            val id = if (path.getQueryParameter("slot_id") == "video") videoId else "A"
                            """{"code":200,"data":{"request_id":"test-response","total":1,"hall_url":"$url/","history_url":"$url/en/recetlyplayed","items":[{"id":"$id","link":"$url/play/$id","detail":{"name":"$id","icon":"$url/image.png","banner":"$url/image.png"}}]}}""".toByteArray()
                        }
                        else -> "<html>Local game</html>".toByteArray()
                    }
                    val type = when { route.endsWith(".png") -> "image/png"; route.startsWith("/play/") -> "text/html"; else -> "application/json" }
                    runCatching {
                        socket.getOutputStream().apply {
                            val reason = if (status == 200) "OK" else "Service Unavailable"
                            write("HTTP/1.1 $status $reason\r\nConnection: close\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\n\r\n".toByteArray())
                            write(bytes)
                            flush()
                            event?.let { results.add(it to status) }
                        }
                    }
                } }
            }
        }
        override fun close() { releaseFirstShow.countDown(); server.close(); worker.join(2000) }
    }

    private fun configure(receiver: Receiver, clear: Boolean = true) {
        assumeTrue(BuildConfig.UNITE_CLIENT_ID.isBlank() && BuildConfig.UNITE_SECRET_KEY.isBlank())
        test.runOnMainSync {
            GameSlotSdk.setServerBaseUrl(receiver.url)
            GameSlotSdk.setEventUrl(receiver.url)
            GameSlotSdk.setCountry("US")
            GameSlotSdk.setLanguage("en")
            GameSlotSdk.init(context, GameSlotSdk.GameSlotConfig("fixture", "fixture", "fixture"))
            if (clear) ExposureStore.clearAll()
            GameSlotSdk.setImpressionTtlMillis(180_000)
            GameLauncher.setWebViewActivity(WebActivity::class.java)
            GameSlotSdk.setGameHistoryProvider(object : GameHistoryProvider {
                override fun read(scope: GameHistoryScope, callback: (GameHistoryResult)->Unit) =
                    callback(GameHistoryResult.Data(listOf("A")))
                override fun recordOpen(scope: GameHistoryScope, gameId: String, callback: (GameHistoryWriteResult)->Unit) =
                    callback(GameHistoryWriteResult.Success)
                override fun removeUnavailable(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>,
                    callback: (GameHistoryWriteResult)->Unit) = callback(GameHistoryWriteResult.Success)
            })
        }
    }

    private fun await(label: String, check: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 20_000
        while (!check() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(60)
        assertTrue(label, check())
    }

    private fun drain() = test.runOnMainSync {
        // Advance the outbox deadline only after all navigation steps, keeping the real 3-minute grouping.
        prefs.edit().putLong("pending_report_at_ms",1L).apply()
        GameSlotSdk.setImpressionTtlMillis(180_000)
    }

    private fun evidence(receiver: Receiver, name: String) {
        val receipts = org.json.JSONArray()
        receiver.events.forEach { (event, payload) ->
            val row = JSONObject().put("event", event)
            for (key in listOf("content_ids", "slot_id", "position"))
                if (payload.has(key)) row.put(key, payload.get(key))
            receiver.results.find { it.first === payload }?.let { row.put("http_status", it.second) }
            receipts.put(row)
        }
        java.io.File(context.getExternalFilesDir(null), "exposure-$name.json").writeText(receipts.toString(2))
    }

    private fun pending() = org.json.JSONArray(prefs.getString("pending_events_v2","[]")).length()

    @Test fun retainedHomeAndNewHomeReportTwoVideoShowsOneHistoryShowAndOneHistoryClick() {
        Receiver().use { receiver ->
            configure(receiver)
            fun bind(scenario: ActivityScenario<MainActivity>, history: Boolean): HistoryGamesView? {
                var historyView: HistoryGamesView? = null
                scenario.onActivity { activity ->
                    val scroll = activity.findViewById<ScrollView>(R.id.home_scroll)
                    val feed = scroll.getChildAt(0) as LinearLayout
                    feed.removeAllViews()
                    val video = BigVideoView(activity)
                    feed.addView(video, LinearLayout.LayoutParams(scroll.width.coerceAtLeast(360)/2,-2))
                    video.loadSlot("video")
                    if (history) {
                        historyView = HistoryGamesView(activity).apply {
                            feed.addView(this); loadSlot("history")
                        }
                    }
                }
                return historyView
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val history = bind(scenario, true)!!
                await("video and history qualified") { pending() == 2 }
                val monitor = test.addMonitor(WebActivity::class.java.name,null,false)
                try {
                    scenario.onActivity {
                        val matches = arrayListOf<View>()
                        history.findViewsWithText(matches,"A",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                        assertTrue((matches.single { it.contentDescription?.toString() == "A" }.parent as View).performClick())
                    }
                    val game = test.waitForMonitorWithTimeout(monitor,10_000)
                    assertNotNull("Opened game WebView",game)
                    test.runOnMainSync { game.finish() }
                } finally { test.removeMonitor(monitor) }
                await("history click received") { receiver.events.any { it.first == "click" } }
                scenario.onActivity { host ->
                    val scroll = host.findViewById<ScrollView>(R.id.home_scroll)
                    val feed = scroll.getChildAt(0) as LinearLayout
                    feed.addView(View(host), LinearLayout.LayoutParams(1,scroll.height*2))
                }
                scenario.onActivity { it.findViewById<ScrollView>(R.id.home_scroll).fullScroll(View.FOCUS_DOWN) }
                SystemClock.sleep(1000)
                scenario.onActivity { it.findViewById<ScrollView>(R.id.home_scroll).fullScroll(View.FOCUS_UP) }
                SystemClock.sleep(1000)
                scenario.onActivity { it.findViewById<View>(R.id.hall_tab).performClick() }
                scenario.onActivity { it.findViewById<View>(R.id.native_tab).performClick() }
                bind(scenario,true)
                SystemClock.sleep(1300)
                scenario.recreate()
                bind(scenario,true)
                SystemClock.sleep(1300)
                assertEquals(2,pending())
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                bind(scenario,false)
                await("new page qualified within same window") { pending()==3 }
                drain()
                await("wire received each occurrence") { receiver.events.count { it.first=="show" }==3 }
                val shows = receiver.events.filter { it.first=="show" }.map { it.second }
                assertEquals(listOf("history","video","video"),shows.map { it.getString("slot_id") }.sorted())
                assertTrue(shows.all { it.getString("content_ids")=="A" && !it.has("position") })
                val click = receiver.events.single { it.first=="click" }.second
                assertEquals("history",click.getString("slot_id"))
                assertEquals("A",click.getString("content_ids"))
                evidence(receiver,"retained-home")
            }
        }
    }

    @Test fun reversedOrderHiddenTileAndNewGameAtSameSlot() {
        Receiver().use { receiver ->
            configure(receiver)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var video: BigVideoView
                lateinit var hidden: BigVideoView
                scenario.onActivity { host ->
                    GameSlotSdk.setAdCacheTtlMillis(0)
                    GameSlotSdk.setAdCacheFallbackMaxAgeMillis(0)
                    val scroll = host.findViewById<ScrollView>(R.id.home_scroll)
                    val feed = scroll.getChildAt(0) as LinearLayout
                    feed.removeAllViews()
                    HistoryGamesView(host).also { feed.addView(it); it.loadSlot("history") }
                    video = BigVideoView(host).apply {
                        visibility=View.INVISIBLE
                        feed.addView(this, LinearLayout.LayoutParams(250,-2))
                        loadSlot("video")
                    }
                    hidden = BigVideoView(host).apply {
                        visibility=View.INVISIBLE
                        feed.addView(this, LinearLayout.LayoutParams(250,-2))
                        loadSlot("never")
                    }
                }
                await("history qualified first") { pending()==1 }
                scenario.onActivity { hidden.visibility=View.VISIBLE }
                SystemClock.sleep(200)
                scenario.onActivity { hidden.visibility=View.INVISIBLE; video.visibility=View.VISIBLE }
                await("video qualified second") { pending()==2 }
                receiver.videoId = "B"
                scenario.onActivity { video.loadSlot("video") }
                await("new game qualified at existing slot") { pending()==3 }
                drain()
                await("one history and both video games received") {
                    receiver.events.filter { it.first=="show" }.sumOf { it.second.getString("content_ids").split(',').size } == 3
                }
                val shows = receiver.events.filter { it.first=="show" }
                assertEquals("history",shows.first().second.getString("slot_id"))
                val games = shows.filter { it.second.getString("slot_id")=="video" }
                    .flatMap { it.second.getString("content_ids").split(',') }
                assertEquals(listOf("A","B"),games)
                assertFalse(shows.any { it.second.getString("slot_id")=="never" })
                evidence(receiver,"reverse-and-short-dwell")
            }
        }
    }

    @Test fun pageReopenedDuringHeldFailedRequestDeliversBothOccurrences() {
        Receiver(holdFirstShow = true).use { receiver ->
            configure(receiver)
            fun displayVideo(scenario: ActivityScenario<MainActivity>) {
                scenario.onActivity { activity ->
                    val scroll = activity.findViewById<ScrollView>(R.id.home_scroll)
                    val feed = scroll.getChildAt(0) as LinearLayout
                    feed.removeAllViews()
                    BigVideoView(activity).also {
                        feed.addView(it, LinearLayout.LayoutParams(250,-2))
                        it.loadSlot("video")
                    }
                }
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                displayVideo(scenario)
                await("first page qualified") { pending()==1 }
                drain()
                assertTrue("first show reached server",receiver.receivedFirstShow.await(8,TimeUnit.SECONDS))
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                displayVideo(scenario)
                await("second page qualified while first request held") { pending()==1 }
                assertEquals(1,org.json.JSONArray(prefs.getString("sending_events_v2","[]")).length())
                receiver.releaseFirstShow.countDown()
                await("503 restored first occurrence alongside second") { pending()==2 }
                drain()
                await("two accepted shows") { receiver.results.count { it.second == 200 } == 2 }
                assertEquals(listOf(503,200,200), receiver.results.map { it.second })
                assertTrue(receiver.results.all { (payload, _) ->
                    payload.getString("content_ids")=="A" && payload.getString("slot_id")=="video" && !payload.has("position")
                })
                evidence(receiver,"held-retry")
            }
        }
    }

    internal fun seedForNextProcess() {
        Receiver().use { receiver ->
            configure(receiver)
            // Leave an unacknowledged snapshot and another occurrence in the durable pending list.
            ExposureStore.queueExposures(listOf("A"),1,0,mapOf("A" to 7),mapOf("A" to "video"))
            assertNotNull(ExposureStore.beginFlush(0))
            ExposureStore.queueExposures(listOf("A"),1,180_000,null,mapOf("A" to "video"))
            assertTrue(prefs.edit().commit())
            val state = context.getSharedPreferences("exposure-fixture",0)
            assertTrue(state.edit().putInt("seed_pid",android.os.Process.myPid()).commit())
        }
    }

    internal fun receiveInFreshProcess() {
        val seedPid = context.getSharedPreferences("exposure-fixture",0).getInt("seed_pid",-1)
        assertTrue("run seed first",seedPid>0)
        assertNotEquals("new target process required", seedPid, android.os.Process.myPid())
        Receiver().use { receiver ->
            configure(receiver, clear=false)
            await("cold init recovered both snapshots") { receiver.results.size==2 }
            assertTrue(receiver.results.all { (payload, status) ->
                status==200 && payload.getString("content_ids")=="A" && payload.getString("slot_id")=="video"
            })
            assertEquals(listOf("7",null),receiver.results.map { (payload,_) ->
                if (payload.has("position")) payload.getString("position") else null
            })
            evidence(receiver,"cold-process")
        }
    }

    @Test fun retryAndLegacyRecoveryPreserveOccurrencesAndMissingPositionsOnWire() {
        Receiver().use { receiver ->
            configure(receiver)
            prefs.edit().clear().putStringSet("in_flight_ids",setOf("A")).putString("in_flight_slot_ids","""{"A":"history"}""")
                .putStringSet("pending_ids",setOf("legacy")).apply()
            ExposureStore.recoverInFlight(180_000)
            val recovered = ExposureStore.beginFlush(0)!!
            assertEquals(listOf("A"),recovered.ids)
            assertEquals("history", recovered.slotIds["A"])
            // An additional cycle while the previous batch is in flight is a separate event.
            ExposureStore.queueExposures(listOf("A"),1,180_000,mapOf("A" to 7),mapOf("A" to "random"))
            ExposureStore.queueExposures(listOf("A"),1,180_000,null,mapOf("A" to "history"))
            ExposureStore.completeFlushFailure(0)
            drain()
            await("retried entries and later cycles received") { receiver.events.count { it.first=="show" }==4 }
            val payloads = receiver.events.map { it.second }
            assertTrue(payloads.single { it.getString("content_ids")=="legacy" }.let { !it.has("slot_id") && !it.has("position") })
            assertEquals("7",payloads.single { it.optString("slot_id")=="random" }.getString("position"))
            val histories = payloads.filter { it.optString("slot_id")=="history" }
            assertEquals(2,histories.size)
            assertTrue(histories.all { it.getString("content_ids")=="A" && !it.has("position") })
            evidence(receiver,"recovery")
        }
    }
}


/** Run each phase in a separate instrumentation session against the same test installation. */
@RunWith(AndroidJUnit4::class)
class ExposureProcessRecoveryTest {
    @Test fun seed() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("exposurePhase")=="seed")
        ExposureCompatibilityTest().seedForNextProcess()
    }

    @Test fun verify() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("exposurePhase")=="verify")
        ExposureCompatibilityTest().receiveInFreshProcess()
    }
}
