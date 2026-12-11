package com.unite.sdk.demo

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.WebActivity
import com.unite.sdk.game.GameLauncher
import com.unite.sdk.game.GameOpenMode
import com.unite.sdk.slot.GameCenterEntry
import com.unite.sdk.slot.GameSlot
import com.unite.sdk.slot.SlotListener
import com.unite.sdk.view.GameCenterView
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class HallCompatibilityTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val context = test.targetContext

    private class HallServer : java.io.Closeable {
        private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val base = "http://127.0.0.1:${server.localPort}"
        val requests = AtomicInteger()
        @Volatile var address = "A"
        @Volatile var apiFailure = false
        fun url(letter: String) = "$base/hall/$letter?q=1%2F2#full"
        init { thread(isDaemon = true) {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { client.use { runCatching { serve(it) } } }
            }
        } }
        private fun serve(socket: Socket) {
            val input = socket.getInputStream().bufferedReader()
            val path = input.readLine()?.split(" ")?.getOrNull(1)?.substringBefore('?') ?: return
            while (!input.readLine().isNullOrEmpty()) { /* consume headers */ }
            val slot = path.endsWith("/game/slot")
            if (slot) requests.incrementAndGet()
            val failed = slot && apiFailure || path == "/broken"
            val data = when {
                failed -> "unavailable"
                slot -> """{"code":200,"data":{"hall_url":"${url(address)}","items":[],"total":0,"request_id":"fixture"}}"""
                path.contains("/report/") -> """{"code":200}"""
                else -> "<html><title>Local hall $path</title><body>$path</body></html>"
            }.toByteArray()
            val type = if (slot || path.contains("/report/")) "application/json" else "text/html"
            val status = if (failed) "503 Unavailable" else "200 OK"
            socket.getOutputStream().apply {
                write("HTTP/1.1 $status\r\nCache-Control: no-store\r\nContent-Type: $type\r\nConnection: close\r\nContent-Length: ${data.size}\r\n\r\n".toByteArray())
                write(data)
            }
        }
        override fun close() = server.close()
    }

    @Test fun freshExpiredRestoredAndForcedPathsUseTheSameMerchantResponse() {
        assumeTrue(BuildConfig.DEBUG && BuildConfig.UNITE_CLIENT_ID.isBlank() && BuildConfig.UNITE_SECRET_KEY.isBlank())
        HallServer().use { server ->
            val scenario = ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java))
            lateinit var home: MainActivity
            scenario.onActivity { home = it }
            try {
                test.runOnMainSync {
                    GameSlotSdk.setServerBaseUrl(server.base)
                    GameSlotSdk.setEventUrl(server.base)
                    GameSlotSdk.setAdCacheTtlMillis(86_400_000L)
                    GameSlotSdk.setCountry("US")
                    GameSlotSdk.setLanguage("en")
                    GameSlotSdk.init(context, GameSlotSdk.GameSlotConfig("fixture", "local-only", "hall-user"))
                    GameSlotSdk.setGameOpenMode(GameOpenMode.WEB_VIEW)
                    GameLauncher.setWebViewActivity(null)
                }
                val slot = "hall-test"
                fun fetch(): GameCenterEntry {
                    val done = CountDownLatch(1)
                    var entry: Result<GameCenterEntry>? = null
                    test.runOnMainSync { GameCenterEntry.load(slot) { entry = it; done.countDown() } }
                    assertTrue("hall response", done.await(5, TimeUnit.SECONDS))
                    return entry!!.getOrThrow()
                }
                val first = fetch()
                val state = first.saveState()
                assertEquals(server.url("A"), first.url)
                assertEquals(state.getLong("receivedAt"), fetch().saveState().getLong("receivedAt"))
                assertEquals(1, server.requests.get())
                assertNotNull(GameCenterEntry.restore(slot, state))
                assertNull(GameCenterEntry.restore("different-slot", state))
                assertNull(GameCenterEntry.restore(slot, Bundle(state).apply { remove("receivedAt") }))
                assertNull(GameCenterEntry.restore(slot, Bundle(state).apply {
                    putLong("receivedAt", System.currentTimeMillis() - 86_400_000L)
                }))

                var hall = HallFragment.newInstance(slot)
                lateinit var snapshotA: androidx.fragment.app.Fragment.SavedState
                fun web() = (hall.requireView() as ViewGroup).getChildAt(0) as WebView
                fun ready(target: String) = await("page $target") { web().isShown && web().url == target && web().progress == 100 }
                fun retry() = descendants(hall.requireView()).filterIsInstance<Button>().single()
                test.runOnMainSync {
                    // Mount the actual demo tab with the local slot (the fixture APK has no merchant slots).
                    home.supportFragmentManager.beginTransaction().replace(R.id.main_page, hall, "hall").commitNow()
                    home.findViewById<View>(R.id.hall_tab).performClick()
                }
                ready(server.url("A"))
                test.runOnMainSync { web().loadUrl(server.base + "/progress") }
                ready(server.base + "/progress")
                test.runOnMainSync {
                    home.supportFragmentManager.beginTransaction().hide(hall).commitNow()
                    home.supportFragmentManager.beginTransaction().show(hall).commitNow()
                }
                ready(server.base + "/progress")
                scenario.recreate()
                scenario.onActivity {
                    home = it
                    hall = home.supportFragmentManager.findFragmentByTag("hall") as HallFragment
                    val current = ViewModelProvider(hall)[HallEntryModel::class.java].result.value!!.getOrThrow()
                    assertEquals(state.getLong("receivedAt"), current.saveState().getLong("receivedAt"))
                }
                ready(server.base + "/progress")
                assertEquals(1, server.requests.get())
                test.runOnMainSync {
                    snapshotA = requireNotNull(home.supportFragmentManager.saveFragmentInstanceState(hall))
                }

                // Simulate the last second of a 24-hour lifetime, then re-enter the existing tab.
                test.runOnMainSync {
                    home.supportFragmentManager.beginTransaction().hide(hall).commitNow()
                    val aged = Bundle(state).apply { putLong("receivedAt", System.currentTimeMillis() - 86_399_000L) }
                    val model = ViewModelProvider(hall)[HallEntryModel::class.java]
                    model.result.value = Result.success(requireNotNull(GameCenterEntry.restore(slot, aged)))
                    GameSlotSdk.setAdCacheTtlMillis(0)
                    server.address = "B"
                }
                SystemClock.sleep(1100)
                assertEquals(1, server.requests.get())
                test.runOnMainSync { home.supportFragmentManager.beginTransaction().show(hall).commitNow() }
                ready(server.url("B"))
                assertNull("obsolete A must not restore", GameCenterEntry.restore(slot, state))
                test.runOnMainSync {
                    assertFalse(web().canGoBack())
                    GameSlotSdk.setAdCacheTtlMillis(86_400_000L)
                    web().loadUrl(server.base + "/broken")
                }
                await("page failure") { retry().isShown }
                server.apiFailure = true
                test.runOnMainSync { retry().performClick() }
                await("forced API failure is retryable") { server.requests.get() == 3 && retry().isShown }
                server.address = "C"
                server.apiFailure = false
                test.runOnMainSync { retry().performClick() }
                ready(server.url("C"))
                test.runOnMainSync { assertFalse(web().canGoBack()) }
                assertEquals(4, server.requests.get())

                // Recreate the actual fragment from a process-style snapshot of A after C is current.
                test.runOnMainSync {
                    hall = HallFragment.newInstance(slot).apply { setInitialSavedState(snapshotA) }
                    home.supportFragmentManager.beginTransaction().replace(R.id.main_page, hall, "hall").commitNow()
                }
                ready(server.url("C"))
                assertEquals(4, server.requests.get())
                test.runOnMainSync { assertFalse(web().canGoBack()) }

                val loaded = CountDownLatch(1)
                lateinit var tile: GameCenterView
                test.runOnMainSync {
                    tile = GameCenterView(home)
                    home.setContentView(tile)
                    tile.setSlotListener(object : SlotListener {
                        override fun onSlotLoaded(gs: GameSlot, slotId: String) { loaded.countDown() }
                    })
                    tile.loadSlot(slot)
                }
                assertTrue(loaded.await(5, TimeUnit.SECONDS))
                server.address = "D"
                val monitor = test.addMonitor(WebActivity::class.java.name, null, false)
                try {
                    test.runOnMainSync { GameSlotSdk.setLanguage("fr"); tile.performClick() }
                    val activity = test.waitForMonitorWithTimeout(monitor, 7000) ?: error("Standard hall did not open")
                    try {
                        assertEquals(server.url("D"), activity.intent.getStringExtra("URL"))
                        server.address = "E"
                        test.runOnMainSync {
                            activity.findViewById<WebView>(com.unite.sdk.R.id.webview).loadUrl(server.base + "/broken")
                        }
                        fun retryButton() = descendants(activity.window.decorView).filterIsInstance<Button>().single()
                        await("standard WebView page failed") { retryButton().isShown }
                        test.runOnMainSync { retryButton().performClick() }
                        await("standard hall retry bypasses disk") {
                            activity.findViewById<WebView>(com.unite.sdk.R.id.webview).url == server.url("E")
                        }
                        test.runOnMainSync { assertFalse(activity.findViewById<WebView>(com.unite.sdk.R.id.webview).canGoBack()) }
                    } finally { test.runOnMainSync { activity.finish() } }
                } finally { test.removeMonitor(monitor) }
            } finally {
                test.runOnMainSync {
                    GameSlotSdk.setLanguage("")
                    GameSlotSdk.setCountry("")
                    GameSlotSdk.setAdCacheTtlMillis(5000L)
                }
                scenario.close()
            }
        }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
    private fun await(label: String, predicate: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 12000
        while (SystemClock.elapsedRealtime() < end) {
            var ready = false
            test.runOnMainSync { ready = predicate() }
            if (ready) return
            SystemClock.sleep(60)
        }
        fail(label)
    }
}
