package com.unite.sdk.view

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.unite.sdk.R
import com.unite.sdk.slot.ComponentPage
import com.unite.sdk.slot.ComponentType
import com.unite.sdk.view.components.BaseComponentView
import com.unite.sdk.view.components.ComponentStrings

/** Manual horizontal scrolling in API row-major order, with no implicit refresh. */
class RandomGamesView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0) :
    BaseComponentView(context, attrs, defStyleAttr, ComponentType.RANDOM_GAMES) {

    private var titleVisible = true
    private val titleId = View.generateViewId()

    /** Hosts providing their own section heading can hide the built-in title and its top inset. */
    fun setTitleVisible(visible: Boolean) {
        titleVisible = visible
        findViewById<TextView>(titleId)?.let(::applyTitleVisibility)
    }

    private fun applyTitleVisibility(title: TextView) {
        title.visibility = if (titleVisible) View.VISIBLE else View.GONE
        val panel = title.parent as LinearLayout
        val inset = px(12)
        panel.setPadding(inset, if (titleVisible) inset else 0, inset, inset)
    }

    override fun render(page: ComponentPage) {
        val items = page.items.take(20).distinctBy { it.game.id }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.WHITE, 18)
        }
        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val title = TextView(context).apply {
            id = titleId
            text = ComponentStrings.text(context, R.string.unite_component_random_title)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.rgb(28, 28, 28))
            setPadding(0, 0, 0, px(12))
        }
        root.addView(title)
        applyTitleVisibility(title)
        if (items.isEmpty()) return
        var finished = 0
        var shown = 0
        fun imageFinished(success: Boolean) {
            finished++
            if (success) shown++
            if (finished == items.size) {
                if (shown == 0) reportImagesUnavailable() else reportImagesReady()
            }
        }
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        root.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(grid, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        val columns = (items.size + 1) / 2
        items.chunked(columns).forEachIndexed { rowIndex, rowItems ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            grid.addView(row)
            rowItems.forEachIndexed { column, item ->
                val surface = FrameLayout(context).apply {
                    background = rounded(Color.TRANSPARENT, 12)
                    clipToOutline = true
                    contentDescription = item.game.title
                }
                row.addView(surface, LinearLayout.LayoutParams(px(64), px(64)).apply {
                    if (column < columns - 1) marginEnd = px(9)
                    if (rowIndex == 0 && items.size > columns) bottomMargin = px(9)
                })
                loadImage(item.game, surface, rowIndex * columns + column + 1,
                    onReady = { imageFinished(true) }, onFailed = { imageFinished(false) })
            }
        }
    }
}
