package com.unite.sdk.demo

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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

/** Opt-in on a disposable English AOSP launcher. All game content and image bytes are local. */
@RunWith(AndroidJUnit4::class)
class ShortcutExperienceTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext
    private val ui = test.uiAutomation

    @Test fun delayedImageCancelRetryConfirmRotateAndDuplicate() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("shortcutFixture") == "true")
        val releaseImage = CountDownLatch(1)
        val releaseEncoding = CountDownLatch(1)
        // Make the real PNG encoder busy until the preparing UI has been observed.
        ShortcutFlow.iconEncoder.execute { releaseEncoding.await(40, TimeUnit.SECONDS) }
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val color = Color.rgb(17, 139, 193)
        thread(isDaemon = true) {
            // Rotation or a failed assertion can cancel Coil's HTTP request.
            try { server.use {
                it.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) { /* read headers */ }
                    if (!releaseImage.await(30, TimeUnit.SECONDS)) return@thread
                    val raw = ByteArrayOutputStream()
                    Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
                        .compress(Bitmap.CompressFormat.PNG, 100, raw)
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: ${raw.size()}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(raw.toByteArray())
                        flush()
                    }
                }
            }
            } catch (_: java.io.IOException) { /* client disconnected */ }
        }
        val slug = "test-" + System.currentTimeMillis()
        val url = "https://localhost/game/$slug/play/m"
        val title = "Blue Arcade"
        val icon = "http://127.0.0.1:${server.localPort}/thumbnail.png"
        val key = GameShortcuts.key(PlayableGame(slug, title, url, icon))
        val activity = test.startActivitySync(Intent(app, CustomerGameActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("URL", url)
            .putExtra("GAME_ID", slug).putExtra("GAME_TITLE", title).putExtra("GAME_ICON", icon)) as CustomerGameActivity
        try {
            test.runOnMainSync {
                activity.findViewById<WebView>(com.unite.sdk.R.id.webview)
                    .loadDataWithBaseURL(url, "<body style='background:#285076;color:white'>Fixture Arcade</body>", "text/html", "UTF-8", url)
            }
            await("fixture game page") {
                var ready = false
                test.runOnMainSync { ready = activity.findViewById<WebView>(com.unite.sdk.R.id.webview).url == url }
                ready
            }
            click("Add to home screen", app.packageName)
            await("preparing title with game") { node("Preparing shortcut…") != null && node(title) != null }
            screenshot("01-preparing")
            test.runOnMainSync { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            await("landscape while preparing") { app.resources.configuration.orientation == 2 && node("Preparing shortcut…") != null }
            releaseImage.countDown()
            test.runOnMainSync {
                val other = "https://localhost/game/other-fixture/play/m"
                activity.findViewById<WebView>(com.unite.sdk.R.id.webview)
                    .loadDataWithBaseURL(other, "<body>Other fixture game</body>", "text/html", "UTF-8", other)
            }
            releaseEncoding.countDown()
            await("launcher confirmation") { systemButton() != null }
            // Even though the WebView changed games and a different thumbnail arrived, the
            // first launcher's durable receipt holds exactly the title and neutral icon shown first.
            val prefs = GameShortcuts.prefs(app)
            assertEquals(title, prefs.getString("label_" + key, null))
            val first = android.util.Base64.decode(prefs.getString("icon_" + key, null), android.util.Base64.DEFAULT)
            val submitted = android.graphics.BitmapFactory.decodeByteArray(first, 0, first.size)
            val neutral = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            requireNotNull(app.getDrawable(R.drawable.game_shortcut)).apply {
                setBounds(0, 0, 96, 96)
                draw(android.graphics.Canvas(neutral))
            }
            assertTrue("first request keeps the preparing icon", neutral.sameAs(submitted))
            screenshot("02-launcher")
            back()
            await("cancel returns focus to game") {
                var focused = false
                test.runOnMainSync { focused = activity.hasWindowFocus() }
                focused && node("Share game", app.packageName) != null
            }
            test.runOnMainSync {
                activity.findViewById<WebView>(com.unite.sdk.R.id.webview)
                    .loadDataWithBaseURL(url, "<body>Blue Arcade</body>", "text/html", "UTF-8", url)
            }
            await("original fixture active") {
                var ready = false
                test.runOnMainSync { ready = activity.findViewById<WebView>(com.unite.sdk.R.id.webview).url == url }
                ready
            }
            assertNull(GameShortcuts.confirmation(app, key))
            assertFalse(app.getSystemService(ShortcutManager::class.java).pinnedShortcuts.any { it.id == key })

            click("Add to home screen", app.packageName)
            await("ready icon sent to launcher") { systemButton() != null }
            assertTrue(systemButton()!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("system receipt opens success") { node("Added to home screen") != null && node(title) != null }
            val confirmation = requireNotNull(GameShortcuts.confirmation(app, key))
            assertEquals(title, confirmation.title)
            assertEquals(color, confirmation.icon.getPixel(48, 48))
            assertTrue(app.getSystemService(ShortcutManager::class.java).pinnedShortcuts.any { it.id == key })
            screenshot("03-added")
            test.runOnMainSync { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            await("portrait confirmation persists") { app.resources.configuration.orientation == 1 && node("OK") != null }
            back()
            await("back does not dismiss success") { node("Added to home screen") != null }
            click("OK", app.packageName)
            await("OK returns to same game") { node("Share game", app.packageName) != null }
            assertNull(GameShortcuts.confirmation(app, key))
            test.runOnMainSync { assertEquals(url, activity.findViewById<WebView>(com.unite.sdk.R.id.webview).url) }
            click("Add to home screen", app.packageName)
            test.waitForIdleSync()
            assertNull(GameShortcuts.confirmation(app, key))
            assertNull(systemButton())
            assertEquals(1, app.getSystemService(ShortcutManager::class.java).pinnedShortcuts.count { it.id == key })
        } finally {
            releaseImage.countDown()
            releaseEncoding.countDown()
            test.runOnMainSync { activity.finish() }
        }
    }

    @Test fun missingIconUsesNeutralArtworkAndConfirmedReceiptSurvivesRecreation() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("shortcutFixture") == "true")
        val releaseEncoding = CountDownLatch(1)
        ShortcutFlow.iconEncoder.execute { releaseEncoding.await(35, TimeUnit.SECONDS) }
        val slug = "fallback-" + System.currentTimeMillis()
        val url = "https://localhost/game/$slug/play/m"
        val title = "Amber Arcade"
        val key = GameShortcuts.key(PlayableGame(slug, title, url, ""))
        val intent = Intent(app, CustomerGameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("URL", url).putExtra("GAME_ID", slug).putExtra("GAME_TITLE", title)
            .putExtra("GAME_ICON", "http://localhost:1/unavailable.png")
        var activity = test.startActivitySync(intent) as CustomerGameActivity
        try {
            click("Add to home screen", app.packageName)
            await("preparing the selected neutral icon") { node("Preparing shortcut…") != null && node(title) != null }
            screenshot("slow-1-preparing")
            releaseEncoding.countDown()
            await("system offers fallback icon") { systemButton() != null }
            screenshot("slow-2-launcher")
            assertTrue(systemButton()!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("success after launcher ack") { node("Added to home screen") != null }
            screenshot("slow-3-success")
            val confirmed = requireNotNull(GameShortcuts.confirmation(app, key))
            assertEquals(title, confirmed.title)
            val expected = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            requireNotNull(app.getDrawable(R.drawable.game_shortcut)).apply {
                setBounds(0, 0, 96, 96)
                draw(android.graphics.Canvas(expected))
            }
            assertTrue("same neutral bitmap as shortcut", expected.sameAs(confirmed.icon))
            test.runOnMainSync { activity.finish() }
            activity = test.startActivitySync(intent) as CustomerGameActivity
            await("unacknowledged confirmation survives activity replacement") { node("Added to home screen") != null }
            screenshot("04-restored-fallback")
            click("OK", app.packageName)
            test.runOnMainSync { activity.finish() }
            activity = test.startActivitySync(intent) as CustomerGameActivity
            await("already acknowledged game opens directly") { node("Share game") != null }
            assertNull(GameShortcuts.confirmation(app, key))
            assertNull(node("Added to home screen"))
        } finally {
            releaseEncoding.countDown()
            test.runOnMainSync { activity.finish() }
        }
    }

    private fun screenshot(name: String) {
        File(app.getExternalFilesDir(null), "shortcut-$name.png").outputStream().use {
            requireNotNull(ui.takeScreenshot()).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun back() {
        ui.executeShellCommand("input keyevent 4").use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
    }

    private fun systemButton() = listOf("Add to home screen", "ADD TO HOME SCREEN", "Add automatically", "ADD AUTOMATICALLY", "Add", "ADD")
        .firstNotNullOfOrNull { label -> node(label)?.takeIf { it.packageName.toString() != app.packageName && it.isClickable } }

    private fun click(label: String, pkg: String) {
        await("click $label") { node(label, pkg)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }
    }

    private fun node(label: String, pkg: String? = null): AccessibilityNodeInfo? {
        fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if ((n.text?.toString() == label || n.contentDescription?.toString() == label) &&
                (pkg == null || n.packageName?.toString() == pkg)) return n
            for (i in 0 until n.childCount) find(n.getChild(i))?.let { return it }
            return null
        }
        return find(ui.rootInActiveWindow)
    }

    private fun await(label: String, ok: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 12000
        while (SystemClock.elapsedRealtime() < end) {
            if (ok()) return
            SystemClock.sleep(80)
        }
        fail(label)
    }
    @Test fun callbackInBackgroundWaitsForMatchingGameAndUserDismissal() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("shortcutFixture") == "true")
        val slug = "background-" + System.currentTimeMillis()
        val game = PlayableGame(slug, "Background Arcade", "https://localhost/game/$slug/play/m", "")
        val key = GameShortcuts.key(game)
        val intent = Intent(app, CustomerGameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("URL", game.publicUrl).putExtra("GAME_ID", slug).putExtra("GAME_TITLE", game.title)
        var activity = test.startActivitySync(intent) as CustomerGameActivity
        try {
            click("Add to home screen", app.packageName)
            await("real system request before delayed delivery") { systemButton() != null }
            val prefs = GameShortcuts.prefs(app)
            val token = requireNotNull(prefs.getString("request_" + key, null))
            back()
            await("returned before backgrounding") { node("Share game", app.packageName) != null }
            test.runOnMainSync { activity.moveTaskToBack(true) }
            await("outside app") { ui.rootInActiveWindow?.packageName?.toString() != app.packageName }
            // Exercise the receiver delivery timing deterministically; real launcher approval is
            // exercised separately. A stale operation token must not confirm the current one.
            fun deliver(t: String) = app.sendBroadcast(Intent(app, ShortcutPinnedReceiver::class.java)
                .setData(android.net.Uri.parse("shortcut-confirmation://local/" + t)).putExtra("game", key))
            deliver("stale-receipt")
            test.waitForIdleSync()
            assertNull(GameShortcuts.confirmation(app, key))
            deliver(token)
            await("receiver persisted ack") { GameShortcuts.confirmation(app, key)?.token == token }
            assertNotEquals(app.packageName, ui.rootInActiveWindow?.packageName?.toString())
            test.runOnMainSync { activity.finish() }
            activity = test.startActivitySync(intent) as CustomerGameActivity
            await("deferred confirmation appears on matching game") { node("Added to home screen") != null }
            click("OK", app.packageName)
            assertNull(GameShortcuts.confirmation(app, key))
        } finally { test.runOnMainSync { activity.finish() } }
    }
}
