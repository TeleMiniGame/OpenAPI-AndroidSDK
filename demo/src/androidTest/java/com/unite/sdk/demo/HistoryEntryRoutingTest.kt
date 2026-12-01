package com.unite.sdk.demo

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unite.sdk.view.HistoryGamesView
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Disposable HTTPS fixture; see demo/fixtures/history_entry_server.py. Production APKs always skip. */
@RunWith(AndroidJUnit4::class)
class HistoryEntryRoutingTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val context = test.targetContext
    private val base = "https://localhost:18751"
    private val other = "https://127.0.0.1:18751"

    @Test fun standardTileAndCustomerHeadingRespectTheTrustedResponse() {
        assumeTrue(BuildConfig.DEBUG && BuildConfig.UNITE_COMPONENT_BASE_URL == base &&
            BuildConfig.UNITE_EVENT_BASE_URL == base && BuildConfig.UNITE_HISTORY_GAMES_SLOT_ID == "qa-history" &&
            BuildConfig.UNITE_CLIENT_ID == "local-test" && InstrumentationRegistry.getArguments().getString("historyFixture") == "true")
        runCase("zh", base, """[{"id":"only-one"}]""", HistoryGamesView.HistoryState.CONTENT, "/en/recetlyplayed?via=detail&field=a%2Fb&field=b#panel")
        runCase("fr", other, """[{"id":"only-one"}]""", HistoryGamesView.HistoryState.CONTENT, "/fr/recetlyplayed?via=detail&field=a%2Fb&field=b#panel")
        runCase("empty", base, "[]", HistoryGamesView.HistoryState.EMPTY, "/zh/recetlyplayed?via=hall#lobby")
        runCase("unavailable", base, "{invalid", HistoryGamesView.HistoryState.FAILED, "/en/recetlyplayed?via=initial&field=a%2Fb&field=b#panel")
        runCase("expired", base, """[{"id":"only-one"}]""", HistoryGamesView.HistoryState.FAILED, "/en/recetlyplayed?via=detail&field=a%2Fb&field=b#panel")
        runCase("foreign", base, "[]", HistoryGamesView.HistoryState.FAILED, null)
    }

    private fun runCase(case: String, origin: String, snapshot: String, state: HistoryGamesView.HistoryState, target: String?) {
        assertEquals("ready", URL("$base/fixture/scenario/$case").openStream().bufferedReader().use { it.readText() })
        seed(origin, snapshot)
        val home = test.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            if (state == HistoryGamesView.HistoryState.CONTENT) {
                var heading: View? = null
                await("visible demo title for $case") {
                    heading = find(home.window.decorView, home.getString(R.string.open_recent_games))
                    heading != null
                }
                verifyTap(heading!!, origin + target, "$case demo heading")
            }

            lateinit var standard: HistoryGamesView
            val settled = CountDownLatch(1)
            test.runOnMainSync {
                standard = HistoryGamesView(home)
                standard.setHistoryStateListener { if (it == state) settled.countDown() }
                home.setContentView(standard)
                standard.loadSlot("qa-standard-$case")
            }
            assertTrue("standard component $case should settle as $state", settled.await(15, TimeUnit.SECONDS))
            val entry = find(standard, "My Games") ?: error("My Games is missing")
            if (target != null) {
                verifyTap(entry, origin + target, "$case standard My Games")
            } else {
                var opened = true
                test.runOnMainSync { opened = standard.openHistoryPage() }
                assertFalse("invalid response must not enable the title API", opened)
                val monitor = test.addMonitor(CustomerGameActivity::class.java.name, null, false)
                try {
                    tap(entry)
                    assertNull("invalid response launched a game page",test.waitForMonitorWithTimeout(monitor,1200))
                } finally { test.removeMonitor(monitor) }
            }
        } finally { test.runOnMainSync { home.finish() } }
    }

    private fun verifyTap(view: View, expected: String, label: String) {
        val monitor = test.addMonitor(CustomerGameActivity::class.java.name, null, false)
        try {
            tap(view)
            val page = test.waitForMonitorWithTimeout(monitor, 5000) ?: error("$label did not open")
            try {
                assertEquals("$label launch",expected,page.intent.getStringExtra("URL"))
                await("$label HTTPS WebView landing") {
                    val web = page.findViewById<WebView>(com.unite.sdk.R.id.webview)
                    web?.title == "History fixture" && web.url == expected
                }
                android.util.Log.i("HistoryEntryQA", "$label opened $expected")
            } finally { test.runOnMainSync { page.finish() }; test.waitForIdleSync() }
        } finally { test.removeMonitor(monitor) }
    }

    private fun find(root: View, description: String): View? {
        val found = ArrayList<View>()
        root.findViewsWithText(found,description,View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        return found.firstOrNull { it.isShown && it.isClickable && it.getGlobalVisibleRect(Rect()) }
    }

    private fun await(label: String, check: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 15000
        while (SystemClock.elapsedRealtime() < deadline) {
            var ready = false
            test.runOnMainSync { ready = check() }
            if (ready) return
            SystemClock.sleep(100)
        }
        fail(label)
    }

    private fun tap(view: View) {
        val box = Rect()
        test.runOnMainSync { assertTrue(view.getGlobalVisibleRect(box)) }
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,box.exactCenterX(),box.exactCenterY(),0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            test.sendPointerSync(event)
            event.recycle()
        }
    }

    private fun seed(origin: String, snapshot: String) {
        val stored = CountDownLatch(1)
        lateinit var page: WebView
        test.runOnMainSync {
            page = WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.blockNetworkLoads = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        view.evaluateJavascript("localStorage.setItem('gameHistoryList',${JSONObject.quote(snapshot)});true") {
                            if (it == "true") stored.countDown()
                        }
                    }
                }
                loadDataWithBaseURL("$origin/", "<html></html>", "text/html", "UTF-8", null)
            }
        }
        try { assertTrue(stored.await(5,TimeUnit.SECONDS)) }
        finally { test.runOnMainSync { page.destroy() } }
    }
}
