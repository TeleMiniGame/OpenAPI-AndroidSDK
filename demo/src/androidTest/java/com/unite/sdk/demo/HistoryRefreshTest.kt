package com.unite.sdk.demo

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.history.WebViewLocalStorageHistoryProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class HistoryRefreshTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val context = test.targetContext
    private val origin = "https://sdk-demo-history.invalid"

    /** The fixture website owns this origin. No merchant website, session, or stored data is accessed. */
    @Test fun confirmedEmptyAfterPullCollapsesTheWholePreviouslyVisibleHistoryBlock() {
        assumeTrue(BuildConfig.UNITE_CLIENT_ID.isNotBlank() && BuildConfig.UNITE_HISTORY_GAMES_SLOT_ID.isNotBlank())
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val base = "http://127.0.0.1:${server.localPort}"
        val png = ByteArrayOutputStream().use { out ->
            Bitmap.createBitmap(80,80,Bitmap.Config.ARGB_8888).apply { eraseColor(0xff24787b.toInt()) }
                .compress(Bitmap.CompressFormat.PNG,100,out)
            out.toByteArray()
        }
        val serverThread = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use {
                    val reader = it.getInputStream().bufferedReader()
                    val uri = Uri.parse(reader.readLine()?.split(' ')?.getOrNull(1).orEmpty())
                    while (!reader.readLine().isNullOrEmpty()) { /* Discard headers. */ }
                    val asset = uri.path == "/tile.png"
                    val bytes = if (asset) png else {
                        val items = JSONArray()
                        val slot = uri.getQueryParameter("slot_id")
                        if (slot == BuildConfig.UNITE_NEW_GAMES_SLOT_ID || (slot == BuildConfig.UNITE_HISTORY_GAMES_SLOT_ID &&
                                uri.getQueryParameter("app_ids") == "fixture-one")) {
                            items.put(JSONObject().put("id","fixture-one").put("link","$origin/en/game/fixture-one")
                                .put("detail",JSONObject().put("name","Fixture tile").put("icon","$base/tile.png")
                                    .put("banner","$base/tile.png")))
                        }
                        JSONObject().put("code",200).put("data",JSONObject().put("items",items).put("total",items.length())
                            .put("request_id","fixture-response").put("hall_url","$origin/")
                            .put("history_url","$origin/en/history?source=fixture")).toString().toByteArray()
                    }
                    runCatching {
                        val out = it.getOutputStream()
                        val mime = if (asset) "image/png" else "application/json"
                        out.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: $mime\r\nContent-Length: ${bytes.size}\r\n\r\n".toByteArray())
                        out.write(bytes)
                    }
                }
            }
        }
        lateinit var page: WebView
        var home: MainActivity? = null
        try {
            val loaded = CountDownLatch(1)
            test.runOnMainSync {
                GameSlotSdk.setServerBaseUrl(base)
                GameSlotSdk.setEventUrl(base)
                GameSlotSdk.init(context,GameSlotSdk.GameSlotConfig("fixture-user","fixture-key","fixture-install"))
                GameSlotSdk.setGameHistoryProvider(WebViewLocalStorageHistoryProvider(context,setOf(origin)))
                page = WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.blockNetworkLoads = true
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String?) { loaded.countDown() }
                    }
                    loadDataWithBaseURL("$origin/","<html></html>","text/html","UTF-8",null)
                }
            }
            assertTrue(loaded.await(10,TimeUnit.SECONDS))
            fun writeLocalHistory(value: String) {
                val written = CountDownLatch(1)
                test.runOnMainSync {
                    page.evaluateJavascript("localStorage.setItem('gameHistoryList',${JSONObject.quote(value)}); true") { result ->
                        if (result == "true") written.countDown()
                    }
                }
                assertTrue(written.await(5,TimeUnit.SECONDS))
            }
            writeLocalHistory("""[{"id":"fixture-one"}]""")
            val activity = test.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            home = activity
            fun title(): View {
                val matches = ArrayList<View>()
                activity.window.decorView.findViewsWithText(matches,activity.getString(R.string.open_recent_games),View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                // Android can exclude hidden descendants from a text search. Return the root
                // scroll only for the visible-state query below if no heading was found.
                return matches.firstOrNull() ?: View(context)
            }
            fun isHistoryVisible(): Boolean {
                var visible = false
                test.runOnMainSync { visible = title().getGlobalVisibleRect(android.graphics.Rect()) && title().isShown }
                return visible
            }
            fun awaitVisibility(expected: Boolean) {
                val deadline = SystemClock.elapsedRealtime() + 18000
                while (SystemClock.elapsedRealtime() < deadline && isHistoryVisible() != expected) SystemClock.sleep(100)
                assertEquals(expected,isHistoryVisible())
            }
            fun capture(name: String) {
                File(context.getExternalFilesDir(null),name).outputStream().use { out ->
                    test.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,out)
                }
            }
            awaitVisibility(true)
            capture("history-fixture-before.png")
            fun pull() {
                val start = SystemClock.uptimeMillis()
                fun touch(action: Int, y: Float) {
                    MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,320f,y,0).also {
                        test.sendPointerSync(it); it.recycle()
                    }
                }
                touch(MotionEvent.ACTION_DOWN,200f)
                for (i in 1..15) { SystemClock.sleep(25); touch(MotionEvent.ACTION_MOVE,200f + i*65f) }
                touch(MotionEvent.ACTION_UP,1175f)
            }
            writeLocalHistory("invalid-fixture-snapshot")
            pull()
            val deadline = SystemClock.elapsedRealtime() + 35000
            var refreshing = true
            do {
                SystemClock.sleep(250)
                test.runOnMainSync {
                    refreshing = (activity.findViewById<View>(R.id.home_scroll).parent as SwipeRefreshLayout).isRefreshing
                }
            } while (refreshing && SystemClock.elapsedRealtime() < deadline)
            assertFalse(refreshing)
            assertTrue("A failed read must retain the last usable history",isHistoryVisible())
            writeLocalHistory("[]")
            assertTrue(isHistoryVisible())
            pull()
            awaitVisibility(false)
            capture("history-fixture-after.png")
        } finally {
            test.runOnMainSync { home?.finish(); runCatching { page.destroy() }; Unit }
            server.close()
            serverThread.join(1000)
        }
    }
}
