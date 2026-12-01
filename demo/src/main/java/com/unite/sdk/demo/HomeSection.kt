package com.unite.sdk.demo

import android.content.Context
import android.view.View
import android.view.ViewOutlineProvider
import android.graphics.Outline
import com.unite.sdk.utils.designPx
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.unite.sdk.view.ComponentContentState
import com.unite.sdk.view.HomeContentSource

/** Prepare each refresh in its own attached, invisible SDK View. Images can resolve their
 * measured size while the previous visible view remains interactive and owns impressions. */
internal class HomeSection(
    context: Context, title: View?, private val kind: HomeSkeleton.Kind,
    private val create: () -> View, private val load: (View) -> Unit
) : LinearLayout(context) {
    private val layers = FrameLayout(context)
    private var displayed: View? = null
    private var pendingLayer: FrameLayout? = null
    private var candidate: View? = null
    private var collapsed = false
    private var placeholder: HomeSkeleton? = null
    private var timeout: Runnable? = null
    private var generation = 0
    private val fade = PathInterpolator(.23f, 1f, .32f, 1f)

    init {
        orientation = VERTICAL
        setPadding(0,(20*resources.displayMetrics.density+.5f).toInt(),0,0)
        title?.let { addView(it) }
        if (kind == HomeSkeleton.Kind.BANNER) {
            // The skeleton and both image candidates share the exact BigCard/BigVideo cover outline.
            layers.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, resources.designPx(8).toFloat())
                }
            }
            layers.clipToOutline = true
        }
        addView(layers, LayoutParams(-1,-2))
        placeholder = HomeSkeleton(context,kind).also { layers.addView(it, FrameLayout.LayoutParams(-1,-2)) }
    }

    fun start(onSettled: () -> Unit) {
        val token = ++generation
        cancelPending()
        val view = create()
        candidate = view
        val layer = FrameLayout(context).apply { visibility = INVISIBLE; addView(view, FrameLayout.LayoutParams(-1,-2)) }
        pendingLayer = layer
        val source = view as HomeContentSource
        // A formerly empty row still needs layout for its image targets. Keep it measured in
        // a zero-height section until a new fill is ready.
        val wasHidden = visibility == GONE
        if (wasHidden) {
            visibility = INVISIBLE
            collapsed = true
            requestLayout()
        }
        layers.addView(layer, 0, FrameLayout.LayoutParams(-1,-2))
        var finished = false
        fun settle(state: ComponentContentState) {
            if (finished || token != generation) return
            finished = true
            timeout?.let { removeCallbacks(it) }
            timeout = null
            source.setContentStateListener(null)
            candidate = null
            pendingLayer = null
            collapsed = false
            requestLayout()
            when (state) {
                ComponentContentState.READY -> {
                    visibility = VISIBLE
                    val old = displayed ?: placeholder
                    // Both layers share one measured frame throughout the 200 ms transition.
                    layer.alpha = 0f
                    layer.visibility = VISIBLE
                    displayed = layer
                    placeholder = null
                    if (old != null) {
                        old.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        old.animate().cancel()
                        // Put the new view on top: the disappearing content cannot intercept clicks.
                        layer.bringToFront()
                        old.animate().alpha(0f).setDuration(200).setInterpolator(fade)
                            .withEndAction { layers.removeView(old) }.start()
                    }
                    layer.animate().alpha(1f).setDuration(200).setInterpolator(fade).start()
                }
                ComponentContentState.EMPTY, ComponentContentState.FAILED -> {
                    layers.removeView(layer)
                    placeholder?.let { layers.removeView(it) }
                    placeholder = null
                    if (state == ComponentContentState.EMPTY) {
                        displayed?.let { layers.removeView(it) }
                        displayed = null
                    }
                    visibility = if (displayed == null) GONE else VISIBLE
                }
            }
            onSettled()
        }
        source.setContentStateListener { state -> post { settle(state) } }
        timeout = Runnable { settle(ComponentContentState.FAILED) }.also { postDelayed(it, 30000) }
        load(view)
    }

    private fun cancelPending() {
        timeout?.let { removeCallbacks(it) }
        timeout = null
        candidate?.let {
            (it as HomeContentSource).setContentStateListener(null)
            pendingLayer?.let { layer -> layers.removeView(layer) }
        }
        pendingLayer = null
        candidate = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, if (collapsed) MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED) else heightMeasureSpec)
        if (collapsed) setMeasuredDimension(measuredWidth, 0)
    }

    fun dispose() {
        generation++
        cancelPending()
        for (i in 0 until layers.childCount) layers.getChildAt(i).animate().cancel()
        layers.removeAllViews()
    }
}
