package com.unite.sdk.view

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.unite.sdk.R
import kotlin.math.roundToInt

/** Pixel geometry shared by a gameFlow grid and a host reserving its loading placeholder. */
class GameFlowGridMetrics(context: Context, val titlesEnabled: Boolean) {
    private val density = context.resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).roundToInt()
    val columnGap = dp(8)
    internal val titleGap = if (titlesEnabled) dp(5) else 0
    internal val titleHeight = if (titlesEnabled) {
        val sample = caption(context, "AgÁgj国")
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        sample.measure(unspecified, unspecified)
        maxOf(dp(23), sample.measuredHeight)
    } else 0
    private val rowGap = if (titlesEnabled) dp(12) else columnGap

    fun iconSize(contentWidth: Int) = ((contentWidth - 2 * columnGap) / 3).coerceAtLeast(0)
    internal fun tileHeight(contentWidth: Int) = iconSize(contentWidth) + titleGap + titleHeight
    fun rowStride(contentWidth: Int) = tileHeight(contentWidth) + rowGap
    /** Offset below the icon for centering a loading bar in the real caption line. */
    fun captionPlaceholderTop(barHeight: Int) = titleGap + (titleHeight - barHeight) / 2
    fun height(contentWidth: Int, itemCount: Int): Int {
        val rows = (itemCount.coerceIn(0, 9) + 2) / 3
        if (rows == 0) return 0
        // The captioned reference leaves 12dp below every row, including the final one.
        return rows * rowStride(contentWidth) - if (titlesEnabled) 0 else rowGap
    }

    internal companion object {
        fun caption(context: Context, name: String) = TextView(context).apply {
            text = name
            textSize = 11.2f
            setTextColor(0xff202825.toInt())
            typeface = ResourcesCompat.getFont(context, R.font.unite_nunito_bold)
            paint.isFakeBoldText = false
            includeFontPadding = false
            letterSpacing = 0f
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }
}
