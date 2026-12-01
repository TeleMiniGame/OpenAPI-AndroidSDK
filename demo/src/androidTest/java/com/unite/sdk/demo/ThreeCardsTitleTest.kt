package com.unite.sdk.demo

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.WebActivity
import com.unite.sdk.game.GameLauncher
import com.unite.sdk.game.GameOpenMode
import com.unite.sdk.utils.designPx
import com.unite.sdk.view.ComponentContentState
import com.unite.sdk.view.SlotActionButton
import com.unite.sdk.view.ThreeCardsView
import com.unite.sdk.view.cards.GameAdCardVertical106_188View
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ThreeCardsTitleTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val context = test.targetContext
    private val withBadge = InstrumentationRegistry.getArguments().getString("threeCardsWithBadge") == "true"
    private val names = listOf("Orbit Run", "Pocket Garden", "Clockwork Islands: The Long Voyage")

    /** Point adb reverse tcp:8766 to demo/fixtures/component_server.py, then pass -e threeCardsFixture true. */
    @Test fun titleReplacesOnlyTheActionAndOpensItsOriginalGame() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("threeCardsFixture") == "true")
        assumeTrue(BuildConfig.UNITE_CLIENT_ID.isBlank() && BuildConfig.UNITE_SECRET_KEY.isBlank())
        val activity = test.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val base = "http://127.0.0.1:8766"
        val loaded = CountDownLatch(1)
        lateinit var strip: ThreeCardsView
        try {
            test.runOnMainSync {
                GameSlotSdk.setServerBaseUrl(base)
                GameSlotSdk.setEventUrl(base)
                GameSlotSdk.setMIconEnabled(withBadge)
                GameSlotSdk.setGameOpenMode(GameOpenMode.WEB_VIEW)
                GameLauncher.setWebViewActivity(null)
                GameSlotSdk.init(context, GameSlotSdk.GameSlotConfig("fixture", "local-fixture-secret", "fixture"))
                strip = ThreeCardsView(activity)
                val wrapper = FrameLayout(activity).apply { setBackgroundColor(0xfffafaf7.toInt()) }
                wrapper.addView(strip, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply {
                    leftMargin = context.resources.designPx(16)
                    rightMargin = leftMargin
                })
                activity.setContentView(wrapper)
                strip.setContentStateListener { if (it == ComponentContentState.READY) loaded.countDown() }
                strip.loadSlot("local-three-titles")
            }
            assertTrue("fixture images failed to load", loaded.await(20, TimeUnit.SECONDS))
            SystemClock.sleep(600)
            val cards = descendants(strip).filterIsInstance<GameAdCardVertical106_188View>()
            assertEquals(3, cards.size)
            val buttons = cards.map { descendants(it).filterIsInstance<SlotActionButton>().single() }
            val titles = cards.mapIndexed { i, card ->
                descendants(card).filterIsInstance<TextView>().single { it.text == names[i] }
            }
            val bars = titles.map { it.parent as View }
            val originalCards = cards.map(::bounds)
            val originalRows = buttons.map(::bounds)
            val fontSizes = titles.map { it.textSize }
            val before = snapshot(strip, "before")
            test.runOnMainSync { bars.forEach { it.alpha = 0f } }
            val originalBackdrop = snapshot(strip, "before-background")
            test.runOnMainSync {
                bars.forEach { it.alpha = 1f }
                strip.setPlayButtonVisible(false)
            }
            val after = snapshot(strip, "after")
            assertFalse(before.sameAs(after))
            assertEquals(originalCards, cards.map(::bounds))
            assertEquals(fontSizes, titles.map { it.textSize })
            assertTrue(buttons.all { it.visibility == View.GONE })
            assertTrue(titles.last().layout.getEllipsisCount(0) > 0)
            for (i in cards.indices) {
                assertTrue(kotlin.math.abs(originalRows[i].centerX() - bounds(titles[i]).centerX()) <= 1)
                assertTrue(kotlin.math.abs(originalRows[i].centerY() - bounds(titles[i]).centerY()) <= 2)
            }
            test.runOnMainSync { bars.forEach { it.alpha = 0f } }
            val updatedBackdrop = snapshot(strip, "after-background")
            assertSamePixels(originalBackdrop, updatedBackdrop)
            test.runOnMainSync { bars.forEach { it.alpha = 1f } }

            for (tapTitle in listOf(true, false)) for (i in cards.indices) {
                val box = if (tapTitle) bounds(titles[i]) else bounds(cards[i])
                val y = if (tapTitle) box.centerY() else box.top + box.height() / 3
                val monitor = test.addMonitor(WebActivity::class.java.name, null, false)
                try {
                    tap(box.centerX().toFloat(), y.toFloat())
                    val opened = test.waitForMonitorWithTimeout(monitor, 5000)
                    assertNotNull("tap did not open game ${i + 1}", opened)
                    assertEquals("$base/en/game/game-${i + 1}", opened.intent.getStringExtra("URL"))
                    test.runOnMainSync { opened.finish() }
                    test.waitForIdleSync()
                } finally { test.removeMonitor(monitor) }
            }
            test.runOnMainSync { strip.setPlayButtonVisible(true) }
            assertSamePixels(before, snapshot(strip, "restored"))
        } finally {
            test.runOnMainSync { activity.finish() }
        }
    }

    private fun descendants(root: View): List<View> {
        if (root !is ViewGroup) return listOf(root)
        return listOf(root) + (0 until root.childCount).flatMap { descendants(root.getChildAt(it)) }
    }

    private fun bounds(view: View): Rect {
        val pos = IntArray(2)
        view.getLocationOnScreen(pos)
        return Rect(pos[0], pos[1], pos[0] + view.width, pos[1] + view.height)
    }

    private fun snapshot(view: View, name: String): Bitmap {
        test.waitForIdleSync()
        SystemClock.sleep(280)
        val box = bounds(view)
        val full = requireNotNull(test.uiAutomation.takeScreenshot())
        val bitmap = Bitmap.createBitmap(full, box.left, box.top, box.width(), box.height())
        full.recycle()
        File(context.getExternalFilesDir(null), (if (withBadge) "three-badge-" else "three-") + "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        return bitmap
    }

    private fun assertSamePixels(first: Bitmap, second: Bitmap) {
        assertEquals(first.width, second.width)
        assertEquals(first.height, second.height)
        val rows = Array(2) { IntArray(first.width) }
        var changed = 0
        for (y in 0 until first.height) {
            first.getPixels(rows[0], 0, first.width, 0, y, first.width, 1)
            second.getPixels(rows[1], 0, first.width, 0, y, first.width, 1)
            for (x in rows[0].indices) {
                val a = rows[0][x]
                val b = rows[1][x]
                if (a == b) continue
                changed++
                // Allow only isolated low-amplitude antialiasing differences in GPU screenshots.
                for (shift in intArrayOf(0, 8, 16)) {
                    val diff = kotlin.math.abs(((a ushr shift) and 255) - ((b ushr shift) and 255))
                    assertTrue("pixel $x,$y channel difference $diff", diff <= 12)
                }
            }
        }
        assertTrue("$changed pixels differ", changed <= first.width * first.height / 10000)
    }

    private fun tap(x: Float, y: Float) {
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            test.sendPointerSync(event)
            event.recycle()
        }
    }
}
