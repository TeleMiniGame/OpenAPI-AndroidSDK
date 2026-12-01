package com.unite.sdk.demo

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.slot.LongBannerSize
import com.unite.sdk.utils.designPx
import com.unite.sdk.view.LongBannerView
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.hypot
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class LongBannerCornersTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val context = test.targetContext
    private val backdrop = Color.rgb(126, 28, 87)
    private val primary = Color.rgb(40, 158, 188)
    private val backup = Color.rgb(236, 155, 37)

    @Test fun skeletonPrimaryAndFallbackHaveTheSameRoundedFrame() {
        // Run in a merchant-free debug build. No customer configuration or external placement is used.
        assumeTrue(BuildConfig.UNITE_CLIENT_ID.isBlank() && BuildConfig.UNITE_SECRET_KEY.isBlank())
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val origin = "http://127.0.0.1:${server.localPort}"
        val paths = Collections.synchronizedList(mutableListOf<String>())
        val images = mapOf("/primary.png" to image(primary), "/backup.png" to image(backup))
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val connection = runCatching { server.accept() }.getOrNull() ?: break
                connection.use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    val path = Uri.parse(reader.readLine()?.split(" ")?.getOrNull(1).orEmpty())
                    while (!reader.readLine().isNullOrEmpty()) { /* Ignore request headers. */ }
                    val route = path.path.orEmpty()
                    paths.add(route)
                    val bytes = images[route] ?: if (route.endsWith("/game/slot")) {
                        val first = if (path.getQueryParameter("slot_id") == "qa-backup") "missing" else "primary"
                        fun game(id: String) = """{"id":"$id","link":"$origin/game/$id","detail":{"name":"$id","banner_variants":[{"width":750,"height":200,"url":"$origin/$id.png"}]}}"""
                        """{"code":200,"data":{"request_id":"banner-test","total":2,"m_icon_mode":"overlay","items":[${game(first)},${game("backup")}]}}""".toByteArray()
                    } else "{}".toByteArray()
                    val code = if (route == "/missing.png") "404 Not Found" else "200 OK"
                    val mime = if (route in images) "image/png" else "application/json"
                    runCatching {
                        socket.getOutputStream().apply {
                            write("HTTP/1.1 $code\r\nContent-Type: $mime\r\nConnection: close\r\nContent-Length: ${bytes.size}\r\n\r\n".toByteArray())
                            write(bytes)
                        }
                    }
                }
            }
        }
        var activity: MainActivity? = null
        try {
            val host = test.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            activity = host
            lateinit var row: HomeSection
            lateinit var layer: View
            var slot = "qa-primary"
            test.runOnMainSync {
                GameSlotSdk.setServerBaseUrl(origin)
                GameSlotSdk.setEventUrl(origin)
                GameSlotSdk.setMIconEnabled(false)
                GameSlotSdk.init(context, GameSlotSdk.GameSlotConfig("fixture", "local-only", "fixture"))
                row = HomeSection(host, null, HomeSkeleton.Kind.BANNER, {
                    LongBannerView(host).apply { setBannerSize(LongBannerSize.BANNER_750_200) }
                }, { (it as LongBannerView).loadSlot(slot) })
                val root = FrameLayout(host).apply { setBackgroundColor(backdrop) }
                root.addView(row, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply {
                    leftMargin = host.resources.designPx(16)
                    rightMargin = leftMargin
                })
                host.setContentView(root)
                layer = row.getChildAt(0)
            }
            test.waitForIdleSync()
            val box = Rect()
            var radius = 0
            test.runOnMainSync {
                assertTrue(layer.getGlobalVisibleRect(box))
                // Global-visible coordinates can be window relative; screenshots are screen relative.
                val position = IntArray(2)
                layer.getLocationOnScreen(position)
                box.offsetTo(position[0], position[1])
                assertEquals((layer.width * 200f / 750).roundToInt(), layer.height)
                radius = host.resources.designPx(8)
                val outline = Outline()
                layer.outlineProvider.getOutline(layer, outline)
                assertTrue(layer.clipToOutline)
                assertEquals(radius.toFloat(), outline.radius, 0f)
            }
            verifyScreenshot("skeleton", box, radius, null)
            for ((id, color) in listOf("primary" to primary, "backup" to backup)) {
                val ready = CountDownLatch(1)
                test.runOnMainSync {
                    slot = "qa-$id"
                    row.start { ready.countDown() }
                }
                assertTrue("component did not settle: $id", ready.await(16, TimeUnit.SECONDS))
                verifyScreenshot(id, box, radius, color)
            }
            val missing = paths.indexOf("/missing.png")
            assertTrue(paths.contains("/primary.png"))
            assertTrue("no failed primary followed by backup", missing >= 0 && paths.indexOf("/backup.png") > missing)
            test.runOnMainSync { row.dispose() }
        } finally {
            test.runOnMainSync { activity?.finish() }
            server.close()
            worker.join(1500)
        }
    }

    private fun verifyScreenshot(name: String, box: Rect, radius: Int, color: Int?) {
        var frame = requireNotNull(test.uiAutomation.takeScreenshot())
        val deadline = SystemClock.uptimeMillis() + 7000
        fun presented(bitmap: Bitmap): Boolean {
            if (bitmap.getPixel(box.left - 2, box.centerY()) != backdrop) return false
            val middle = bitmap.getPixel(box.centerX(), box.centerY())
            return if (color == null) Color.green(middle) > 180 else middle == color
        }
        while (!presented(frame) && SystemClock.uptimeMillis() < deadline) {
            frame.recycle()
            SystemClock.sleep(100)
            frame = requireNotNull(test.uiAutomation.takeScreenshot())
        }
        try {
            File(context.getExternalFilesDir(null), "banner-$name.png").outputStream().use {
                frame.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            val center = frame.getPixel(box.centerX(), box.centerY())
            if (color != null) assertEquals("$name active asset", color, center)
            else assertTrue("skeleton not drawn", center != backdrop && Color.green(center) > 180)
            for (y in 0 until radius) for (x in 0 until radius) {
                val distance = hypot(radius - x - 0.5, radius - y - 0.5)
                // Android anti-aliases the boundary. Compare all solid interior and exterior pixels.
                if (kotlin.math.abs(distance - radius) < 1.5) continue
                for (sx in intArrayOf(box.left + x, box.right - x - 1))
                    for (sy in intArrayOf(box.top + y, box.bottom - y - 1)) {
                        val observed = frame.getPixel(sx, sy)
                        if (distance > radius) assertEquals("$name outside at $sx,$sy", backdrop, observed)
                        else if (color != null) assertEquals("$name inside at $sx,$sy", color, observed)
                        else assertTrue("$name skeleton at $sx,$sy", Color.green(observed) > 180)
                    }
            }
            android.util.Log.i("BannerCornersQA", "$name bounds=$box radius=$radius four corners verified")
        } finally {
            frame.recycle()
        }
    }

    private fun image(color: Int): ByteArray = ByteArrayOutputStream().use { out ->
        val bitmap = Bitmap.createBitmap(750, 200, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        out.toByteArray()
    }
}
