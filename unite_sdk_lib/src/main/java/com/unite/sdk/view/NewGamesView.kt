package com.unite.sdk.view

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.appcompat.content.res.AppCompatResources
import android.widget.LinearLayout
import android.widget.TextView
import com.unite.sdk.R
import com.unite.sdk.slot.ComponentPage
import com.unite.sdk.slot.ComponentType
import com.unite.sdk.view.components.BaseComponentView
import com.unite.sdk.view.components.BannerCandidates
import com.unite.sdk.view.components.ComponentStrings
import com.unite.sdk.view.components.PublicationAge
import com.unite.sdk.view.components.PublicationAgeBadge

/** Two new-game banners. Extra API positions are failure-only reserves, never a carousel. */
class NewGamesView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0) :
    BaseComponentView(context, attrs, defStyleAttr, ComponentType.NEW_GAMES) {

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun render(page: ComponentPage) {
        val items = page.items.take(4).distinctBy { it.game.id }.associateBy { it.game.id }
        val candidates = BannerCandidates(page.items.map { it.game.id })
        val initial = candidates.initial()
        if (initial.isEmpty()) return
        var shown = 0
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val slots = List(2) { index ->
            FrameLayout(context).also { slot ->
                row.addView(slot, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index == 0) marginEnd = px(8)
                })
            }
        }
        fun bind(id: String, index: Int, finished: () -> Unit) {
            val item = items[id] ?: return
            val holder = slots[index]
            holder.removeAllViews()
            val card = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.INVISIBLE }
            holder.addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            // Reserve the website's 5dp overhang. Only the image surface clips its corners.
            val banner = object : FrameLayout(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val width = MeasureSpec.getSize(widthMeasureSpec)
                    val height = (width * 112f / 167.5f + 0.5f).toInt() + dp(5)
                    super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
                }
                override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
                    super.onLayout(changed, left, top, right, bottom)
                    for (i in 0 until childCount) {
                        val child = getChildAt(i)
                        if (child is PublicationAgeBadge) {
                            // At accessibility font sizes, keep the two labels legible without shrinking sp.
                            child.translationY = if (child.left + dp(4) < dp(45)) dp(15).toFloat() else 0f
                        }
                    }
                }
            }.apply { clipChildren = false; clipToPadding = false }
            val surface = FrameLayout(context).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.TRANSPARENT); cornerRadius = dp(8).toFloat()
                }
                clipToOutline = true
            }
            banner.addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
                topMargin = dp(5)
            })
            card.addView(banner, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0))
            val title = TextView(context).apply {
                text = item.game.title
                textSize = 13f
                setTextColor(Color.rgb(48, 48, 48))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, px(7), 0, px(2))
            }
            card.addView(title)
            title.setOnClickListener { surface.performClick() }
            banner.addView(ImageView(context).apply {
                setImageDrawable(AppCompatResources.getDrawable(context, R.drawable.unite_tag_new))
                scaleType = ImageView.ScaleType.FIT_XY
                contentDescription = ComponentStrings.text(context, R.string.unite_component_new)
            }, LayoutParams(dp(41), dp(20), Gravity.TOP or Gravity.LEFT))
            PublicationAge.days(item.publishedAtSeconds, System.currentTimeMillis() / 1000L)?.let { days ->
                val text = if (days == 0L) ComponentStrings.text(context, R.string.unite_component_today)
                    else ComponentStrings.quantity(context, R.plurals.unite_component_days, days)
                banner.addView(PublicationAgeBadge(context, text),
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.RIGHT).apply {
                        topMargin = dp(5)
                        rightMargin = -dp(4) // Shadow padding; the colored body ends at the banner edge.
                    })
            }
            loadImage(item.game, surface, index + 1, onReady = {
                card.visibility = View.VISIBLE
                shown++
                finished()
            }, onFailed = {
                val replacement = candidates.replacement()
                if (replacement == null) finished() else bind(replacement, index, finished)
            })
        }
        // Resolve one slot at a time so reserve priority never depends on network callback order.
        fun loadPosition(index: Int) {
            if (index >= initial.size) {
                if (shown == 0) {
                    removeView(row)
                    reportImagesUnavailable()
                } else reportImagesReady()
                return
            }
            bind(initial[index], index) { loadPosition(index + 1) }
        }
        loadPosition(0)
    }
}
