package com.unite.sdk.demo

import android.view.View
import android.view.ViewGroup
import android.content.res.Configuration
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unite.sdk.slot.ComponentPage
import com.unite.sdk.utils.designPx
import com.unite.sdk.view.RandomGamesView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class RandomGamesHeadingTest {
    @Test fun englishHeadingIsUsedForEnglishAndChineseHomeScreens() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (locale in listOf(Locale.ENGLISH, Locale.SIMPLIFIED_CHINESE)) {
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            assertEquals("For You", context.createConfigurationContext(config).getString(R.string.for_you))
        }
    }

    @Test fun hostHeadingRemovesTheInternalTitleAndTopInsetWithoutChangingOtherInsets() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val view = RandomGamesView(instrumentation.targetContext)
            val render = RandomGamesView::class.java.getDeclaredMethod("render", ComponentPage::class.java)
            render.isAccessible = true
            render.invoke(view, ComponentPage(emptyList(), "", "", "fixture"))
            val panel = view.getChildAt(0) as ViewGroup
            val title = panel.getChildAt(0) as TextView
            val inset = view.resources.designPx(12)
            assertEquals(View.VISIBLE, title.visibility)
            assertEquals(inset, panel.paddingTop)
            view.setTitleVisible(false)
            assertEquals(View.GONE, title.visibility)
            assertEquals(0, panel.paddingTop)
            assertEquals(inset, panel.paddingLeft)
            assertEquals(inset, panel.paddingBottom)
            view.setTitleVisible(true)
            assertEquals(View.VISIBLE, title.visibility)
            assertEquals(inset, panel.paddingTop)
        }
    }
}
